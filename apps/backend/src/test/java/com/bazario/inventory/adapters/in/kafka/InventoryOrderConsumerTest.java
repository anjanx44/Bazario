package com.bazario.inventory.adapters.in.kafka;

import com.bazario.orders.domain.event.OrderPlacedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class InventoryOrderConsumerTest {

    @InjectMocks
    private InventoryOrderConsumer consumer;

    @Mock
    private Acknowledgment acknowledgment;

    @Test
    void handleOrderPlaced_shouldProcessEventAndAcknowledgeOffset() {
        OrderPlacedEvent event = new OrderPlacedEvent(
                UUID.randomUUID(),
                "ORD-99887766",
                UUID.randomUUID(),
                new BigDecimal("1500.00"),
                "PENDING",
                List.of(new OrderPlacedEvent.OrderItemPayload(UUID.randomUUID(), "Mouse", 1, new BigDecimal("1500.00"))),
                Instant.now()
        );

        assertDoesNotThrow(() ->
                consumer.handleOrderPlaced(event, "cust-1", 0, 10L, acknowledgment)
        );

        verify(acknowledgment).acknowledge();
    }
}
