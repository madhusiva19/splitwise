-- What a group is for: FRIENDS (the default, and what every existing group becomes), HOUSEHOLD
-- or TRAVEL. The type decides which extra tabs the app shows; the group's data is the same.
ALTER TABLE groups ADD COLUMN group_type VARCHAR(20) NOT NULL DEFAULT 'FRIENDS';
