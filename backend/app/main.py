import os
from typing import Any

import httpx
from fastapi import FastAPI, HTTPException, Query
from pydantic import BaseModel, Field

from .indicators import analyze_closes

OTCHARTS_BASE = "https://otcharts.com"
OTCHARTS_KEY = os.getenv("OTCHARTS_API_KEY", "").strip()
ALLOWED_TFS = {60, 300, 600, 900}
FREE_SYMBOLS = {
    "EURUSD-OTC", "GBPUSD-OTC", "USDJPY-OTC", "ETHUSD-OTC", "AUDUSD-OTC"
}

app = FastAPI(title="Analisador IQ API", version="0.2.0")


class CandleSeries(BaseModel):
    closes: list[float] = Field(min_length=30, max_length=2000)


async def otcharts_get(path: str, params: dict[str, Any] | None = None):
    if not OTCHARTS_KEY:
        raise HTTPException(
            status_code=503,
            detail="Fonte de mercado ainda não configurada no servidor."
        )
    headers = {
        "Authorization": f"Bearer {OTCHARTS_KEY}",
        "Accept": "application/json",
        "User-Agent": "AnalisadorIQ/0.2"
    }
    try:
        async with httpx.AsyncClient(timeout=20.0) as client:
            response = await client.get(
                f"{OTCHARTS_BASE}{path}", headers=headers, params=params
            )
        if response.status_code == 401:
            raise HTTPException(status_code=502, detail="A chave OTCharts foi recusada.")
        if response.status_code == 403:
            raise HTTPException(status_code=403, detail="A chave não tem acesso ao book IQ Option.")
        if response.status_code == 429:
            raise HTTPException(status_code=429, detail="Limite de requisições OTCharts atingido.")
        response.raise_for_status()
        return response.json()
    except HTTPException:
        raise
    except httpx.HTTPStatusError as exc:
        raise HTTPException(status_code=502, detail=f"OTCharts respondeu HTTP {exc.response.status_code}.")
    except (httpx.HTTPError, ValueError):
        raise HTTPException(status_code=502, detail="Não foi possível consultar a OTCharts.")


@app.get("/health")
def health():
    return {
        "status": "ok",
        "service": "analisador-iq",
        "market_data_configured": bool(OTCHARTS_KEY),
        "market_data": "OTCharts IQ Option read-only"
    }


@app.get("/v1/market/usage")
async def market_usage():
    # OTCharts documents /v1/usage as a free, non-quota-consuming request.
    return await otcharts_get("/v1/usage")


@app.get("/v1/market/symbols")
async def market_symbols():
    data = await otcharts_get("/v1/symbols", {"venue": "iq"})
    symbols = data.get("symbols", [])
    # The free tier exposes up to five instruments. Do not assume more are available.
    return {"venue": "iq", "symbols": symbols}


@app.get("/v1/market/candles")
async def market_candles(
    symbol: str = Query(..., min_length=3, max_length=32),
    tf: int = Query(60),
    limit: int = Query(100, ge=30, le=300)
):
    if tf not in ALLOWED_TFS:
        raise HTTPException(status_code=422, detail="Timeframe permitido: 60, 300, 600 ou 900 segundos.")
    if symbol not in FREE_SYMBOLS:
        raise HTTPException(status_code=422, detail="Ativo fora da lista inicial do plano gratuito.")
    data = await otcharts_get("/v1/candles", {
        "venue": "iq", "symbol": symbol, "tf": tf, "limit": limit
    })
    candles = data.get("candles", [])
    if not candles:
        raise HTTPException(status_code=404, detail="A OTCharts não retornou candles para este ativo/timeframe.")
    closes = [float(c["close"]) for c in candles if "close" in c]
    analysis = analyze_closes(closes) if len(closes) >= 30 else None
    return {
        "venue": "iq",
        "symbol": symbol,
        "timeframe_seconds": tf,
        "count": len(candles),
        "candles": candles,
        "indicators": analysis
    }


@app.post("/v1/indicators")
def indicators(payload: CandleSeries):
    try:
        return analyze_closes(payload.closes)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc))
