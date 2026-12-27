package com.bazario.inventory.adapters.in.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.inventory.adapters.out.persistence.ProcessedEventJpaEntity;
import com.bazario.inventory.adapters.out.persistence.SpringDataProcessedEventRepository;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * High-Throughput Batch Consumer for OrderPlacedEvents.
 * Processes multiple messages per poll loop, minimizing DB transaction overhead
 * and acknowledging offsets in bulk for high message volume.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BatchInventoryOrderConsumer {

    public static final String BATCH_INVENTORY_CONSUMER_GROUP = "bazario-batch-inventory-group";

    private final SpringDataProcessedEventRepository processedEventRepository;

    @KafkaListener(
            topics = KafkaConfig.ORDERS_EVENTS_TOPIC,
            groupId = "${spring.kafka.consumer.batch-group-id:" + BATCH_INVENTORY_CONSUMER_GROUP + "}",
            containerFactory = "batchKafkaListenerContainerFactory"
    )
    @Transactional
    public void handleOrderPlacedBatch(
            @Payload List<OrderPlacedEvent> events,
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) List<String> keys,
            @Header(KafkaHeaders.RECEIVED_PARTITION) List<Integer> partitions,
            @Header(KafkaHeaders.OFFSET) List<Long> offsets,
            Acknowledgment acknowledgment
    ) {
        if (events == null || events.isEmpty()) {
            if (acknowledgment != null) {
                acknowledgment.acknowledge();
            }
            return;
        }

        int batchSize = events.size();
        log.info("🚀 [Batch Inventory Consumer] Received batch of {} events | Partitions: {} | Offsets: {}..{}",
                batchSize,
                partitions != null ? partitions : "N/A",
                offsets != null && !offsets.isEmpty() ? offsets.get(0) : "N/A",
                offsets != null && !offsets.isEmpty() ? offsets.get(offsets.size() - 1) : "N/A");

        try {
            List<ProcessedEventJpaEntity> recordsToSave = new ArrayList<>();

            for (int i = 0; i < batchSize; i++) {
                OrderPlacedEvent event = events.get(i);
                String eventId = event.orderId().toString();

                if (processedEventRepository.existsByEventIdAndConsumerGroup(eventId, BATCH_INVENTORY_CONSUMER_GROUP)) {
                    log.warn("⏭️ [Batch Consumer] Skipping duplicate event for Order: {}", event.orderId());
                    continue;
                }

                // Execute bulk inventory reservation logic for each event
                processInventoryReservation(event);

                recordsToSave.add(ProcessedEventJpaEntity.builder()
                        .eventId(eventId)
                        .consumerGroup(BATCH_INVENTORY_CONSUMER_GROUP)
                        .eventType("OrderPlacedEvent")
                        .build());
            }

            if (!recordsToSave.isEmpty()) {
                processedEventRepository.saveAll(recordsToSave);
            }

            if (acknowledgment != null) {
                acknowledgment.acknowledge();
                log.info("✅ [Batch Inventory Consumer] Successfully processed and acknowledged batch of {} events", batchSize);
            }
        } catch (Exception e) {
            log.error("❌ [Batch Inventory Consumer] Error processing event batch: {}", e.getMessage(), e);
            throw e;
        }
    }

    private void processInventoryReservation(OrderPlacedEvent event) {
        // Business logic placeholder for inventory reservation in batch
        log.debug("📦 Reserving inventory for Order: {}", event.orderId());
    }
}
