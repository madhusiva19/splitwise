-- "Log out of all devices": access tokens issued before this moment are refused, so other
-- devices are signed out at once instead of when their 15-minute token runs out.
ALTER TABLE users ADD COLUMN sessions_revoked_at TIMESTAMP WITH TIME ZONE;
