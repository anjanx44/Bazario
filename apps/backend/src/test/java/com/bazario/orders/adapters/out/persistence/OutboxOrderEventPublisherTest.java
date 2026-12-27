package com.bazario.orders.adapters.out.persistence;

import com.bazario.orders.domain.event.OrderPlacedEvent;
import com.bazario.orders.domain.model.OutboxStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxOrderEventPublisherTest {

    @Mock
    private SpringDataOutboxEventRepository outboxEventRepository;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private OutboxOrderEventPublisher publisher;

    @Test
    void publishOrderPlaced_shouldSerializeAndSavePendingOutboxEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();

        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                "ORD-11223344",
                customerId,
                new BigDecimal("2000.00"),
                "PENDING",
                List.of(new OrderPlacedEvent.OrderItemPayload(UUID.randomUUID(), "Monitor", 1, new BigDecimal("2000.00"))),
                Instant.now()
        );

        String jsonPayload = "{\"orderId\":\"" + orderId + "\"}";
        when(objectMapper.writeValueAsString(event)).thenReturn(jsonPayload);
        when(outboxEventRepository.save(any(OutboxEventJpaEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        publisher.publishOrderPlaced(event);

        ArgumentCaptor<OutboxEventJpaEntity> captor = ArgumentCaptor.forClass(OutboxEventJpaEntity.class);
        verify(outboxEventRepository).save(captor.capture());

        OutboxEventJpaEntity savedEntity = captor.getValue();
        assertEquals("ORDER", savedEntity.getAggregateType());
        assertEquals(orderId.toString(), savedEntity.getAggregateId());
        assertEquals("OrderPlacedEvent", savedEntity.getEventType());
        assertEquals(jsonPayload, savedEntity.getPayload());
        assertEquals(OutboxStatus.PENDING, savedEntity.getStatus());
        assertEquals(0, savedEntity.getRetryCount());
    }
}
