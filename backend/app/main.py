from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
from .indicators import analyze_closes

app = FastAPI(title="Analisador IQ API", version="0.1.0")

class CandleSeries(BaseModel):
    closes: list[float] = Field(min_length=30, max_length=2000)

@app.get("/health")
def health():
    return {"status": "ok", "service": "analisador-iq", "market_data": "not_connected"}

@app.post("/v1/indicators")
def indicators(payload: CandleSeries):
    try:
        return analyze_closes(payload.closes)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc))
