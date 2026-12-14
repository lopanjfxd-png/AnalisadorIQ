from math import sqrt
from typing import Sequence

def ema(values: Sequence[float], period: int) -> list[float]:
    if not values:
        return []
    alpha = 2 / (period + 1)
    result = [float(values[0])]
    for value in values[1:]:
        result.append(float(value) * alpha + result[-1] * (1 - alpha))
    return result

def rsi(values: Sequence[float], period: int = 14) -> float | None:
    if len(values) <= period:
        return None
    changes = [values[i] - values[i - 1] for i in range(1, len(values))]
    gains = [max(change, 0.0) for change in changes]
    losses = [max(-change, 0.0) for change in changes]
    avg_gain = sum(gains[:period]) / period
    avg_loss = sum(losses[:period]) / period
    for gain, loss in zip(gains[period:], losses[period:]):
        avg_gain = (avg_gain * (period - 1) + gain) / period
        avg_loss = (avg_loss * (period - 1) + loss) / period
    if avg_loss == 0:
        return 100.0
    return 100 - (100 / (1 + avg_gain / avg_loss))

def analyze_closes(closes: Sequence[float]) -> dict:
    if len(closes) < 30:
        raise ValueError("São necessários pelo menos 30 fechamentos.")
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
        "trend": "bullish" if fast[-1] > slow[-1] else "bearish" if fast[-1] < slow[-1] else "neutral",
    }
