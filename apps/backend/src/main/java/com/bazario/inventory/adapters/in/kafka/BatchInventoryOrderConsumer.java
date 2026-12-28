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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

    @Value("${spring.kafka.consumer.batch-group-id:" + BATCH_INVENTORY_CONSUMER_GROUP + "}")
    private String consumerGroup = BATCH_INVENTORY_CONSUMER_GROUP;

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
            acknowledgeAfterCommit(acknowledgment);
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
            Set<String> eventIdsInBatch = new HashSet<>();

            for (int i = 0; i < batchSize; i++) {
                OrderPlacedEvent event = events.get(i);
                String eventId = event.orderId().toString();

                if (!eventIdsInBatch.add(eventId)) {
                    log.warn("⏭️ [Batch Consumer] Skipping duplicate event within batch for Order: {}", event.orderId());
                    continue;
                }

                if (processedEventRepository.existsByEventIdAndConsumerGroup(eventId, consumerGroup)) {
                    log.warn("⏭️ [Batch Consumer] Skipping duplicate event for Order: {}", event.orderId());
                    continue;
                }

                // Execute bulk inventory reservation logic for each event
                processInventoryReservation(event);

                recordsToSave.add(ProcessedEventJpaEntity.builder()
                        .eventId(eventId)
                        .consumerGroup(consumerGroup)
                        .eventType("OrderPlacedEvent")
                        .build());
            }

            if (!recordsToSave.isEmpty()) {
                processedEventRepository.saveAll(recordsToSave);
            }

            if (acknowledgment != null) {
                acknowledgeAfterCommit(acknowledgment);
                log.info("✅ [Batch Inventory Consumer] Processed batch of {} events; acknowledgment scheduled after commit", batchSize);
            }
        } catch (Exception e) {
            log.error("❌ [Batch Inventory Consumer] Error processing event batch: {}", e.getMessage(), e);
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
        // Business logic placeholder for inventory reservation in batch
        log.debug("📦 Inventory reservation is not implemented for Order: {}", event.orderId());
    }
}
