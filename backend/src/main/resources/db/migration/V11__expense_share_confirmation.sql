-- Confirm or dispute an expense: each participant can mark their share "looks right" or dispute it.
-- Expenses that already exist were never put to anyone, so they start out CONFIRMED; new shares
-- start PENDING.
ALTER TABLE expense_shares ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED';
ALTER TABLE expense_shares ALTER COLUMN status SET DEFAULT 'PENDING';
ALTER TABLE expense_shares ADD COLUMN dispute_reason VARCHAR(200);
ALTER TABLE expense_shares ADD COLUMN responded_at TIMESTAMP WITH TIME ZONE;
