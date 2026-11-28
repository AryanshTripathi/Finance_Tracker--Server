CREATE TABLE gmail_sync_state (
             id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
             user_id         UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
             history_id      VARCHAR(256) NOT NULL,
             created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
             updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);