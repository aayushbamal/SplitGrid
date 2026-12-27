-- SplitGrid V2 optional transactional outbox notifications (P1, from DATABASE_SCHEMA.md)

CREATE TABLE outbox_events (
  event_id UUID PRIMARY KEY REFERENCES ledger_transactions(id),
  attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  next_try_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  delivered_at TIMESTAMPTZ
);

CREATE TABLE delivered_events (
  event_id UUID PRIMARY KEY REFERENCES outbox_events(event_id),
  delivered_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
