package com.bazario.orders.adapters.out.persistence;

import com.bazario.orders.domain.event.OrderPlacedEvent;
import com.bazario.orders.domain.model.OutboxStatus;
import com.bazario.orders.ports.out.OrderEventPublisherPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@Primary
@RequiredArgsConstructor
public class OutboxOrderEventPublisher implements OrderEventPublisherPort {

    private final SpringDataOutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    @Override
    public void publishOrderPlaced(OrderPlacedEvent event) {
        try {
            String payload = objectMapper.writeValueAsString(event);
            OutboxEventJpaEntity outboxEvent = OutboxEventJpaEntity.builder()
                    .aggregateType("ORDER")
                    .aggregateId(event.orderId().toString())
                    .eventType("OrderPlacedEvent")
                    .payload(payload)
                    .status(OutboxStatus.PENDING)
                    .retryCount(0)
                    .build();

            OutboxEventJpaEntity saved = outboxEventRepository.save(outboxEvent);
            log.info("📦 [Transactional Outbox] Saved event in DB outbox | OutboxId: {} | OrderId: {}",
                    saved.getId(), event.orderId());
        } catch (Exception e) {
            log.error("❌ [Transactional Outbox] Failed to serialize and save outbox event for order: {}", event.orderId(), e);
            throw new IllegalStateException("Failed to persist outbox event", e);
        }
    }
}
