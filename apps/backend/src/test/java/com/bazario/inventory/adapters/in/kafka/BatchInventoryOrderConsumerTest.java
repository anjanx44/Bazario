package com.bazario.inventory.adapters.in.kafka;

import com.bazario.inventory.adapters.out.persistence.ProcessedEventJpaEntity;
import com.bazario.inventory.adapters.out.persistence.SpringDataProcessedEventRepository;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BatchInventoryOrderConsumerTest {

    @Mock
    private SpringDataProcessedEventRepository processedEventRepository;

    @Mock
    private Acknowledgment acknowledgment;

    @Captor
    private ArgumentCaptor<List<ProcessedEventJpaEntity>> entitiesCaptor;

    private BatchInventoryOrderConsumer batchConsumer;

    @BeforeEach
    void setUp() {
        batchConsumer = new BatchInventoryOrderConsumer(processedEventRepository);
    }

    private OrderPlacedEvent createEvent(UUID orderId, String orderNumber, UUID customerId) {
        return new OrderPlacedEvent(
                orderId,
                orderNumber,
                customerId,
                BigDecimal.valueOf(150.00),
                "PLACED",
                List.of(),
                Instant.now()
        );
    }

    @Test
    void handleOrderPlacedBatch_shouldProcessAndAcknowledgeAllEvents() {
        UUID orderId1 = UUID.randomUUID();
        UUID orderId2 = UUID.randomUUID();
        UUID customerId1 = UUID.randomUUID();
        UUID customerId2 = UUID.randomUUID();
        OrderPlacedEvent event1 = createEvent(orderId1, "ORD-1", customerId1);
        OrderPlacedEvent event2 = createEvent(orderId2, "ORD-2", customerId2);

        List<OrderPlacedEvent> events = List.of(event1, event2);
        List<String> keys = List.of(customerId1.toString(), customerId2.toString());
        List<Integer> partitions = List.of(0, 1);
        List<Long> offsets = List.of(100L, 101L);

        when(processedEventRepository.existsByEventIdAndConsumerGroup(any(), eq(BatchInventoryOrderConsumer.BATCH_INVENTORY_CONSUMER_GROUP)))
                .thenReturn(false);

        batchConsumer.handleOrderPlacedBatch(events, keys, partitions, offsets, acknowledgment);

        verify(processedEventRepository).saveAll(entitiesCaptor.capture());
        List<ProcessedEventJpaEntity> savedEntities = entitiesCaptor.getValue();
        assertEquals(2, savedEntities.size());
        assertEquals(orderId1.toString(), savedEntities.get(0).getEventId());
        assertEquals(orderId2.toString(), savedEntities.get(1).getEventId());

        verify(acknowledgment, times(1)).acknowledge();
    }

    @Test
    void handleOrderPlacedBatch_shouldSkipDuplicateEventsAndSaveOnlyNewOnes() {
        UUID orderId1 = UUID.randomUUID();
        UUID orderId2 = UUID.randomUUID();
        UUID customerId1 = UUID.randomUUID();
        UUID customerId2 = UUID.randomUUID();
        OrderPlacedEvent event1 = createEvent(orderId1, "ORD-1", customerId1);
        OrderPlacedEvent event2 = createEvent(orderId2, "ORD-2", customerId2);

        List<OrderPlacedEvent> events = List.of(event1, event2);

        // event1 is duplicate, event2 is new
        when(processedEventRepository.existsByEventIdAndConsumerGroup(orderId1.toString(), BatchInventoryOrderConsumer.BATCH_INVENTORY_CONSUMER_GROUP))
                .thenReturn(true);
        when(processedEventRepository.existsByEventIdAndConsumerGroup(orderId2.toString(), BatchInventoryOrderConsumer.BATCH_INVENTORY_CONSUMER_GROUP))
                .thenReturn(false);

        batchConsumer.handleOrderPlacedBatch(events, List.of(customerId1.toString(), customerId2.toString()), List.of(0, 0), List.of(10L, 11L), acknowledgment);

        verify(processedEventRepository).saveAll(entitiesCaptor.capture());
        List<ProcessedEventJpaEntity> savedEntities = entitiesCaptor.getValue();
        assertEquals(1, savedEntities.size());
        assertEquals(orderId2.toString(), savedEntities.get(0).getEventId());

        verify(acknowledgment, times(1)).acknowledge();
    }

    @Test
    void handleOrderPlacedBatch_shouldHandleEmptyBatchGracefully() {
        batchConsumer.handleOrderPlacedBatch(Collections.emptyList(), null, null, null, acknowledgment);

        verifyNoInteractions(processedEventRepository);
        verify(acknowledgment, times(1)).acknowledge();
    }

    @Test
    void handleOrderPlacedBatch_shouldProcessDuplicateIdsOnlyOnceWithinBatch() {
        UUID orderId = UUID.randomUUID();
        OrderPlacedEvent event = createEvent(orderId, "ORD-1", UUID.randomUUID());
        String configuredGroup = "batch-custom-group";
        ReflectionTestUtils.setField(batchConsumer, "consumerGroup", configuredGroup);
        when(processedEventRepository.existsByEventIdAndConsumerGroup(orderId.toString(), configuredGroup))
                .thenReturn(false);

        batchConsumer.handleOrderPlacedBatch(
                List.of(event, event),
                List.of("customer", "customer"),
                List.of(0, 0),
                List.of(10L, 11L),
                acknowledgment
        );

        verify(processedEventRepository, times(1))
                .existsByEventIdAndConsumerGroup(orderId.toString(), configuredGroup);
        verify(processedEventRepository).saveAll(entitiesCaptor.capture());
        assertEquals(1, entitiesCaptor.getValue().size());
        assertEquals(orderId.toString(), entitiesCaptor.getValue().get(0).getEventId());
        assertEquals(configuredGroup, entitiesCaptor.getValue().get(0).getConsumerGroup());
    }

    @Test
    void handleOrderPlacedBatch_shouldAcknowledgeOnlyAfterDatabaseTransactionCommits() {
        UUID orderId = UUID.randomUUID();
        OrderPlacedEvent event = createEvent(orderId, "ORD-1", UUID.randomUUID());
        when(processedEventRepository.existsByEventIdAndConsumerGroup(orderId.toString(), BatchInventoryOrderConsumer.BATCH_INVENTORY_CONSUMER_GROUP))
                .thenReturn(false);

        TransactionSynchronizationManager.initSynchronization();
        try {
            batchConsumer.handleOrderPlacedBatch(
                    List.of(event), List.of("customer"), List.of(0), List.of(10L), acknowledgment
            );

            verify(acknowledgment, never()).acknowledge();
            TransactionSynchronizationUtils.triggerAfterCommit();

            verify(acknowledgment).acknowledge();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
