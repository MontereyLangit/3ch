-- Posts mapped to ActivityPub objects.
CREATE TABLE objects (
    id TEXT PRIMARY KEY NOT NULL, -- ActivityPub object URI
    actors_id TEXT NOT NULL REFERENCES actors(id),
    board_id TEXT NOT NULL, -- logical reference to BBS D1 board
    thread_key INTEGER NOT NULL,
    res_no INTEGER CHECK (res_no IS NULL OR res_no > 0), -- NULL while the post is being written
    community TEXT, -- external Group actor URI that owns the thread
    created_at INTEGER NOT NULL,
    deleted_at INTEGER
);
CREATE UNIQUE INDEX uq_objects_post ON objects(board_id,thread_key,res_no);
CREATE INDEX idx_objects_actor ON objects(actors_id,created_at);
CREATE INDEX idx_objects_threads ON objects(board_id,created_at) WHERE res_no = 1;

-- Activities waiting for delivery. Queue messages refer to these rows.
CREATE TABLE outbound_activities (
    id TEXT PRIMARY KEY NOT NULL, -- activity URI
    actors_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE, -- signer
    activity_json TEXT NOT NULL,
    created_at INTEGER NOT NULL
);
CREATE INDEX idx_outbound_activities_created ON outbound_activities(created_at);

CREATE INDEX idx_actor_keys_active ON actor_keys(actors_id,created_at) WHERE revoked_at IS NULL;
CREATE INDEX idx_actor_follows_following ON actor_follows(following_id,status);
