package com.bazario.inventory.adapters.in.kafka;

import com.bazario.inventory.adapters.out.persistence.ProcessedEventJpaEntity;
import com.bazario.inventory.adapters.out.persistence.SpringDataProcessedEventRepository;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryOrderConsumerTest {

    @InjectMocks
    private InventoryOrderConsumer consumer;

    @Mock
    private SpringDataProcessedEventRepository processedEventRepository;

    @Mock
    private Acknowledgment acknowledgment;

    @Test
    void handleOrderPlaced_shouldProcessEventAndSaveProcessedRecordAndAcknowledgeOffset() {
        UUID orderId = UUID.randomUUID();
        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                "ORD-99887766",
                UUID.randomUUID(),
                new BigDecimal("1500.00"),
                "PENDING",
                List.of(new OrderPlacedEvent.OrderItemPayload(UUID.randomUUID(), "Mouse", 1, new BigDecimal("1500.00"))),
                Instant.now()
        );

        when(processedEventRepository.existsByEventIdAndConsumerGroup(orderId.toString(), InventoryOrderConsumer.INVENTORY_CONSUMER_GROUP))
                .thenReturn(false);

        assertDoesNotThrow(() ->
                consumer.handleOrderPlaced(event, "cust-1", 0, 10L, acknowledgment)
        );

        ArgumentCaptor<ProcessedEventJpaEntity> captor = ArgumentCaptor.forClass(ProcessedEventJpaEntity.class);
        verify(processedEventRepository).save(captor.capture());
        assertEquals(orderId.toString(), captor.getValue().getEventId());
        assertEquals(InventoryOrderConsumer.INVENTORY_CONSUMER_GROUP, captor.getValue().getConsumerGroup());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void handleOrderPlaced_shouldSkipDuplicateEventAndAcknowledgeOffset() {
        UUID orderId = UUID.randomUUID();
        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                "ORD-99887766",
                UUID.randomUUID(),
                new BigDecimal("1500.00"),
                "PENDING",
                List.of(new OrderPlacedEvent.OrderItemPayload(UUID.randomUUID(), "Mouse", 1, new BigDecimal("1500.00"))),
                Instant.now()
        );

        when(processedEventRepository.existsByEventIdAndConsumerGroup(orderId.toString(), InventoryOrderConsumer.INVENTORY_CONSUMER_GROUP))
                .thenReturn(true);

        assertDoesNotThrow(() ->
                consumer.handleOrderPlaced(event, "cust-1", 0, 10L, acknowledgment)
        );

        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void handleOrderPlaced_shouldAcknowledgeOnlyAfterDatabaseTransactionCommits() {
        UUID orderId = UUID.randomUUID();
        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                "ORD-99887766",
                UUID.randomUUID(),
                new BigDecimal("1500.00"),
                "PENDING",
                List.of(),
                Instant.now()
        );
        String configuredGroup = "inventory-custom-group";
        ReflectionTestUtils.setField(consumer, "consumerGroup", configuredGroup);
        when(processedEventRepository.existsByEventIdAndConsumerGroup(orderId.toString(), configuredGroup))
                .thenReturn(false);

        TransactionSynchronizationManager.initSynchronization();
        try {
            consumer.handleOrderPlaced(event, "cust-1", 0, 10L, acknowledgment);

            verify(acknowledgment, never()).acknowledge();
            verify(processedEventRepository).existsByEventIdAndConsumerGroup(orderId.toString(), configuredGroup);
            ArgumentCaptor<ProcessedEventJpaEntity> captor = ArgumentCaptor.forClass(ProcessedEventJpaEntity.class);
            verify(processedEventRepository).save(captor.capture());
            assertEquals(configuredGroup, captor.getValue().getConsumerGroup());
            TransactionSynchronizationUtils.triggerAfterCommit();

            verify(acknowledgment).acknowledge();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
