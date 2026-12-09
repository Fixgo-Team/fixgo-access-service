-- RNF-18: while locked the user is disabled in the identity provider. The end of the lock stays in locked_until;
-- these columns remember that the provider still has to be re-enabled, even after locked_until is cleared.
ALTER TABLE accounts
    ADD COLUMN provider_enable_pending BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN provider_disabled_at    DATETIME(6) NULL,
    ADD KEY idx_accounts_provider_enable_pending (provider_enable_pending, locked_until);
