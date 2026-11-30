package com.bazario.orders.adapters.out.relay;

import com.bazario.orders.domain.model.OutboxEvent;
import com.bazario.orders.ports.out.OutboxPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #25 acceptance: relay publishes with the order id as key, marks only what was
 * acknowledged, and leaves the rest untouched when the broker is down.
 */
class OutboxRelayTest {

    private final OutboxPort outboxPort = mock(OutboxPort.class);
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);

    private OutboxRelay relay;

    @BeforeEach
    void setUp() {
        relay = new OutboxRelay(outboxPort, kafkaTemplate);
        ReflectionTestUtils.setField(relay, "topic", "orders.placed");
        ReflectionTestUtils.setField(relay, "batchSize", 50);
        ReflectionTestUtils.setField(relay, "sendTimeoutSeconds", 5L);
    }

    private OutboxEvent event(UUID aggregateId, String payload) {
        return OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateId(aggregateId)
                .eventType("orders.placed")
                .payload(payload)
                .createdAt(ZonedDateTime.now())
                .build();
    }

    @Test
    void publishesWithOrderIdKeyAndMarksPublished() {
        OutboxEvent first = event(UUID.randomUUID(), "{\"orderId\":\"a\"}");
        when(outboxPort.findUnpublished(50)).thenReturn(List.of(first));
        when(kafkaTemplate.send(eq("orders.placed"), eq(first.getAggregateId().toString()), eq(first.getPayload())))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        relay.publishPending();

        verify(kafkaTemplate).send("orders.placed", first.getAggregateId().toString(), first.getPayload());
        ArgumentCaptor<ZonedDateTime> publishedAt = ArgumentCaptor.forClass(ZonedDateTime.class);
        verify(outboxPort).markPublished(eq(first.getId()), publishedAt.capture());
        assertThat(publishedAt.getValue()).isNotNull();
    }

    @Test
    void leavesTheRowUnpublishedWhenTheSendFails() {
        OutboxEvent first = event(UUID.randomUUID(), "{}");
        when(outboxPort.findUnpublished(50)).thenReturn(List.of(first));
        CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new CompletionException(new RuntimeException("broker down")));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(failed);

        relay.publishPending();

        verify(outboxPort, never()).markPublished(any(), any());
    }

    @Test
    void stopsTheTickAtTheFirstFailureSoOrderingIsKept() {
        OutboxEvent first = event(UUID.randomUUID(), "{}");
        OutboxEvent second = event(UUID.randomUUID(), "{}");
        when(outboxPort.findUnpublished(50)).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(
                CompletableFuture.failedFuture(new RuntimeException("broker down")));

        relay.publishPending();

        // the second event is never attempted: no skipping ahead
        verify(kafkaTemplate).send(eq("orders.placed"), eq(first.getAggregateId().toString()), anyString());
        verify(kafkaTemplate, never()).send(eq("orders.placed"), eq(second.getAggregateId().toString()), anyString());
    }
}
