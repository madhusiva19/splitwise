-- A group-invitation notification carries the invite link's token, so tapping it in the bell
-- opens the invitation page. Null for every other kind of notification.
ALTER TABLE notifications ADD COLUMN invite_token VARCHAR(64);
