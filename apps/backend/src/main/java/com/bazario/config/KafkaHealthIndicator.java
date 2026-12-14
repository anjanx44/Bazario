package com.bazario.config;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.DescribeClusterOptions;
import org.apache.kafka.common.Node;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;


@Component
@RequiredArgsConstructor
public class KafkaHealthIndicator implements HealthIndicator {

    private final AdminClient adminClient;
    private static final int TIMEOUT_MS = 2000;

    @Override
    public Health health() {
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
                return  Health.up().build();
        } catch (ExecutionException | TimeoutException e) {
            return  Health.down().build();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Health.down().build();
        }
    }

}
