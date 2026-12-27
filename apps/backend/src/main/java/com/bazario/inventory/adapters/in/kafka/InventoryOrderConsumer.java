package com.bazario.inventory.adapters.in.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryOrderConsumer {

    @KafkaListener(
            topics = KafkaConfig.ORDERS_EVENTS_TOPIC,
            groupId = "${spring.kafka.consumer.group-id:bazario-inventory-group}"
    )
    public void handleOrderPlaced(
            @Payload OrderPlacedEvent event,
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset,
            Acknowledgment acknowledgment
    ) {
        log.info("📦 [Inventory Consumer] Received OrderPlacedEvent | Order: {} (Number: {}) | Key: {} | Partition: {} | Offset: {} | Total: {}",
                event.orderId(), event.orderNumber(), key, partition, offset, event.totalAmount());

        try {
            processInventoryReservation(event);
            if (acknowledgment != null) {
                acknowledgment.acknowledge();
                log.debug("✅ [Inventory Consumer] Acknowledged offset {} for order {}", offset, event.orderId());
            }
        } catch (Exception e) {
            log.error("❌ [Inventory Consumer] Error processing order event {}: {}", event.orderId(), e.getMessage());
            throw e;
        }
    }

    private void processInventoryReservation(OrderPlacedEvent event) {
        // Business logic placeholder for inventory reservation
    }
}
