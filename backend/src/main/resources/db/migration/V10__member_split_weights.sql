-- Income-fair splits: a relative weight per member (e.g. 60 and 40, or 3 and 2). Everyone starts
-- at 1, which makes a WEIGHTED split behave like an equal one until weights are set.
ALTER TABLE group_members ADD COLUMN weight NUMERIC(8, 2) NOT NULL DEFAULT 1;
