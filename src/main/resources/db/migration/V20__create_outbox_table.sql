CREATE TABLE outbox_event (
          id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
          event_type      VARCHAR(50) NOT NULL,
          payload         JSONB NOT NULL,
          is_published    BOOLEAN NOT NULL DEFAULT false,
          created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
          published_at    TIMESTAMPTZ NULL
);