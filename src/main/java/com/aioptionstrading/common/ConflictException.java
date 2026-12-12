package com.aioptionstrading.common;

/** A request that clashes with what is already stored, answered with HTTP 409. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
