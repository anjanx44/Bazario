package com.bazario.inventory.adapters.in.kafka;

import com.bazario.config.KafkaConfig;
import com.bazario.config.KafkaOperationalMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryOrderDltConsumer {

    private final KafkaOperationalMetrics operationalMetrics;

    @KafkaListener(
            topics = KafkaConfig.ORDERS_EVENTS_DLT_TOPIC,
            groupId = "bazario-dlt-monitoring-group"
    )
    public void handleDltMessage(
            @Payload Object payload,
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset,
            @Header(value = KafkaHeaders.EXCEPTION_MESSAGE, required = false) String exceptionMessage,
            Acknowledgment acknowledgment
    ) {
        operationalMetrics.recordDeadLetterReceived();
        log.warn("🚨 [DLT Consumer] Received Poison Pill / Failed Event on DLT | Key: {} | Partition: {} | Offset: {} | Error: {} | Payload: {}",
                key, partition, offset, exceptionMessage, payload);

        if (acknowledgment != null) {
            acknowledgment.acknowledge();
        }
    }
}
