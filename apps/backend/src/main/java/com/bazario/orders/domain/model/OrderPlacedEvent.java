package com.bazario.orders.domain.model;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The contract published on {@code orders.placed}.
 *
 * Every consumer (notifications, inventory) deserialises this same shape. Keep it
 * additive-only: add fields, never rename or remove one, because consumers read
 * it independently and at their own pace.
 */
public record OrderPlacedEvent(
        UUID orderId,
        UUID customerId,
        List<PlacedItem> items,
        BigDecimal totalAmount,
        ZonedDateTime placedAt
) {
    public static final String TYPE = "orders.placed";

    /** Only what consumers need: which product, how many, at what price. */
    public record PlacedItem(UUID productId, int quantity, BigDecimal price) {
    }
}
