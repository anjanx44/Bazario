package com.bazario.orders.adapters.out.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.config.KafkaOperationalMetrics;
import com.bazario.orders.adapters.out.persistence.OutboxEventJpaEntity;
import com.bazario.orders.adapters.out.persistence.SpringDataOutboxEventRepository;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import com.bazario.orders.domain.model.OutboxStatus;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxEventRelayTest {

    @Mock
    private SpringDataOutboxEventRepository outboxEventRepository;

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private KafkaOperationalMetrics operationalMetrics;

    @InjectMocks
    private OutboxEventRelay outboxEventRelay;

    @Test
    void relayPendingEvents_shouldPublishToKafkaAndMarkAsPublished() throws Exception {
        UUID outboxId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();

        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                "ORD-99881122",
                customerId,
                new BigDecimal("3500.00"),
                "PENDING",
                List.of(new OrderPlacedEvent.OrderItemPayload(UUID.randomUUID(), "Headphones", 1, new BigDecimal("3500.00"))),
                Instant.now()
        );

        String payload = "{\"orderId\":\"" + orderId + "\"}";
        OutboxEventJpaEntity pendingEvent = OutboxEventJpaEntity.builder()
                .id(outboxId)
                .aggregateType("ORDER")
                .aggregateId(orderId.toString())
                .eventType("OrderPlacedEvent")
                .payload(payload)
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createdAt(ZonedDateTime.now())
                .build();

        when(outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .thenReturn(List.of(pendingEvent));
        when(objectMapper.readValue(payload, OrderPlacedEvent.class)).thenReturn(event);

        RecordMetadata metadata = new RecordMetadata(
                new TopicPartition(KafkaConfig.ORDERS_EVENTS_TOPIC, 1),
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

        outboxEventRelay.relayPendingEvents();

        verify(kafkaTemplate).send(eq(KafkaConfig.ORDERS_EVENTS_TOPIC), eq(customerId.toString()), eq(event));
        assertEquals(OutboxStatus.PUBLISHED, pendingEvent.getStatus());
        assertNotNull(pendingEvent.getPublishedAt());
        verify(outboxEventRepository).save(pendingEvent);
        verify(operationalMetrics).recordOutboxPublish(eq(true), anyLong());
    }

    @Test
    void processAndPublish_shouldIncrementRetryCountOnFailure() throws Exception {
        UUID outboxId = UUID.randomUUID();
        OutboxEventJpaEntity pendingEvent = OutboxEventJpaEntity.builder()
                .id(outboxId)
                .aggregateType("ORDER")
                .aggregateId("ord-123")
                .eventType("OrderPlacedEvent")
                .payload("invalid json")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .build();

        when(objectMapper.readValue("invalid json", OrderPlacedEvent.class))
                .thenThrow(new RuntimeException("JSON Deserialization error"));

        outboxEventRelay.processAndPublish(pendingEvent);

        assertEquals(1, pendingEvent.getRetryCount());
        verify(outboxEventRepository).save(pendingEvent);
    }

    @Test
    void relayPendingEvents_shouldNotMarkPublishedUntilKafkaConfirmsSend() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                "ORD-99881122",
                customerId,
                new BigDecimal("3500.00"),
                "PENDING",
                List.of(),
                Instant.now()
        );
        OutboxEventJpaEntity pendingEvent = OutboxEventJpaEntity.builder()
                .id(UUID.randomUUID())
                .eventType("OrderPlacedEvent")
                .payload("{}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .build();
        CountDownLatch sendWaitStarted = new CountDownLatch(1);
        CompletableFuture<SendResult<String, Object>> sendFuture = new CompletableFuture<>() {
            @Override
            public SendResult<String, Object> get(long timeout, TimeUnit unit)
                    throws InterruptedException, ExecutionException, TimeoutException {
                sendWaitStarted.countDown();
                return super.get(timeout, unit);
            }
        };
        RecordMetadata metadata = new RecordMetadata(
                new TopicPartition(KafkaConfig.ORDERS_EVENTS_TOPIC, 0), 0L, 0,
                System.currentTimeMillis(), 0, 0
        );

        when(outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .thenReturn(List.of(pendingEvent));
        when(objectMapper.readValue("{}", OrderPlacedEvent.class)).thenReturn(event);
        when(kafkaTemplate.send(eq(KafkaConfig.ORDERS_EVENTS_TOPIC), eq(customerId.toString()), eq(event)))
                .thenReturn(sendFuture);

        CompletableFuture<Void> relay = CompletableFuture.runAsync(outboxEventRelay::relayPendingEvents);
        verify(kafkaTemplate, timeout(1000))
                .send(eq(KafkaConfig.ORDERS_EVENTS_TOPIC), eq(customerId.toString()), eq(event));
        assertTrue(sendWaitStarted.await(1, TimeUnit.SECONDS));

        assertEquals(OutboxStatus.PENDING, pendingEvent.getStatus());
        assertEquals(0, pendingEvent.getRetryCount());

        sendFuture.complete(new SendResult<>(null, metadata));
        relay.get(1, TimeUnit.SECONDS);

        assertEquals(OutboxStatus.PUBLISHED, pendingEvent.getStatus());
        assertNotNull(pendingEvent.getPublishedAt());
    }

    @Test
    void relayPendingEvents_shouldRetryWhenKafkaSendFails() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                "ORD-99881122",
                customerId,
                new BigDecimal("3500.00"),
                "PENDING",
                List.of(),
                Instant.now()
        );
        OutboxEventJpaEntity pendingEvent = OutboxEventJpaEntity.builder()
                .id(UUID.randomUUID())
                .eventType("OrderPlacedEvent")
                .payload("{}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .build();
        CompletableFuture<SendResult<String, Object>> failedSend = new CompletableFuture<>();
        failedSend.completeExceptionally(new RuntimeException("broker unavailable"));

        when(objectMapper.readValue("{}", OrderPlacedEvent.class)).thenReturn(event);
        when(kafkaTemplate.send(eq(KafkaConfig.ORDERS_EVENTS_TOPIC), eq(customerId.toString()), eq(event)))
                .thenReturn(failedSend);

        outboxEventRelay.processAndPublish(pendingEvent);

        assertEquals(OutboxStatus.PENDING, pendingEvent.getStatus());
        assertEquals(1, pendingEvent.getRetryCount());
        verify(outboxEventRepository).save(pendingEvent);
    }

    @Test
    void processAndPublish_shouldRetryUnknownEventTypesInsteadOfLeavingThemPendingForever() {
        OutboxEventJpaEntity unknownEvent = OutboxEventJpaEntity.builder()
                .id(UUID.randomUUID())
                .eventType("UnknownEvent")
                .payload("{}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .build();

        outboxEventRelay.processAndPublish(unknownEvent);

        assertEquals(1, unknownEvent.getRetryCount());
        verify(outboxEventRepository).save(unknownEvent);
    }

    @Test
    void processAndPublish_shouldMarkEventFailedAfterRetryLimit() throws Exception {
        UUID customerId = UUID.randomUUID();
        OrderPlacedEvent event = new OrderPlacedEvent(
                UUID.randomUUID(),
                "ORD-99881122",
                customerId,
                new BigDecimal("3500.00"),
                "PENDING",
                List.of(),
                Instant.now()
        );
        OutboxEventJpaEntity pendingEvent = OutboxEventJpaEntity.builder()
                .id(UUID.randomUUID())
                .eventType("OrderPlacedEvent")
                .payload("{}")
                .status(OutboxStatus.PENDING)
                .retryCount(4)
                .build();
        CompletableFuture<SendResult<String, Object>> failedSend = new CompletableFuture<>();
        failedSend.completeExceptionally(new RuntimeException("broker unavailable"));

        when(objectMapper.readValue("{}", OrderPlacedEvent.class)).thenReturn(event);
        when(kafkaTemplate.send(eq(KafkaConfig.ORDERS_EVENTS_TOPIC), eq(customerId.toString()), eq(event)))
                .thenReturn(failedSend);

        outboxEventRelay.processAndPublish(pendingEvent);

        assertEquals(OutboxStatus.FAILED, pendingEvent.getStatus());
        assertEquals(5, pendingEvent.getRetryCount());
        verify(outboxEventRepository).save(pendingEvent);
    }
}
