package com.aioptionstrading.broker;

/**
 * A broker call failed. Messages name the operation and status only; they never carry
 * credentials or request bodies.
 */
public class BrokerException extends RuntimeException {

    private final int status;

    public BrokerException(String message, int status) {
        super(message);
        this.status = status;
    }

    public BrokerException(String message, int status, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    /** The HTTP status, or 0 when no response arrived. */
    public int status() {
        return status;
    }

    /** The broker refused the request, for example for buying power or an unsupported order. */
    public static class Rejected extends BrokerException {
        public Rejected(String message, int status) {
            super(message, status);
        }
    }

    /** The broker has no such order or object. */
    public static class NotFound extends BrokerException {
        public NotFound(String message) {
            super(message, 404);
        }
    }

    /** The keys were refused. Not retried. */
    public static class AuthenticationFailed extends BrokerException {
        public AuthenticationFailed(String message, int status) {
            super(message, status);
        }
    }

    /** The broker could not be reached, or kept failing or rate limiting after retries. */
    public static class Unavailable extends BrokerException {
        public Unavailable(String message, int status, Throwable cause) {
            super(message, status, cause);
        }
    }

    /**
     * A request that changes state may or may not have reached the broker. It must be reconciled
     * by looking the order up before anything is sent again.
     */
    public static class OutcomeUnknown extends BrokerException {
        public OutcomeUnknown(String message, int status, Throwable cause) {
            super(message, status, cause);
        }
    }
}
