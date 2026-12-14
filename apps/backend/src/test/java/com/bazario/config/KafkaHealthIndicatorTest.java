package com.bazario.config;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.DescribeClusterOptions;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.Node;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class KafkaHealthIndicatorTest {

    @Mock
    private AdminClient adminClient;

    @Mock
    private DescribeClusterResult describeClusterResult;

    @Mock
    private KafkaFuture<Collection<Node>> kafkaFuture;

    @InjectMocks
    private KafkaHealthIndicator kafkaHealthIndicator;

    @Mock
    private LongSupplier nanoTimeSupplier;

    private final AtomicLong time = new AtomicLong(0L);

    @BeforeEach
    void setup() {
        when(adminClient.describeCluster(any(DescribeClusterOptions.class)))
                .thenReturn(describeClusterResult);

        when(describeClusterResult.nodes())
                .thenReturn(kafkaFuture);

        when(
                nanoTimeSupplier.getAsLong()
        ).thenAnswer(
                (invocation -> time.get())
        );
    }

    @Test
    void shouldReturnUpWhenKafkaIsReachable() throws ExecutionException, InterruptedException, TimeoutException {
        Collection<Node> nodes = List.of(new Node(1, "localhost", 9092));

        when(kafkaFuture.get(2000L, TimeUnit.MILLISECONDS))
                .thenReturn(nodes);

        Health health = kafkaHealthIndicator.health();


        assertEquals(Status.UP, health.getStatus());

    }

    @Test
    void shouldReturnDownWhenNoBrokersAreAvailable() throws ExecutionException, InterruptedException, TimeoutException {
        when(kafkaFuture.get(2000L, TimeUnit.MILLISECONDS))
                .thenReturn(Collections.emptyList());

        Health health = kafkaHealthIndicator.health();

        assertEquals(Status.DOWN, health.getStatus());
    }

    @Test
    void shouldReturnDownWhenKafkaCheckTimesOut() throws ExecutionException, InterruptedException, TimeoutException {
        when(kafkaFuture.get(2000L, TimeUnit.MILLISECONDS))
                .thenThrow(new TimeoutException());

        Health health = kafkaHealthIndicator.health();
        assertEquals(Status.DOWN, health.getStatus());
    }

    @Test
    void shouldReturnDownWhenKafkaCheckFails() throws ExecutionException, InterruptedException, TimeoutException {
        when(kafkaFuture.get(2000L, TimeUnit.MILLISECONDS))
                .thenThrow(new ExecutionException(
                        new RuntimeException("Kafka connection failed")
                ));

        Health health = kafkaHealthIndicator.health();
        assertEquals(Status.DOWN, health.getStatus());
    }

    @Test
    void shouldRestoreInterruptFlagWhenKafkaCheckIsInterrupted() throws ExecutionException, InterruptedException, TimeoutException {
        try {
            when(kafkaFuture.get(2000L, TimeUnit.MILLISECONDS))
                    .thenThrow(
                            new InterruptedException()
                    );

            Health health = kafkaHealthIndicator.health();
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(Status.DOWN, health.getStatus());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void shouldReturnCachedHealthWithinTtl() throws ExecutionException, InterruptedException, TimeoutException {
        Collection<Node> nodes = List.of(new Node(1, "localhost", 9092));

        when(kafkaFuture.get(2000L, TimeUnit.MILLISECONDS))
                .thenReturn(nodes);

        for (int i = 0; i < 5; i++) {
            Health health = kafkaHealthIndicator.health();
            assertEquals(Status.UP, health.getStatus());
        }
        verify(adminClient, times(1))
                .describeCluster(any(DescribeClusterOptions.class));

    }

    @Test
    void shouldCacheDownResult() throws ExecutionException, InterruptedException, TimeoutException {
        when(kafkaFuture.get(2000L, TimeUnit.MILLISECONDS))
                .thenReturn(Collections.emptyList());

        for (int i = 0; i < 5; i++) {
            Health health = kafkaHealthIndicator.health();
            assertEquals(Status.DOWN, health.getStatus());
        }
        verify(adminClient, times(1))
                .describeCluster(any(DescribeClusterOptions.class));
    }

    @Test
    void shouldRefreshCacheAfterExpiration() throws ExecutionException, InterruptedException, TimeoutException {
        Collection<Node> nodes = List.of(new Node(1, "localhost", 9092));

        when(
                kafkaFuture
                        .get(2000L, TimeUnit.MILLISECONDS)
        ).thenReturn(
                nodes,
                Collections.emptyList()
        );

        time.set(0L);
        Health health = kafkaHealthIndicator.health();
        assertEquals(Status.UP, health.getStatus());

        time.set(TimeUnit.SECONDS.toNanos(5));
        health = kafkaHealthIndicator.health();
        assertEquals(Status.UP, health.getStatus());

        time.set(TimeUnit.SECONDS.toNanos(10));
        health = kafkaHealthIndicator.health();
        assertEquals(Status.DOWN, health.getStatus());

        time.set(TimeUnit.SECONDS.toNanos(15));
        health = kafkaHealthIndicator.health();
        assertEquals(Status.DOWN, health.getStatus());

        verify(adminClient, times(2))
                .describeCluster(any(DescribeClusterOptions.class));
    }

    @Test
    void shouldPerformOnlyOneCheckForConcurrentRequests() throws ExecutionException, InterruptedException, TimeoutException {
        ExecutorService executor = Executors.newFixedThreadPool(5);
        CountDownLatch startLatch = new CountDownLatch(1);
        Collection<Node> nodes = List.of(new Node(1, "localhost", 9092));

        when(
                kafkaFuture
                        .get(2000L, TimeUnit.MILLISECONDS)
        ).thenReturn(
                nodes
        );
        try {

            Callable<Health> healthCallable = () -> {
                startLatch.await();
                return kafkaHealthIndicator.health();
            };

            List<Future<Health>> healthFutures = new ArrayList<>();

            for (int i = 0; i < 5; i++) {
                healthFutures
                        .add(
                                executor.submit(healthCallable)
                        );
            }
            startLatch.countDown();

            for (Future<Health> healthFuture : healthFutures) {
                assertEquals(Status.UP,
                        healthFuture.get(5,TimeUnit.SECONDS).getStatus());
            }
            verify(adminClient, times(1))
                    .describeCluster(any(DescribeClusterOptions.class));
        } finally {
            executor.shutdown();
        }
    }


}