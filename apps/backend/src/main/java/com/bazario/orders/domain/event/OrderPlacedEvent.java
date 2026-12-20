package com.bazario.orders.domain.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderPlacedEvent(
        UUID orderId,
        String orderNumber,
        UUID customerId,
        BigDecimal totalAmount,
        String status,
        List<OrderItemPayload> items,
        Instant timestamp
) {
    public record OrderItemPayload(
            UUID productId,
            String productName,
            Integer quantity,
            BigDecimal price
    ) {}
}
