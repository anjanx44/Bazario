package com.bazario.orders.domain.model;

import lombok.*;

import java.time.ZonedDateTime;
import java.util.UUID;

/**
 * One row of the transactional outbox: "an event that must be published".
 *
 * It is deliberately free of Kafka types. The domain only says what happened;
 * the relay adapter is the only thing that knows how it travels.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OutboxEvent {
    private UUID id;
    private UUID aggregateId;
    private String eventType;
    private String payload;
    private ZonedDateTime createdAt;
    private ZonedDateTime publishedAt;
}
