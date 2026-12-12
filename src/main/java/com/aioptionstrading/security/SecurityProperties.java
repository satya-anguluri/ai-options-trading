package com.aioptionstrading.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param bootstrapAdminTokenSha256 SHA-256 (hex) of the first admin token. When set and no active
 *     admin exists, an admin named {@code bootstrap-admin} is created with it at startup. Only the
 *     hash is configured; the token itself never goes in a file or an environment variable.
 */
@ConfigurationProperties("security")
public record SecurityProperties(String bootstrapAdminTokenSha256) {

    public SecurityProperties {
        if (bootstrapAdminTokenSha256 != null && bootstrapAdminTokenSha256.isBlank()) {
            bootstrapAdminTokenSha256 = null;
        }
        if (bootstrapAdminTokenSha256 != null && !bootstrapAdminTokenSha256.matches("[0-9a-f]{64}")) {
            throw new IllegalStateException(
                    "SECURITY_BOOTSTRAP_ADMIN_TOKEN_SHA256 must be the 64-character hex SHA-256 of the token");
        }
    }
}
