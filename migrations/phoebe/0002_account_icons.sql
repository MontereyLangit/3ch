-- Public icon of a registered account. The image is stored in R2 as icons/<name>.png.
CREATE TABLE account_icons (
    accounts_id TEXT PRIMARY KEY NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    name TEXT NOT NULL UNIQUE, -- random; used in the public URL
    updated_at INTEGER NOT NULL
);
