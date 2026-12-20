package com.bazario.orders.adapters.out.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KafkaOrderEventPublisherTest {

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    @InjectMocks
    private KafkaOrderEventPublisher publisher;

    @Test
    void publishOrderPlaced_shouldSendEventWithCustomerIdAsPartitionKey() {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();

        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                "ORD-12345678",
                customerId,
                new BigDecimal("2500.00"),
                "PENDING",
                List.of(new OrderPlacedEvent.OrderItemPayload(UUID.randomUUID(), "Keyboard", 1, new BigDecimal("2500.00"))),
                Instant.now()
        );

        RecordMetadata metadata = new RecordMetadata(
                new TopicPartition(KafkaConfig.ORDERS_EVENTS_TOPIC, 0),
                0L,
                0,
                System.currentTimeMillis(),
                0,
                0
        );
        SendResult<String, Object> sendResult = new SendResult<>(null, metadata);
        CompletableFuture<SendResult<String, Object>> future = CompletableFuture.completedFuture(sendResult);

        when(kafkaTemplate.send(eq(KafkaConfig.ORDERS_EVENTS_TOPIC), eq(customerId.toString()), eq(event)))
                .thenReturn(future);

        publisher.publishOrderPlaced(event);

        verify(kafkaTemplate).send(eq(KafkaConfig.ORDERS_EVENTS_TOPIC), eq(customerId.toString()), eq(event));
    }
}
