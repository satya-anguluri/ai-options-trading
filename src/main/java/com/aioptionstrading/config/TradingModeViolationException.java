package com.aioptionstrading.config;

/** Raised when an action would mix paper and live trading. */
public class TradingModeViolationException extends RuntimeException {

    public TradingModeViolationException(String message) {
        super(message);
    }
}
