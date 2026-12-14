package com.bazario.config;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.DescribeClusterOptions;
import org.apache.kafka.common.Node;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;


@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "management.health.kafka.enabled",havingValue = "true",matchIfMissing = true)
public class KafkaHealthIndicator implements HealthIndicator {

    private final AdminClient adminClient;
    private static final int TIMEOUT_MS = 2000;
    private static final long CACHE_TTL_NS = TimeUnit.SECONDS.toNanos(10);

    private Health lastHealth;
    private long lastCheckedTime;


    @Override
    public synchronized Health health() {

        if(lastHealth != null && !shouldCheckHealth()) {
            return lastHealth;
        }

        lastHealth = checkKafkaHealth();
        lastCheckedTime = System.nanoTime();
        return lastHealth;
    }

    private Health checkKafkaHealth() {
        try {
            Collection<Node> kafkaResult =
                    adminClient
                            .describeCluster(
                                    new DescribeClusterOptions()
                                            .timeoutMs(TIMEOUT_MS)
                            )
                            .nodes()
                            .get(TIMEOUT_MS,TimeUnit.MILLISECONDS);

            if(kafkaResult == null || kafkaResult.isEmpty()){
                return Health.down().build();
            }
            return Health.up().build();
        } catch (ExecutionException | TimeoutException e) {
            return Health.down().build();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Health.down().build();
        }
    }

    private boolean shouldCheckHealth() {
        long now = System.nanoTime();
        return now - lastCheckedTime >= CACHE_TTL_NS;
    }

}
