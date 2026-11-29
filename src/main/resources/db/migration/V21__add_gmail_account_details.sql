-- Address of the linked inbox, captured once at OAuth callback time (shown on the Integrations page).
ALTER TABLE oauth_token ADD COLUMN email VARCHAR(255) NULL;

-- Set on every successful poll. updated_at can't be used for this: Hibernate only bumps it
-- when a column actually changes, and history_id stays the same when no new mail arrived.
ALTER TABLE gmail_sync_state ADD COLUMN last_synced_at TIMESTAMPTZ NULL;

-- Dashboard list/summary queries filter by user and date range.
CREATE INDEX idx_transactions_user_date ON transactions (user_id, transaction_date DESC);
