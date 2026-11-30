package com.bazario.orders.adapters.out.relay;

import com.bazario.orders.domain.model.OutboxEvent;
import com.bazario.orders.ports.out.OutboxPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Drains the outbox to Kafka (#25).
 *
 * Rules that keep it from losing events:
 * <ul>
 *   <li>Send first, mark {@code published_at} second. A crash between the two
 *       re-sends the event (at-least-once) instead of losing it.</li>
 *   <li>The send is awaited with a timeout, so "accepted by the producer buffer"
 *       is not mistaken for "the broker has it".</li>
 *   <li>On failure the row stays unpublished and the tick ends: the next tick
 *       retries the same row, in the same order.</li>
 * </ul>
 *
 * At-least-once means consumers must deduplicate; that is issues #26 and #27.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bazario.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private final OutboxPort outboxPort;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Value("${bazario.outbox.topic:orders.placed}")
    private String topic;

    @Value("${bazario.outbox.batch-size:50}")
    private int batchSize;

    @Value("${bazario.outbox.send-timeout-seconds:5}")
    private long sendTimeoutSeconds;

    @Scheduled(fixedDelayString = "${bazario.outbox.poll-interval-ms:1000}",
            initialDelayString = "${bazario.outbox.initial-delay-ms:2000}")
    public void publishPending() {
        List<OutboxEvent> pending = outboxPort.findUnpublished(batchSize);
        if (pending.isEmpty()) {
            return;
        }
        log.debug("Outbox tick: {} unpublished event(s)", pending.size());

        for (OutboxEvent event : pending) {
            try {
                // Key = aggregate id, so all events of one order land on one partition
                // and stay in order for the consumer.
                kafkaTemplate.send(topic, event.getAggregateId().toString(), event.getPayload())
                        .get(sendTimeoutSeconds, TimeUnit.SECONDS);
                outboxPort.markPublished(event.getId(), ZonedDateTime.now());
                log.info("Published {} for aggregate {}", event.getEventType(), event.getAggregateId());
            } catch (Exception e) {
                // Broker down or timeout: stop this tick, leave the row unpublished.
                // The next tick picks it up again - ordering is preserved because we
                // never skip ahead to a newer row.
                log.warn("Publishing {} for aggregate {} failed, will retry on next tick: {}",
                        event.getEventType(), event.getAggregateId(), e.getMessage());
                return;
            }
        }
    }
}
