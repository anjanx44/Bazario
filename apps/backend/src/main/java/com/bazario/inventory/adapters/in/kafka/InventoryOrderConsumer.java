package com.bazario.inventory.adapters.in.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.inventory.adapters.out.persistence.ProcessedEventJpaEntity;
import com.bazario.inventory.adapters.out.persistence.SpringDataProcessedEventRepository;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryOrderConsumer {

    public static final String INVENTORY_CONSUMER_GROUP = "bazario-inventory-group";

    private final SpringDataProcessedEventRepository processedEventRepository;

    @Value("${spring.kafka.consumer.group-id:" + INVENTORY_CONSUMER_GROUP + "}")
    private String consumerGroup = INVENTORY_CONSUMER_GROUP;

    @KafkaListener(
            topics = KafkaConfig.ORDERS_EVENTS_TOPIC,
            groupId = "${spring.kafka.consumer.group-id:" + INVENTORY_CONSUMER_GROUP + "}"
    )
    @Transactional
    public void handleOrderPlaced(
            @Payload OrderPlacedEvent event,
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset,
            Acknowledgment acknowledgment
    ) {
        String eventId = event.orderId().toString();
        log.info("📦 [Inventory Consumer] Received OrderPlacedEvent | Order: {} (Number: {}) | Key: {} | Partition: {} | Offset: {} | Total: {}",
                event.orderId(), event.orderNumber(), key, partition, offset, event.totalAmount());

        try {
            // Idempotent Consumer: Deduplication check
            if (processedEventRepository.existsByEventIdAndConsumerGroup(eventId, consumerGroup)) {
                log.warn("⏭️ [Inventory Consumer] Duplicate event detected for Order: {} | Skipping duplicate processing", event.orderId());
                acknowledgeAfterCommit(acknowledgment);
                return;
            }

            processInventoryReservation(event);

            // Record that this event was successfully processed
            processedEventRepository.save(ProcessedEventJpaEntity.builder()
                    .eventId(eventId)
                    .consumerGroup(consumerGroup)
                    .eventType("OrderPlacedEvent")
                    .build());

            if (acknowledgment != null) {
                acknowledgeAfterCommit(acknowledgment);
                log.debug("✅ [Inventory Consumer] Scheduled acknowledgment for offset {} and order {}", offset, event.orderId());
            }
        } catch (Exception e) {
            log.error("❌ [Inventory Consumer] Error processing order event {}", event.orderId(), e);
            throw e;
        }
    }

    private void acknowledgeAfterCommit(Acknowledgment acknowledgment) {
        if (acknowledgment == null) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            acknowledgment.acknowledge();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                acknowledgment.acknowledge();
            }
        });
    }

    private void processInventoryReservation(OrderPlacedEvent event) {
        // Business logic placeholder for inventory reservation
    }
}
