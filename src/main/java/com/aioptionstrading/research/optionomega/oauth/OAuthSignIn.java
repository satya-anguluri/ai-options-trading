package com.aioptionstrading.research.optionomega.oauth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A stored sign-in. Secrets are held only as {@link TokenCipher} text. */
@Entity
@Table(name = "oauth_sign_ins")
public class OAuthSignIn {

    @Id
    @Column(length = 40)
    private String provider;

    @Column(nullable = false, length = 500)
    private String issuer;

    @Column(name = "client_id", nullable = false, length = 500)
    private String clientId;

    @Column(name = "client_secret_enc", length = 2000)
    private String clientSecretEnc;

    @Column(name = "refresh_token_enc", length = 4000)
    private String refreshTokenEnc;

    @Column(length = 1000)
    private String scope;

    @Column(name = "signed_in_by", nullable = false, length = 80)
    private String signedInBy;

    @Column(name = "signed_in_at", nullable = false)
    private Instant signedInAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected OAuthSignIn() {
    }

    public OAuthSignIn(String provider, String issuer, String clientId, String clientSecretEnc, String refreshTokenEnc,
            String scope, String signedInBy, Instant at) {
        this.provider = provider;
        this.issuer = issuer;
        this.clientId = clientId;
        this.clientSecretEnc = clientSecretEnc;
        this.refreshTokenEnc = refreshTokenEnc;
        this.scope = scope;
        this.signedInBy = signedInBy;
        this.signedInAt = at;
        this.updatedAt = at;
    }

    public String getProvider() {
        return provider;
    }

    public String getIssuer() {
        return issuer;
    }

    public String getClientId() {
        return clientId;
    }

    public String getClientSecretEnc() {
        return clientSecretEnc;
    }

    public String getRefreshTokenEnc() {
        return refreshTokenEnc;
    }

    public String getScope() {
        return scope;
    }

    public String getSignedInBy() {
        return signedInBy;
    }

    public Instant getSignedInAt() {
        return signedInAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /** A rotated refresh token replaces the old one. */
    public void replaceRefreshToken(String refreshTokenEnc, Instant at) {
        this.refreshTokenEnc = refreshTokenEnc;
        this.updatedAt = at;
    }
}
