from math import isfinite
from typing import Sequence


def ema(values: Sequence[float], period: int) -> list[float]:
    if period < 1:
        raise ValueError("O período da EMA deve ser positivo.")
    if not values:
        return []
    alpha = 2 / (period + 1)
    result = [float(values[0])]
    for value in values[1:]:
        result.append(float(value) * alpha + result[-1] * (1 - alpha))
    return result


def rsi(values: Sequence[float], period: int = 14) -> float | None:
    if period < 1:
        raise ValueError("O período do RSI deve ser positivo.")
    if len(values) <= period:
        return None
    changes = [float(values[i]) - float(values[i - 1]) for i in range(1, len(values))]
    gains = [max(change, 0.0) for change in changes]
    losses = [max(-change, 0.0) for change in changes]
    avg_gain = sum(gains[:period]) / period
    avg_loss = sum(losses[:period]) / period
    for gain, loss in zip(gains[period:], losses[period:]):
        avg_gain = (avg_gain * (period - 1) + gain) / period
        avg_loss = (avg_loss * (period - 1) + loss) / period
    if avg_loss == 0:
        return 100.0 if avg_gain > 0 else 50.0
    if avg_gain == 0:
        return 0.0
    return 100 - (100 / (1 + avg_gain / avg_loss))


def atr(candles: Sequence[dict], period: int = 14) -> float | None:
    """Wilder ATR over OHLC candles; returns the latest value."""
    if period < 1:
        raise ValueError("O período do ATR deve ser positivo.")
    if len(candles) < period + 1:
        return None
    true_ranges: list[float] = []
    previous_close = float(candles[0]["close"])
    for candle in candles[1:]:
        high = float(candle["high"])
        low = float(candle["low"])
        close = float(candle["close"])
        if not all(isfinite(v) for v in (high, low, close)) or high < low:
            raise ValueError("Candle OHLC inválido.")
        true_ranges.append(max(high - low, abs(high - previous_close), abs(low - previous_close)))
        previous_close = close
    value = sum(true_ranges[:period]) / period
    for true_range in true_ranges[period:]:
        value = (value * (period - 1) + true_range) / period
    return value


def analyze_closes(closes: Sequence[float]) -> dict:
    if len(closes) < 30:
        raise ValueError("São necessários pelo menos 30 fechamentos.")
    if not all(isfinite(float(value)) for value in closes):
        raise ValueError("Os fechamentos devem ser números finitos.")
    fast = ema(closes, 12)
    slow = ema(closes, 26)
    macd_line = [a - b for a, b in zip(fast, slow)]
    signal = ema(macd_line, 9)
    return {
        "rsi_14": rsi(closes, 14),
        "ema_12": fast[-1],
        "ema_26": slow[-1],
        "macd": macd_line[-1],
        "macd_signal": signal[-1],
        "macd_histogram": macd_line[-1] - signal[-1],
        "trend": "bullish" if fast[-1] > slow[-1] else "bearish" if fast[-1] < slow[-1] else "neutral",
    }
