-- INT-012: the paper account each in-app paper portfolio trades in. The link is recorded when the
-- application opens the account, so a portfolio never attaches to an account that only shares its name.

CREATE TABLE paper_portfolio_accounts (
    portfolio_id VARCHAR(40) NOT NULL,
    account_id   BIGINT      NOT NULL,
    created_at   DATETIME(6) NOT NULL,
    PRIMARY KEY (portfolio_id),
    CONSTRAINT uq_paper_portfolio_accounts_account UNIQUE (account_id),
    CONSTRAINT fk_paper_portfolio_accounts_account FOREIGN KEY (account_id) REFERENCES accounts (id)
);
