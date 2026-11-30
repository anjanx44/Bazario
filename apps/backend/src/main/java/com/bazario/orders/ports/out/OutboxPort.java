package com.bazario.orders.ports.out;

import com.bazario.orders.domain.model.OutboxEvent;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Outbound port of the outbox pattern.
 *
 * {@link #append} is called from inside the order transaction: if the order
 * rolls back, the appended event rolls back with it.
 */
public interface OutboxPort {

    void append(OutboxEvent event);

    /** Oldest unpublished events first, capped at {@code limit} so one tick stays short. */
    List<OutboxEvent> findUnpublished(int limit);

    /** Called only after the broker acknowledged the send. */
    void markPublished(UUID id, ZonedDateTime publishedAt);
}
