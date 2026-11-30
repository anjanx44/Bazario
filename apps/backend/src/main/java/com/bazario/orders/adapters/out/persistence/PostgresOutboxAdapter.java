package com.bazario.orders.adapters.out.persistence;

import com.bazario.orders.domain.model.OutboxEvent;
import com.bazario.orders.ports.out.OutboxPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Plain JDBC on purpose: the payload column is {@code jsonb}, and sending a String
 * through JPA would need a JSON type mapping that only adds ceremony here.
 * {@code ?::jsonb} makes the cast explicit and keeps the stored text byte-for-byte
 * identical to what the relay later sends to Kafka.
 *
 * Because it uses the same DataSource, {@link #append} still joins the caller's
 * transaction - that is the whole point of the outbox.
 */
@Component
@RequiredArgsConstructor
public class PostgresOutboxAdapter implements OutboxPort {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<OutboxEvent> MAPPER = (rs, rowNum) -> OutboxEvent.builder()
            .id(rs.getObject("id", UUID.class))
            .aggregateId(rs.getObject("aggregate_id", UUID.class))
            .eventType(rs.getString("event_type"))
            .payload(rs.getString("payload"))
            .createdAt(toZoned(rs, "created_at"))
            .publishedAt(toZoned(rs, "published_at"))
            .build();

    private static ZonedDateTime toZoned(ResultSet rs, String column) throws SQLException {
        java.sql.Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant().atZone(java.time.ZoneOffset.UTC);
    }

    @Override
    public void append(OutboxEvent event) {
        jdbcTemplate.update("""
                INSERT INTO outbox_event (id, aggregate_id, event_type, payload, created_at, published_at)
                VALUES (?, ?, ?, ?::jsonb, COALESCE(?, CURRENT_TIMESTAMP), ?)
                """,
                event.getId() != null ? event.getId() : UUID.randomUUID(),
                event.getAggregateId(),
                event.getEventType(),
                event.getPayload(),
                event.getCreatedAt() == null ? null : java.sql.Timestamp.from(event.getCreatedAt().toInstant()),
                event.getPublishedAt() == null ? null : java.sql.Timestamp.from(event.getPublishedAt().toInstant()));
    }

    @Override
    public List<OutboxEvent> findUnpublished(int limit) {
        return jdbcTemplate.query("""
                SELECT id, aggregate_id, event_type, payload, created_at, published_at
                FROM outbox_event
                WHERE published_at IS NULL
                ORDER BY created_at
                LIMIT ?
                """, MAPPER, limit);
    }

    @Override
    public void markPublished(UUID id, ZonedDateTime publishedAt) {
        jdbcTemplate.update("UPDATE outbox_event SET published_at = ? WHERE id = ?",
                java.sql.Timestamp.from(publishedAt.toInstant()), id);
    }
}
