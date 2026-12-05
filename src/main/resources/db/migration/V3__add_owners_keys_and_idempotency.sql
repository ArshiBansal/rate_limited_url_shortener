CREATE TABLE link_owners (
    id VARCHAR(36) PRIMARY KEY,
    name VARCHAR(120) NOT NULL
);

INSERT INTO link_owners (id, name)
VALUES ('00000000-0000-0000-0000-000000000001', 'Default owner');

ALTER TABLE short_links
    ADD COLUMN owner_id VARCHAR(36) NOT NULL
    DEFAULT '00000000-0000-0000-0000-000000000001'
    REFERENCES link_owners(id);

CREATE INDEX short_links_owner_created_at_idx ON short_links (owner_id, created_at DESC);

CREATE TABLE api_keys (
    id VARCHAR(36) PRIMARY KEY,
    owner_id VARCHAR(36) NOT NULL REFERENCES link_owners(id),
    key_hash VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at TIMESTAMPTZ
);

CREATE INDEX api_keys_owner_active_idx ON api_keys (owner_id, active);

CREATE TABLE link_idempotency (
    owner_id VARCHAR(36) NOT NULL REFERENCES link_owners(id),
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    alias VARCHAR(32) REFERENCES short_links(alias),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_id, idempotency_key)
);

CREATE INDEX link_idempotency_created_at_idx ON link_idempotency (created_at);
