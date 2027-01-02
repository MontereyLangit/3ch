-- メール認証の用途に 'login'（ログインの確認コード）を加える。CHECK 制約は変えられないので表を作り直す
CREATE TABLE email_verifications_old AS SELECT * FROM email_verifications;
DROP TABLE email_verifications;
CREATE TABLE email_verifications (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    email TEXT NOT NULL,
    purpose TEXT NOT NULL CHECK (purpose IN ('register','login','change')),
    token_hash TEXT NOT NULL UNIQUE,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at),
    consumed_at INTEGER
);
INSERT INTO email_verifications SELECT * FROM email_verifications_old;
DROP TABLE email_verifications_old;
