package com.bazario.orders.adapters.out.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.orders.adapters.out.persistence.OutboxEventJpaEntity;
import com.bazario.orders.adapters.out.persistence.SpringDataOutboxEventRepository;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import com.bazario.orders.domain.model.OutboxStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.ZonedDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxEventRelay {

    private final SpringDataOutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;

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
        }
    }

    public void processAndPublish(OutboxEventJpaEntity eventEntity) {
        try {
            if ("OrderPlacedEvent".equals(eventEntity.getEventType())) {
                OrderPlacedEvent event = objectMapper.readValue(eventEntity.getPayload(), OrderPlacedEvent.class);
                String partitionKey = event.customerId().toString();

                kafkaTemplate.send(KafkaConfig.ORDERS_EVENTS_TOPIC, partitionKey, event)
                        .whenComplete((result, ex) -> {
                            if (ex == null) {
                                var metadata = result.getRecordMetadata();
                                log.info("✅ [Outbox Relay] Successfully published event to Kafka | OutboxId: {} | OrderId: {} | Partition: {} | Offset: {}",
                                        eventEntity.getId(), event.orderId(), metadata.partition(), metadata.offset());
                            } else {
                                log.error("❌ [Outbox Relay] Kafka publish callback failed for outbox id: {}", eventEntity.getId(), ex);
                            }
                        });

                eventEntity.setStatus(OutboxStatus.PUBLISHED);
                eventEntity.setPublishedAt(ZonedDateTime.now());
                outboxEventRepository.save(eventEntity);
            }
        } catch (Exception e) {
            log.error("❌ [Outbox Relay] Error processing outbox event: {}", eventEntity.getId(), e);
            eventEntity.setRetryCount(eventEntity.getRetryCount() + 1);
            if (eventEntity.getRetryCount() >= 5) {
                eventEntity.setStatus(OutboxStatus.FAILED);
            }
            outboxEventRepository.save(eventEntity);
        }
    }
}
