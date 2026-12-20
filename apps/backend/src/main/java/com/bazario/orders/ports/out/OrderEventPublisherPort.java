package com.bazario.orders.ports.out;

import com.bazario.orders.domain.event.OrderPlacedEvent;

public interface OrderEventPublisherPort {
    void publishOrderPlaced(OrderPlacedEvent event);
}
