package com.bazario.config;

import com.bazario.orders.adapters.out.persistence.SpringDataOutboxEventRepository;
import com.bazario.orders.domain.model.OutboxStatus;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
public class KafkaOperationalMetrics implements MeterBinder {

    private final SpringDataOutboxEventRepository outboxEventRepository;
    private volatile MeterRegistry meterRegistry;

    @Override
    public void bindTo(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        Gauge.builder("bazario.outbox.events", outboxEventRepository,
                        repository -> repository.countByStatus(OutboxStatus.PENDING))
                .description("Number of outbox events waiting to be published")
                .tag("status", "pending")
                .register(meterRegistry);
        Gauge.builder("bazario.outbox.events", outboxEventRepository,
                        repository -> repository.countByStatus(OutboxStatus.FAILED))
                .description("Number of outbox events requiring operator recovery")
                .tag("status", "failed")
                .register(meterRegistry);
    }

    public void recordOutboxPublish(boolean success, long durationNanos) {
        String result = success ? "success" : "failure";
        MeterRegistry registry = requireRegistry();
        registry.counter("bazario.kafka.outbox.publish", "result", result).increment();
        registry.timer("bazario.kafka.outbox.publish.duration", "result", result)
                .record(durationNanos, TimeUnit.NANOSECONDS);
    }

    public void recordDeadLetterReceived() {
        requireRegistry().counter("bazario.kafka.dlt.received").increment();
    }

    private MeterRegistry requireRegistry() {
        if (meterRegistry == null) {
            throw new IllegalStateException("Kafka metrics have not been bound to a MeterRegistry");
        }
        return meterRegistry;
    }
}