-- Shareable join links (and QR codes): one active link per group. The token is an unguessable
-- random string; anyone who opens it can see the group name, and a logged-in user can join.
CREATE TABLE group_invites (
    id          VARCHAR(36)  PRIMARY KEY,
    group_id    VARCHAR(36)  NOT NULL REFERENCES groups (id),
    token       VARCHAR(64)  NOT NULL UNIQUE,
    created_by  VARCHAR(36)  NOT NULL REFERENCES users (id),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at  TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_group_invites_group ON group_invites (group_id);
