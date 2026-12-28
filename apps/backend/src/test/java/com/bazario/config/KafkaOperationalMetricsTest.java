package com.bazario.config;

import com.bazario.orders.adapters.out.persistence.SpringDataOutboxEventRepository;
import com.bazario.orders.domain.model.OutboxStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KafkaOperationalMetricsTest {

    @Mock
    private SpringDataOutboxEventRepository outboxEventRepository;

    @Test
    void bindsOutboxGaugesAndRecordsPublishAndDeadLetterMetrics() {
        when(outboxEventRepository.countByStatus(OutboxStatus.PENDING)).thenReturn(2L);
        when(outboxEventRepository.countByStatus(OutboxStatus.FAILED)).thenReturn(1L);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        KafkaOperationalMetrics metrics = new KafkaOperationalMetrics(outboxEventRepository);

        metrics.bindTo(registry);

        assertEquals(2.0, registry.get("bazario.outbox.events").tag("status", "pending").gauge().value());
        assertEquals(1.0, registry.get("bazario.outbox.events").tag("status", "failed").gauge().value());

        metrics.recordOutboxPublish(true, 1_000_000L);
        metrics.recordOutboxPublish(false, 2_000_000L);
        metrics.recordDeadLetterReceived();

        assertEquals(1.0, registry.get("bazario.kafka.outbox.publish").tag("result", "success").counter().count());
        assertEquals(1.0, registry.get("bazario.kafka.outbox.publish").tag("result", "failure").counter().count());
        assertEquals(1, registry.get("bazario.kafka.outbox.publish.duration").tag("result", "success").timer().count());
        assertEquals(1, registry.get("bazario.kafka.outbox.publish.duration").tag("result", "failure").timer().count());
        assertEquals(1.0, registry.get("bazario.kafka.dlt.received").counter().count());
    }
}