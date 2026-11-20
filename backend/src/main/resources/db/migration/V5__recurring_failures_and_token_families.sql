-- Recurring templates: count consecutive permanent failures so a template that can never run
-- (e.g. a participant has left the group) is paused instead of retried every hour forever.
ALTER TABLE recurring_expense_templates
    ADD COLUMN consecutive_failures INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN last_failure_reason  VARCHAR(255),
    ADD COLUMN deactivated_reason   VARCHAR(255);

-- Refresh tokens: every token issued by rotation keeps the family id of the login that started
-- the chain, so replaying an already-rotated token can revoke the whole family. Existing rows
-- each become their own family (their id), which is the safe default.
-- revoked_at lets a replay that arrives within a few seconds of rotation (two tabs refreshing at
-- once) be told apart from a real replay of a stolen token.
ALTER TABLE refresh_tokens
    ADD COLUMN family_id  VARCHAR(255),
    ADD COLUMN revoked_at TIMESTAMP WITH TIME ZONE;
UPDATE refresh_tokens SET family_id = id WHERE family_id IS NULL;
ALTER TABLE refresh_tokens
    ALTER COLUMN family_id SET NOT NULL;
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
