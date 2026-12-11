package com.aioptionstrading.common;

/** Raised when a requested resource does not exist, or does not belong to the requesting account. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
