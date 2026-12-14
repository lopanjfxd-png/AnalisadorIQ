import os
import secrets
from typing import Any

import httpx
from fastapi import Depends, FastAPI, Header, HTTPException, Query
from pydantic import BaseModel, Field

from .indicators import analyze_closes, atr

OTCHARTS_BASE = "https://otcharts.com"
OTCHARTS_KEY = os.getenv("OTCHARTS_API_KEY", "").strip()
APP_API_TOKEN = os.getenv("APP_API_TOKEN", "").strip()
ALLOWED_TFS = {60, 300, 600, 900}

app = FastAPI(title="Analisador IQ API", version="0.5.0")


class CandleSeries(BaseModel):
    closes: list[float] = Field(min_length=30, max_length=2000)


def require_app_token(authorization: str | None = Header(default=None)):
    if not APP_API_TOKEN:
        raise HTTPException(status_code=503, detail="API ainda não configurada com autenticação.")
    scheme, _, supplied = (authorization or "").partition(" ")
    if scheme.lower() != "bearer" or not supplied or not secrets.compare_digest(supplied, APP_API_TOKEN):
        raise HTTPException(status_code=401, detail="Autenticação necessária.")


async def otcharts_get(path: str, params: dict[str, Any] | None = None):
    if not OTCHARTS_KEY:
        raise HTTPException(status_code=503, detail="Fonte de mercado ainda não configurada no servidor.")
    headers = {
        "Authorization": f"Bearer {OTCHARTS_KEY}",
        "Accept": "application/json",
        "User-Agent": "AnalisadorIQ/0.5"
    }
    try:
        async with httpx.AsyncClient(timeout=20.0) as client:
            response = await client.get(f"{OTCHARTS_BASE}{path}", headers=headers, params=params)
        if response.status_code == 401:
            raise HTTPException(status_code=502, detail="A chave OTCharts foi recusada ou revogada.")
        if response.status_code == 402:
            raise HTTPException(status_code=402, detail="A OTCharts retornou HTTP 402: a chave foi reconhecida, mas o plano associado à conta não é aceito por este endpoint. Isso não é erro do token do aplicativo. Confira o plano ativo e fale com support@otcharts.com informando o código 402 antes de contratar ou alterar qualquer plano.")
        if response.status_code == 403:
            raise HTTPException(status_code=403, detail="A chave não tem acesso ao book IQ Option ou ao instrumento solicitado. Confira /v1/market/venues e os cinco instrumentos liberados no plano gratuito.")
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
        "authentication_configured": bool(APP_API_TOKEN),
        "market_data": "OTCharts IQ Option read-only"
    }


@app.get("/v1/market/usage", dependencies=[Depends(require_app_token)])
async def market_usage():
    return await otcharts_get("/v1/usage")


@app.get("/v1/market/venues", dependencies=[Depends(require_app_token)])
async def market_venues():
    return await otcharts_get("/v1/venues")


@app.get("/v1/market/symbols", dependencies=[Depends(require_app_token)])
async def market_symbols():
    return await otcharts_get("/v1/symbols", {"venue": "iq"})


@app.get("/v1/market/candles", dependencies=[Depends(require_app_token)])
async def market_candles(
    symbol: str = Query(..., min_length=3, max_length=40),
    tf: int = Query(60),
    limit: int = Query(100, ge=30, le=300)
):
    if tf not in ALLOWED_TFS:
        raise HTTPException(status_code=422, detail="Timeframe permitido: M1, M5, M10 ou M15.")
    data = await otcharts_get("/v1/candles", {
        "venue": "iq", "symbol": symbol, "tf": tf, "limit": limit
    })
    candles = data.get("candles", [])
    try:
        closes = [float(c["close"]) for c in candles]
        analysis = analyze_closes(closes) if len(closes) >= 30 else None
        volatility = atr(candles, 14)
    except (KeyError, TypeError, ValueError) as exc:
        raise HTTPException(status_code=502, detail="A fonte retornou candles inválidos.") from exc
    gaps = data.get("gaps") or {"runs": 0, "missingBars": 0}
    return {
        "venue": "iq",
        "symbol": data.get("symbol", symbol),
        "timeframe_seconds": tf,
        "count": len(candles),
        "gaps": gaps,
        "data_quality_warning": bool(gaps.get("runs", 0) or gaps.get("missingBars", 0)),
        "candles": candles,
        "indicators": analysis,
        "atr_14": volatility
    }


@app.post("/v1/indicators", dependencies=[Depends(require_app_token)])
def indicators(payload: CandleSeries):
    try:
        return analyze_closes(payload.closes)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc))
