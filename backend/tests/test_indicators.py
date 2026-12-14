import pytest

from app.indicators import analyze_closes, atr, ema, rsi


def test_ema_returns_expected_initial_and_length():
    values = ema([1, 2, 3, 4], 3)
    assert len(values) == 4
    assert values[0] == 1
    assert values[-1] > values[-2]


def test_rsi_flat_market_is_neutral():
    assert rsi([10.0] * 20, 14) == 50.0


def test_rsi_up_only_is_100():
    assert rsi([float(i) for i in range(20)], 14) == 100.0


def test_atr_needs_period_plus_one_candles():
    candles = [{"high": 2, "low": 1, "close": 1.5}] * 14
    assert atr(candles, 14) is None


def test_atr_calculates_true_range():
    candles = [
        {"high": 11, "low": 9, "close": 10},
        {"high": 12, "low": 10, "close": 11},
        {"high": 13, "low": 11, "close": 12},
    ]
    assert atr(candles, 2) == pytest.approx(2.0)


def test_analysis_contains_macd_histogram():
    result = analyze_closes([float(i) for i in range(40)])
    assert "macd_histogram" in result
    assert result["trend"] == "bullish"


def test_analysis_rejects_non_finite_values():
    with pytest.raises(ValueError):
        analyze_closes([float("nan")] + [float(i) for i in range(30)])
