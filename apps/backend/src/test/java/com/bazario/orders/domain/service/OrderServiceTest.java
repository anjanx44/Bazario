package com.bazario.orders.domain.service;

import com.bazario.catalog.domain.model.Product;
import com.bazario.catalog.ports.in.ProductUseCase;
import com.bazario.customers.domain.model.Customer;
import com.bazario.customers.domain.model.CustomerAddress;
import com.bazario.customers.ports.in.CustomerUseCase;
import com.bazario.inventory.ports.in.InventoryUseCase;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import com.bazario.orders.domain.model.Order;
import com.bazario.orders.domain.model.OrderItem;
import com.bazario.orders.domain.model.OrderStatus;
import com.bazario.orders.ports.out.OrderEventPublisherPort;
import com.bazario.orders.ports.out.OrderRepositoryPort;
import com.bazario.shared.metrics.OrderMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepositoryPort orderRepositoryPort;
    @Mock
    private OrderEventPublisherPort orderEventPublisherPort;
    @Mock
    private CustomerUseCase customerUseCase;
    @Mock
    private ProductUseCase productUseCase;
    @Mock
    private InventoryUseCase inventoryUseCase;

    private OrderMetrics orderMetrics;
    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderMetrics = new OrderMetrics(new SimpleMeterRegistry());
        orderService = new OrderService(
                orderRepositoryPort,
                orderEventPublisherPort,
                customerUseCase,
                productUseCase,
                inventoryUseCase,
                orderMetrics
        );
    }

    @Test
    void createOrder_shouldSaveOrderAndPublishOrderPlacedEvent() {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();

        Customer customer = Customer.builder().id(customerId).email("test@example.com").build();
        CustomerAddress address = CustomerAddress.builder()
                .customerId(customerId)
                .isDefault(true)
                .addressLine1("123 Main St")
                .city("Dhaka")
                .postalCode("1200")
                .country("Bangladesh")
                .build();

        Product product = Product.builder()
                .id(productId)
                .name("Wireless Mouse")
                .basePrice(new BigDecimal("1200.00"))
                .build();

        OrderItem item = OrderItem.builder()
                .productId(productId)
                .quantity(2)
                .build();

        Order order = Order.builder()
                .customerId(customerId)
                .items(List.of(item))
                .build();

        when(customerUseCase.getCustomerById(customerId)).thenReturn(Optional.of(customer));
        when(customerUseCase.getAddressesByCustomerId(customerId)).thenReturn(List.of(address));
        when(productUseCase.getProductById(productId)).thenReturn(Optional.of(product));
        when(orderRepositoryPort.save(any(Order.class))).thenAnswer(invocation -> {
            Order saved = invocation.getArgument(0);
            saved.setId(orderId);
            return saved;
        });

        UUID createdOrderId = orderService.createOrder(order);

        assertThat(createdOrderId).isEqualTo(orderId);
        verify(inventoryUseCase).updateStock(productId, -2);
        verify(orderRepositoryPort).save(any(Order.class));

        ArgumentCaptor<OrderPlacedEvent> eventCaptor = ArgumentCaptor.forClass(OrderPlacedEvent.class);
        verify(orderEventPublisherPort).publishOrderPlaced(eventCaptor.capture());

        OrderPlacedEvent publishedEvent = eventCaptor.getValue();
        assertThat(publishedEvent.orderId()).isEqualTo(orderId);
        assertThat(publishedEvent.customerId()).isEqualTo(customerId);
        assertThat(publishedEvent.totalAmount()).isEqualByComparingTo("2400.00");
        assertThat(publishedEvent.items()).hasSize(1);
        assertThat(publishedEvent.items().getFirst().productName()).isEqualTo("Wireless Mouse");
        assertThat(publishedEvent.items().getFirst().quantity()).isEqualTo(2);
    }
}
