-- ActivityPub actors, signing keys, follows and blocks.
CREATE TABLE actors (
    id TEXT PRIMARY KEY NOT NULL, -- canonical ActivityPub actor URI
    type TEXT NOT NULL CHECK (type IN ('public','board_group','board_anonymous','external')),
    accounts_id TEXT UNIQUE, -- logical reference to PHOEBE D1 accounts.id
    board_id TEXT, -- logical reference to BBS D1 board
    preferred_username TEXT,
    name TEXT,
    inbox TEXT NOT NULL,
    shared_inbox TEXT,
    outbox TEXT,
    followers TEXT,
    following TEXT,
    document_json TEXT,
    fetched_at INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    CHECK (type = 'external' OR preferred_username IS NOT NULL),
    CHECK (
        (type = 'public' AND accounts_id IS NOT NULL AND board_id IS NULL) OR
        (type IN ('board_group','board_anonymous') AND accounts_id IS NULL AND board_id IS NOT NULL) OR
        (type = 'external' AND accounts_id IS NULL AND board_id IS NULL)
    )
);
CREATE UNIQUE INDEX uq_actors_board_type ON actors(board_id,type) WHERE board_id IS NOT NULL;
CREATE UNIQUE INDEX uq_actors_local_username ON actors(preferred_username COLLATE NOCASE) WHERE type <> 'external';

-- Display-only star for external actors. No local permissions.
CREATE TABLE external_actor_caps (
    actors_id TEXT PRIMARY KEY NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL
);

CREATE TABLE actor_keys (
    id TEXT PRIMARY KEY NOT NULL, -- key URI
    actors_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    public_key TEXT NOT NULL,
    private_key_encrypted BLOB, -- only local actors; encryption key outside DB
    created_at INTEGER NOT NULL,
    revoked_at INTEGER
);

CREATE TABLE actor_follows (
    follower_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    following_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    activity_id TEXT UNIQUE,
    status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','accepted','rejected')),
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (follower_id,following_id),
    CHECK (follower_id <> following_id)
);

CREATE TABLE actor_blocks (
    blocker_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    blocked_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (blocker_id,blocked_id),
    CHECK (blocker_id <> blocked_id)
);
