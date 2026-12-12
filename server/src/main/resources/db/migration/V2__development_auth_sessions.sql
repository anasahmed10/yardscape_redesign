-- Access tokens are opaque and stored only as one-way hashes, like refresh tokens.
-- Existing sessions without an access hash cannot authenticate after this migration.
ALTER TABLE sessions ADD COLUMN access_token_hash text;
ALTER TABLE sessions ADD COLUMN access_expires_at timestamptz;
CREATE UNIQUE INDEX sessions_access_token_hash_idx ON sessions(access_token_hash) WHERE access_token_hash IS NOT NULL;

-- The development auth service normalizes addresses before looking up accounts.
CREATE UNIQUE INDEX users_email_case_insensitive_idx ON users(lower(email)) WHERE email IS NOT NULL;
