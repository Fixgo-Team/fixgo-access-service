-- Whether the user asked to keep the session on that login (RF1.2). Session expiry (RNF-20) is not applied here.
ALTER TABLE login_attempts
    ADD COLUMN remember_me BOOLEAN NOT NULL DEFAULT FALSE;
