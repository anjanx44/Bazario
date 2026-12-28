package com.bazario.orders.adapters.out.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.config.KafkaOperationalMetrics;
import com.bazario.orders.adapters.out.persistence.OutboxEventJpaEntity;
import com.bazario.orders.adapters.out.persistence.SpringDataOutboxEventRepository;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import com.bazario.orders.domain.model.OutboxStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxEventRelay {

    private final SpringDataOutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final KafkaOperationalMetrics operationalMetrics;

    @Value("${bazario.outbox.send-timeout-ms:10000}")
    private long sendTimeoutMs = 10_000L;

    @Value("${bazario.outbox.max-retries:5}")
    private int maxRetries = 5;

    @Scheduled(fixedDelayString = "${bazario.outbox.poll-interval-ms:2000}")
    @Transactional
    public void relayPendingEvents() {
        List<OutboxEventJpaEntity> pendingEvents =
                outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);

        if (pendingEvents.isEmpty()) {
            return;
        }

        log.debug("🔄 [Outbox Relay] Found {} pending outbox event(s) to publish", pendingEvents.size());

        for (OutboxEventJpaEntity eventEntity : pendingEvents) {
            processAndPublish(eventEntity);
            if (Thread.currentThread().isInterrupted()) {
                log.warn("⏸️ [Outbox Relay] Stopping this poll cycle after interruption");
                break;
            }
        }
    }

    public void processAndPublish(OutboxEventJpaEntity eventEntity) {
        long startedAt = System.nanoTime();
        boolean success = false;
        try {
            if (!"OrderPlacedEvent".equals(eventEntity.getEventType())) {
                throw new IllegalArgumentException("Unsupported outbox event type: " + eventEntity.getEventType());
            }

            OrderPlacedEvent event = objectMapper.readValue(eventEntity.getPayload(), OrderPlacedEvent.class);
            String partitionKey = event.customerId().toString();
            var result = kafkaTemplate.send(KafkaConfig.ORDERS_EVENTS_TOPIC, partitionKey, event)
                    .get(sendTimeoutMs, TimeUnit.MILLISECONDS);

            var metadata = result.getRecordMetadata();
            eventEntity.setStatus(OutboxStatus.PUBLISHED);
            eventEntity.setPublishedAt(ZonedDateTime.now());
            outboxEventRepository.save(eventEntity);
            success = true;
            log.info("✅ [Outbox Relay] Successfully published event to Kafka | OutboxId: {} | OrderId: {} | Partition: {} | Offset: {}",
                    eventEntity.getId(), event.orderId(), metadata.partition(), metadata.offset());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            recordFailure(eventEntity, e);
        } catch (Exception e) {
            recordFailure(eventEntity, e);
        } finally {
            operationalMetrics.recordOutboxPublish(success, System.nanoTime() - startedAt);
        }
    }

    private void recordFailure(OutboxEventJpaEntity eventEntity, Exception exception) {
        log.error("❌ [Outbox Relay] Error processing outbox event: {}", eventEntity.getId(), exception);
        eventEntity.setRetryCount(eventEntity.getRetryCount() + 1);
        if (eventEntity.getRetryCount() >= maxRetries) {
            eventEntity.setStatus(OutboxStatus.FAILED);
        }
        outboxEventRepository.save(eventEntity);
    }
}
