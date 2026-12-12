-- INT-015 API access: callers, their role and the accounts they may reach. Tokens are stored as SHA-256 only.

CREATE TABLE api_principals (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    name         VARCHAR(80)  NOT NULL,
    token_sha256 VARCHAR(64)  NOT NULL,
    role         VARCHAR(10)  NOT NULL,
    created_at   DATETIME(6)  NOT NULL,
    revoked_at   DATETIME(6)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_api_principals_name UNIQUE (name),
    CONSTRAINT uq_api_principals_token UNIQUE (token_sha256),
    CONSTRAINT ck_api_principals_role CHECK (role IN ('VIEWER', 'OPERATOR', 'ADMIN'))
);

CREATE TABLE api_principal_accounts (
    principal_id BIGINT NOT NULL,
    account_id   BIGINT NOT NULL,
    PRIMARY KEY (principal_id, account_id),
    CONSTRAINT fk_api_principal_accounts_principal FOREIGN KEY (principal_id) REFERENCES api_principals (id),
    CONSTRAINT fk_api_principal_accounts_account FOREIGN KEY (account_id) REFERENCES accounts (id)
);
