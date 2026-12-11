package com.aioptionstrading.marketdata.unusualwhales;

/**
 * A failed Unusual Whales request. Messages name the endpoint path and status only, never the
 * token or full request URL.
 */
public class UnusualWhalesException extends RuntimeException {

    private final String endpoint;
    private final int status;

    public UnusualWhalesException(String endpoint, int status, String message) {
        super(message);
        this.endpoint = endpoint;
        this.status = status;
    }

    public UnusualWhalesException(String endpoint, int status, String message, Throwable cause) {
        super(message, cause);
        this.endpoint = endpoint;
        this.status = status;
    }

    public String endpoint() {
        return endpoint;
    }

    /** HTTP status, or 0 when no response arrived. */
    public int status() {
        return status;
    }

    /** The token was missing or rejected (401). Retrying will not help. */
    public static class AuthenticationFailed extends UnusualWhalesException {
        public AuthenticationFailed(String endpoint) {
            super(endpoint, 401, "Unusual Whales rejected the API token for " + endpoint);
        }
    }

    /** The endpoint exists but the subscribed plan does not include it (403). */
    public static class NotEntitled extends UnusualWhalesException {
        public NotEntitled(String endpoint, String code) {
            super(endpoint, 403, "The Unusual Whales plan does not include " + endpoint
                    + (code == null ? "" : " (" + code + ")"));
        }
    }

    /** The request was malformed or named something that does not exist (400, 404, 422). */
    public static class InvalidRequest extends UnusualWhalesException {
        public InvalidRequest(String endpoint, int status) {
            super(endpoint, status, "Unusual Whales refused the request to " + endpoint + " with status " + status);
        }
    }

    /** The local monthly budget is used up, or the provider kept rate limiting after retries. */
    public static class QuotaExceeded extends UnusualWhalesException {
        public QuotaExceeded(String endpoint, String why) {
            super(endpoint, 429, "Unusual Whales request quota reached for " + endpoint + ": " + why);
        }
    }

    /** The provider kept failing or could not be reached after the allowed retries. */
    public static class Unavailable extends UnusualWhalesException {
        public Unavailable(String endpoint, int status, Throwable cause) {
            super(endpoint, status, "Unusual Whales is unavailable for " + endpoint
                    + (status > 0 ? " (status " + status + ")" : " (no response)"), cause);
        }
    }
}
