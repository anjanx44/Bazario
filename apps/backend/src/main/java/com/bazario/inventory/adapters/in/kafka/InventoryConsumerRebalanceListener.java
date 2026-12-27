package com.bazario.inventory.adapters.in.kafka;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.listener.ConsumerAwareRebalanceListener;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rebalance Listener for Inventory Consumer.
 * Tracks partition assignments and lifecycle events (Assigned, Revoked, Lost)
 * during cooperative / eager consumer group rebalances.
 */
@Slf4j
@Component
public class InventoryConsumerRebalanceListener implements ConsumerAwareRebalanceListener {

    @Getter
    private final Set<TopicPartition> currentAssignedPartitions = ConcurrentHashMap.newKeySet();

    @Override
    public void onPartitionsRevokedBeforeCommit(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
        log.warn("⚠️ [Consumer Rebalance] Partitions REVOKED (Before Commit): {}", partitions);
        // Hook for partition-scoped buffer flushing or in-flight task completion before offsets are committed
    }

    @Override
    public void onPartitionsRevokedAfterCommit(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
        log.info("🔄 [Consumer Rebalance] Partitions REVOKED (After Commit): {}", partitions);
        if (partitions != null) {
            currentAssignedPartitions.removeAll(partitions);
        }
    }

    @Override
    public void onPartitionsAssigned(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
        log.info("🎯 [Consumer Rebalance] Partitions ASSIGNED to instance: {}", partitions);
        if (partitions != null) {
            currentAssignedPartitions.addAll(partitions);
        }
    }

    @Override
    public void onPartitionsLost(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
        log.error("💥 [Consumer Rebalance] Partitions LOST (Session Timeout / Abrupt Rebalance): {}", partitions);
        if (partitions != null) {
            currentAssignedPartitions.removeAll(partitions);
        }
    }
}
