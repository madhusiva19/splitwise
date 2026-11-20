-- Password reset reuses the emailed-code table: each code now has a purpose, and a user can
-- have one live code per purpose (a sign-up code and a reset code never replace each other).
ALTER TABLE email_verification_codes ADD COLUMN purpose VARCHAR(20) NOT NULL DEFAULT 'SIGNUP';
ALTER TABLE email_verification_codes DROP CONSTRAINT uk_email_verification_codes_user;
ALTER TABLE email_verification_codes
    ADD CONSTRAINT uk_email_verification_codes_user_purpose UNIQUE (user_id, purpose);
