-- SplitGrid V3: Pluggable verification_mode + SHIPPED_PARCEL remote physical delivery support.
-- Additive migration preserving all V1/V2 rows (existing milestones default to IN_PERSON_QR).
-- Run once via sg_owner before API startup.

ALTER TABLE milestones
  ADD COLUMN verification_mode TEXT NOT NULL DEFAULT 'IN_PERSON_QR'
    CHECK (verification_mode IN ('IN_PERSON_QR', 'SHIPPED_PARCEL'));

ALTER TABLE milestones DROP CONSTRAINT IF EXISTS milestones_status_check;
ALTER TABLE milestones
  ADD CONSTRAINT milestones_status_check CHECK (status IN (
    'PENDING',
    'SUBMITTED',
    'IN_TRANSIT',
    'DELIVERED_PENDING_INSPECTION',
    'DISPUTED',
    'RELEASED',
    'REFUNDED'
  ));

-- Shipment metadata for SHIPPED_PARCEL milestones (separate table parallel to delivery_proofs).
CREATE TABLE shipments (
  milestone_id UUID PRIMARY KEY REFERENCES milestones(id),
  courier_name TEXT NOT NULL CHECK (char_length(courier_name) BETWEEN 1 AND 80),
  tracking_number TEXT NOT NULL CHECK (char_length(tracking_number) BETWEEN 3 AND 80),
  dispatch_note TEXT CHECK (dispatch_note IS NULL OR char_length(dispatch_note) <= 500),
  shipped_by UUID NOT NULL REFERENCES users(id),
  dispatched_at TIMESTAMPTZ NOT NULL,
  delivery_status TEXT NOT NULL CHECK (delivery_status IN ('IN_TRANSIT', 'DELIVERED', 'LOST', 'RTO')),
  last_event_id TEXT UNIQUE,
  delivered_at TIMESTAMPTZ,
  inspection_expires_at TIMESTAMPTZ,
  inspection_window_seconds INTEGER NOT NULL CHECK (inspection_window_seconds > 0),
  confirmed_at TIMESTAMPTZ,
  release_source TEXT CHECK (release_source IS NULL OR release_source IN ('CLIENT_CONFIRM', 'AUTO_RELEASE')),
  CHECK (
    (delivery_status = 'IN_TRANSIT' AND delivered_at IS NULL AND inspection_expires_at IS NULL AND confirmed_at IS NULL AND release_source IS NULL)
    OR (delivery_status IN ('LOST', 'RTO') AND delivered_at IS NULL AND inspection_expires_at IS NULL AND confirmed_at IS NULL AND release_source IS NULL)
    OR (delivery_status = 'DELIVERED' AND delivered_at IS NOT NULL AND inspection_expires_at IS NOT NULL AND inspection_expires_at > delivered_at)
  ),
  CHECK ((confirmed_at IS NULL) = (release_source IS NULL)),
  CHECK (confirmed_at IS NULL OR delivery_status = 'DELIVERED')
);

CREATE INDEX ix_shipments_due_auto_release
  ON shipments (inspection_expires_at)
  WHERE delivery_status = 'DELIVERED' AND confirmed_at IS NULL;

-- Disabled internal system actor for deterministic AUTO_RELEASE and signed courier webhooks.
-- Cannot authenticate (enabled = FALSE, non-Argon2 hash). Satisfies idempotency_keys & audit_logs FKs.
INSERT INTO users (id, email, password_hash, role, enabled)
VALUES (
  '00000000-0000-4000-8000-0000000000ff',
  'system@splitgrid.internal',
  '!DISABLED!',
  'ADMIN',
  FALSE
)
ON CONFLICT (id) DO NOTHING;
