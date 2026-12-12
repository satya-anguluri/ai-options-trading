package com.aioptionstrading.research.optionomega.oauth;

/** A sign-in step failed. Messages never contain a code, token or secret. */
public class OAuthException extends RuntimeException {

    public OAuthException(String message) {
        super(message);
    }

    public OAuthException(String message, Throwable cause) {
        super(message, cause);
    }
}
