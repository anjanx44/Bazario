package com.bazario.inventory.adapters.in.kafka;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class InventoryOrderDltConsumerTest {

    @InjectMocks
    private InventoryOrderDltConsumer dltConsumer;

    @Mock
    private Acknowledgment acknowledgment;

    @Test
    void handleDltMessage_shouldLogAndAcknowledge() {
        String failedPayload = "{\"orderId\":\"test-order\"}";

        assertDoesNotThrow(() ->
                dltConsumer.handleDltMessage(failedPayload, "cust-1", 1, 5L, "Database timeout", acknowledgment)
        );

        verify(acknowledgment).acknowledge();
    }
}
