-- Sign-up email verification with a one-time code.

-- Accounts that existed before verification was added are trusted as they are.
ALTER TABLE users ADD COLUMN email_verified BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE users SET email_verified = TRUE;

-- At most one live code per user. Only a hash of the code is stored.
CREATE TABLE email_verification_codes (
    id           VARCHAR(255) NOT NULL PRIMARY KEY,
    user_id      VARCHAR(255) NOT NULL,
    code_hash    VARCHAR(255) NOT NULL,
    expires_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts     INTEGER NOT NULL DEFAULT 0,
    -- For the resend cooldown and the hourly send cap.
    last_sent_at TIMESTAMP WITH TIME ZONE NOT NULL,
    sends_window_start TIMESTAMP WITH TIME ZONE NOT NULL,
    sends_in_window    INTEGER NOT NULL DEFAULT 1,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_email_verification_codes_user UNIQUE (user_id),
    CONSTRAINT fk_email_verification_codes_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);
