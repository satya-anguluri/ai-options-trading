-- INT-003 Option Omega sign-in. One row per provider. The refresh token and any client secret are
-- stored only encrypted (AES-256-GCM, key from OPTION_OMEGA_TOKEN_KEY); access tokens stay in memory.

CREATE TABLE oauth_sign_ins (
    provider          VARCHAR(40)   NOT NULL,
    issuer            VARCHAR(500)  NOT NULL,
    client_id         VARCHAR(500)  NOT NULL,
    client_secret_enc VARCHAR(2000) NULL,
    refresh_token_enc VARCHAR(4000) NULL,
    scope             VARCHAR(1000) NULL,
    signed_in_by      VARCHAR(80)   NOT NULL,
    signed_in_at      DATETIME(6)   NOT NULL,
    updated_at        DATETIME(6)   NOT NULL,
    PRIMARY KEY (provider)
);
