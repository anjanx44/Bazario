package com.bazario.orders.domain.service;

import com.bazario.catalog.domain.model.Product;
import com.bazario.catalog.ports.in.ProductUseCase;
import com.bazario.customers.domain.model.Customer;
import com.bazario.customers.domain.model.CustomerAddress;
import com.bazario.customers.ports.in.CustomerUseCase;
import com.bazario.inventory.ports.in.InventoryUseCase;
import com.bazario.orders.domain.model.Order;
import com.bazario.orders.domain.model.OrderItem;
import com.bazario.orders.domain.model.OutboxEvent;
import com.bazario.orders.ports.out.OrderRepositoryPort;
import com.bazario.orders.ports.out.OutboxPort;
import com.bazario.shared.metrics.OrderMetrics;
import com.bazario.shared.events.EventJsonCodec;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #25 acceptance: placing an order writes exactly one outbox row, in the order
 * transaction; a rolled-back order writes none.
 */
class OrderServiceOutboxTest {

    private final OrderRepositoryPort orderRepositoryPort = mock(OrderRepositoryPort.class);
    private final CustomerUseCase customerUseCase = mock(CustomerUseCase.class);
    private final ProductUseCase productUseCase = mock(ProductUseCase.class);
    private final InventoryUseCase inventoryUseCase = mock(InventoryUseCase.class);
    private final OutboxPort outboxPort = mock(OutboxPort.class);
    private final OrderMetrics orderMetrics = mock(OrderMetrics.class);

    private final EventJsonCodec eventJsonCodec = new EventJsonCodec();

    private OrderService orderService;
    private UUID customerId;
    private UUID productId;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(orderRepositoryPort, customerUseCase, productUseCase,
                inventoryUseCase, orderMetrics, outboxPort, eventJsonCodec);

        customerId = UUID.randomUUID();
        productId = UUID.randomUUID();

        when(customerUseCase.getCustomerById(customerId)).thenReturn(Optional.of(mock(Customer.class)));
        CustomerAddress address = CustomerAddress.builder()
                .addressLine1("1 Main St").addressLine2("").city("Nanjing")
                .postalCode("210000").country("CN").isDefault(true).build();
        when(customerUseCase.getAddressesByCustomerId(customerId)).thenReturn(List.of(address));

        Product product = Product.builder()
                .name("Cola").basePrice(new BigDecimal("3.00")).build();
        when(productUseCase.getProductById(productId)).thenReturn(Optional.of(product));
        when(orderMetrics.startCreateTimer()).thenReturn(io.micrometer.core.instrument.Timer.start());
    }

    private Order pendingOrder() {
        return Order.builder()
                .customerId(customerId)
                .items(List.of(OrderItem.builder().productId(productId).quantity(2).build()))
                .build();
    }

    @Test
    void placesOneOutboxEventForTheSavedOrder() throws Exception {
        UUID orderId = UUID.randomUUID();
        Order saved = pendingOrder();
        saved.setId(orderId);
        when(orderRepositoryPort.save(any(Order.class))).thenReturn(saved);

        UUID returned = orderService.createOrder(pendingOrder());

        assertThat(returned).isEqualTo(orderId);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxPort, times(1)).append(captor.capture());

        OutboxEvent event = captor.getValue();
        assertThat(event.getEventType()).isEqualTo("orders.placed");
        // aggregate id doubles as the Kafka key, so it must be the order id
        assertThat(event.getAggregateId()).isEqualTo(orderId);

        JsonNode payload = new com.fasterxml.jackson.databind.ObjectMapper().readTree(event.getPayload());
        assertThat(payload.get("orderId").asText()).isEqualTo(orderId.toString());
        assertThat(payload.get("customerId").asText()).isEqualTo(customerId.toString());
        assertThat(payload.get("totalAmount").decimalValue()).isEqualByComparingTo("6.00");
        assertThat(payload.get("items")).hasSize(1);
        assertThat(payload.get("items").get(0).get("productId").asText()).isEqualTo(productId.toString());
        assertThat(payload.get("items").get(0).get("quantity").asInt()).isEqualTo(2);
    }

    @Test
    void writesNoOutboxEventWhenTheOrderTransactionFails() {
        when(orderRepositoryPort.save(any(Order.class))
        ).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> orderService.createOrder(pendingOrder()))
                .isInstanceOf(IllegalStateException.class);

        verify(outboxPort, never()).append(any());
    }
}
