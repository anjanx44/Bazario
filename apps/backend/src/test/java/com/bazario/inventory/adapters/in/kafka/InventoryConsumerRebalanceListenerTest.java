package com.bazario.inventory.adapters.in.kafka;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class InventoryConsumerRebalanceListenerTest {

    private InventoryConsumerRebalanceListener rebalanceListener;

    @Mock
    private Consumer<?, ?> consumer;

    @BeforeEach
    void setUp() {
        rebalanceListener = new InventoryConsumerRebalanceListener();
    }

    @Test
    void onPartitionsAssigned_shouldTrackAssignedPartitions() {
        TopicPartition tp0 = new TopicPartition("orders.events", 0);
        TopicPartition tp1 = new TopicPartition("orders.events", 1);

        rebalanceListener.onPartitionsAssigned(consumer, List.of(tp0, tp1));

        Set<TopicPartition> assigned = rebalanceListener.getCurrentAssignedPartitions();
        assertEquals(2, assigned.size());
        assertTrue(assigned.contains(tp0));
        assertTrue(assigned.contains(tp1));
    }

    @Test
    void onPartitionsRevoked_shouldRemovePartitionsAfterCommit() {
        TopicPartition tp0 = new TopicPartition("orders.events", 0);
        TopicPartition tp1 = new TopicPartition("orders.events", 1);
        TopicPartition tp2 = new TopicPartition("orders.events", 2);

        rebalanceListener.onPartitionsAssigned(consumer, List.of(tp0, tp1, tp2));
        assertEquals(3, rebalanceListener.getCurrentAssignedPartitions().size());

        assertDoesNotThrow(() ->
                rebalanceListener.onPartitionsRevokedBeforeCommit(consumer, List.of(tp1))
        );

        rebalanceListener.onPartitionsRevokedAfterCommit(consumer, List.of(tp1));

        Set<TopicPartition> assigned = rebalanceListener.getCurrentAssignedPartitions();
        assertEquals(2, assigned.size());
        assertTrue(assigned.contains(tp0));
        assertFalse(assigned.contains(tp1));
        assertTrue(assigned.contains(tp2));
    }

    @Test
    void onPartitionsLost_shouldRemoveLostPartitions() {
        TopicPartition tp0 = new TopicPartition("orders.events", 0);
        TopicPartition tp1 = new TopicPartition("orders.events", 1);

        rebalanceListener.onPartitionsAssigned(consumer, List.of(tp0, tp1));
        assertEquals(2, rebalanceListener.getCurrentAssignedPartitions().size());

        rebalanceListener.onPartitionsLost(consumer, List.of(tp0, tp1));

        assertTrue(rebalanceListener.getCurrentAssignedPartitions().isEmpty());
    }
}
