-- SplitGrid V4: Lock SHIPPED_PARCEL inspection window inside immutable milestone terms.
-- Prevents a worker from unilaterally shortening the client's inspection window at dispatch time.
-- Pre-V4 rows keep NULL and fall back to the server-side safe default (>= 86400s unless lab flag enabled).

ALTER TABLE milestones
  ADD COLUMN inspection_window_seconds INTEGER
    CHECK (inspection_window_seconds IS NULL OR inspection_window_seconds > 0);
