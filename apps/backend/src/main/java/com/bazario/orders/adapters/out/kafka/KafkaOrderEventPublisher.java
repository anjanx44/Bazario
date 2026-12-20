package com.bazario.orders.adapters.out.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import com.bazario.orders.ports.out.OrderEventPublisherPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaOrderEventPublisher implements OrderEventPublisherPort {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Override
    public void publishOrderPlaced(OrderPlacedEvent event) {
        String partitionKey = event.customerId().toString();

        CompletableFuture<SendResult<String, Object>> future =
                kafkaTemplate.send(KafkaConfig.ORDERS_EVENTS_TOPIC, partitionKey, event);

        future.whenComplete((result, ex) -> {
            if (ex == null) {
                var metadata = result.getRecordMetadata();
                log.info("✅ [Kafka Producer] Sent OrderPlacedEvent | OrderId: {} | Key: {} | Partition: {} | Offset: {}",
                        event.orderId(), partitionKey, metadata.partition(), metadata.offset());
            } else {
                log.error("❌ [Kafka Producer] Failed to send OrderPlacedEvent | OrderId: {}", event.orderId(), ex);
            }
        });
    }
}
