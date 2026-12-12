package com.aioptionstrading;

import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Bearer tokens for API tests. The admin token's hash is configured in application-test.yml. */
public final class TestAuth {

    public static final String ADMIN_TOKEN = "aot_test-admin-token-not-a-real-secret";

    private TestAuth() {
    }

    public static RequestPostProcessor admin() {
        return bearer(ADMIN_TOKEN);
    }

    public static RequestPostProcessor bearer(String token) {
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
    }
}
