-- Transactional outbox (#25).
-- The order row and this row are written in the SAME transaction, so there is no
-- window where the order exists but the event is lost (or the other way round).
CREATE TABLE outbox_event (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    aggregate_id UUID NOT NULL,              -- order id; also the Kafka message key
    event_type VARCHAR(64) NOT NULL,         -- e.g. orders.placed
    payload JSONB NOT NULL,                  -- the event as JSON, sent verbatim
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMP WITH TIME ZONE    -- NULL = still waiting for the relay
);

-- The relay only ever asks for "unpublished, oldest first". This index keeps that
-- query cheap even when the table grows; published rows are never scanned.
CREATE INDEX idx_outbox_unpublished ON outbox_event (published_at, created_at);
