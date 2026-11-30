package com.bazario.orders.domain.service;

import com.bazario.catalog.domain.model.Product;
import com.bazario.catalog.ports.in.ProductUseCase;
import com.bazario.customers.domain.model.CustomerAddress;
import com.bazario.customers.ports.in.CustomerUseCase;
import com.bazario.inventory.ports.in.InventoryUseCase;
import com.bazario.orders.application.model.DashboardMetrics;
import com.bazario.orders.domain.model.Order;
import com.bazario.orders.domain.model.OrderItem;
import com.bazario.orders.domain.model.OrderPlacedEvent;
import com.bazario.orders.domain.model.OrderStatus;
import com.bazario.orders.domain.model.OutboxEvent;
import com.bazario.orders.ports.in.OrderUseCase;
import com.bazario.orders.ports.out.OrderRepositoryPort;
import com.bazario.orders.ports.out.OutboxPort;
import com.bazario.shared.events.EventJsonCodec;
import com.bazario.shared.metrics.OrderMetrics;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService implements OrderUseCase {

    private final OrderRepositoryPort orderRepositoryPort;
    private final CustomerUseCase customerUseCase;
    private final ProductUseCase productUseCase;
    private final InventoryUseCase inventoryUseCase;
    private final OrderMetrics orderMetrics;
    private final OutboxPort outboxPort;
    private final EventJsonCodec eventJsonCodec;

    @Override
    @Transactional
    public UUID createOrder(Order order) {
        // Measured around the whole use case: validation, pricing, stock and persistence.
        Timer.Sample sample = orderMetrics.startCreateTimer();
        boolean success = false;
        try {
            log.info("Placing new order for customer: {}", order.getCustomerId());

            // 1. Validate Customer existence
            customerUseCase.getCustomerById(order.getCustomerId())
                    .orElseThrow(() -> new IllegalArgumentException("Customer not found: " + order.getCustomerId()));

            // 2. Fetch Product Prices and calculate total
            BigDecimal totalAmount = BigDecimal.ZERO;
            for (OrderItem item : order.getItems()) {
                Product product = productUseCase.getProductById(item.getProductId())
                        .orElseThrow(() -> new IllegalArgumentException("Product not found: " + item.getProductId()));
            
                item.setProductName(product.getName());
                item.setPrice(product.getDiscountPrice() != null ? product.getDiscountPrice() : product.getBasePrice());
                item.setCreatedAt(ZonedDateTime.now());
            
                totalAmount = totalAmount.add(item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity())));

                // 3. Deduct Stock from Inventory
                inventoryUseCase.updateStock(item.getProductId(), -item.getQuantity());
            }

            order.setTotalAmount(totalAmount);
            order.setStatus(OrderStatus.PENDING);
            order.setOrderNumber("ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        
            // 4. Snapshot the customer's default shipping address
            String addressSnapshot = customerUseCase.getAddressesByCustomerId(order.getCustomerId()).stream()
                    .filter(CustomerAddress::isDefault)
                    .findFirst()
                    .map(addr -> String.format("%s, %s, %s, %s, %s", 
                            addr.getAddressLine1(), addr.getAddressLine2(), addr.getCity(), addr.getPostalCode(), addr.getCountry()))
                    .orElseThrow(() -> new IllegalStateException("Customer has no default shipping address"));
        
            order.setShippingAddressSnapshot(addressSnapshot);
            order.setCreatedAt(ZonedDateTime.now());
            order.setUpdatedAt(ZonedDateTime.now());

            // 4. Save Order
            UUID orderId = orderRepositoryPort.save(order).getId();

            // 5. Append the outbox row IN THE SAME TRANSACTION (#25).
            // No Kafka call here: the relay publishes after commit. If anything above
            // throws, this row rolls back with the order, so there is never an event
            // for an order that does not exist.
            appendOrderPlaced(orderId, order);

            // Only counts once the transaction commits, so a commit-time rollback is not counted.
            orderMetrics.incrementPlaced();
            success = true;
            return orderId;
        } finally {
            // Failures are recorded too (with outcome=failure): a slow failure still shows up.
            orderMetrics.stopCreateTimer(sample, success);
        }
    }

    /**
     * Serialises and appends the event. Kept private: the domain service stays the
     * only writer of this aggregate, the port stays dumb.
     */
    private void appendOrderPlaced(UUID orderId, Order order) {
        OrderPlacedEvent event = new OrderPlacedEvent(
                orderId,
                order.getCustomerId(),
                order.getItems().stream()
                        .map(item -> new OrderPlacedEvent.PlacedItem(
                                item.getProductId(), item.getQuantity(), item.getPrice()))
                        .toList(),
                order.getTotalAmount(),
                order.getCreatedAt());
        outboxPort.append(OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateId(orderId)
                .eventType(OrderPlacedEvent.TYPE)
                .payload(eventJsonCodec.write(event))
                .build());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Order> getOrderById(UUID id) {
        return orderRepositoryPort.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Order> getOrdersByCustomerId(UUID customerId) {
        return orderRepositoryPort.findByCustomerId(customerId);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Order> getOrdersByCustomerId(UUID customerId, Pageable pageable) {
        return orderRepositoryPort.findByCustomerId(customerId, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Order> listOrders(
            Pageable pageable,
            OrderStatus status,
            String search,
            String fromDate,
            String toDate
    ) {
        return orderRepositoryPort.findAllOrders(pageable, status, search, fromDate, toDate);
    }

    @Override
    @Transactional
    public boolean updateOrderStatus(UUID orderId, OrderStatus newStatus) {
        return orderRepositoryPort.findById(orderId).map(order -> {
            order.setStatus(newStatus);
            order.setUpdatedAt(ZonedDateTime.now());
            orderRepositoryPort.save(order);
            return true;
        }).orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public DashboardMetrics getDashboardMetrics() {
        double totalRevenue = orderRepositoryPort.sumTotalRevenue();
        long   totalOrders  = orderRepositoryPort.countAll();

        // TODO: replace stubs with real counts once customer/product count ports are added
        long totalCustomers = 0L;
        long activeProducts = 0L;

        // TODO: compute period-over-period change percentages from historical data
        return new DashboardMetrics(
                totalRevenue,   12.5,
                totalOrders,    8.2,
                totalCustomers, 5.1,
                activeProducts, -2.3
        );
    }
}
