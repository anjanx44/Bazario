package com.bazario.orders;

import com.bazario.BazarioApplication;
import com.bazario.orders.domain.model.OrderPlacedEvent;
import com.bazario.orders.domain.model.OutboxEvent;
import com.bazario.orders.ports.out.OutboxPort;
import com.bazario.shared.events.EventJsonCodec;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * #25 acceptance, end to end: a row in the outbox table ends up on the topic.
 *
 * Postgres is a real container, so Flyway really runs V6 on a clean schema and the
 * poll query is the real one. Kafka is an in-JVM broker; nothing from the
 * application consumes {@code orders.placed} here - the test reads it directly.
 *
 * The order-side write (exactly one row per order, rolled back with the order) is
 * covered by {@link com.bazario.orders.domain.service.OrderServiceOutboxTest}.
 */
@SpringBootTest(
        classes = BazarioApplication.class,
        properties = {
                "security.jwt.secret=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
                // fast tick so the test does not wait a full second per assertion
                "bazario.outbox.poll-interval-ms=200",
                "bazario.outbox.initial-delay-ms=200",
                "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}"
        })
@EmbeddedKafka(partitions = 1, topics = {"orders.placed"},
        brokerProperties = {"auto.create.topics.enable=true"})
class OrderOutboxIT {

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:17-alpine")
                    .withDatabaseName("bazario_outbox_test")
                    .withUsername("test")
                    .withPassword("test");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private OutboxPort outboxPort;
    @Autowired
    private EventJsonCodec eventJsonCodec;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EmbeddedKafkaBroker broker;

    @Test
    void theRelayPublishesTheOutboxRowKeyedByTheOrderId() throws Exception {
        UUID orderId = UUID.randomUUID();
        OutboxEvent event = OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateId(orderId)
                .eventType(OrderPlacedEvent.TYPE)
                .payload(eventJsonCodec.write(new OrderPlacedEvent(
                        orderId,
                        UUID.randomUUID(),
                        List.of(new OrderPlacedEvent.PlacedItem(UUID.randomUUID(), 2, new BigDecimal("6.00"))),
                        new BigDecimal("12.00"),
                        ZonedDateTime.now())))
                .build();

        outboxPort.append(event);

        // 1. the row is there, unpublished, right after the append
        assertThat(unpublished(event.getId())).isEqualTo(1);

        // 2. the relay marks it published only once the broker acknowledged
        awaitUntil(() -> unpublished(event.getId()) == 0, "the outbox row to be marked published");

        // 3. and the message is really on the topic, keyed by the order id
        ConsumerRecord<String, String> record = awaitRecord(orderId);
        assertThat(record.key()).isEqualTo(orderId.toString());

        OrderPlacedEvent published = eventJsonCodec.read(record.value(), OrderPlacedEvent.class);
        assertThat(published.orderId()).isEqualTo(orderId);
        assertThat(published.items()).hasSize(1);
        assertThat(published.totalAmount()).isEqualByComparingTo("12.00");
    }

    private int unpublished(UUID eventId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM outbox_event WHERE id = ? AND published_at IS NULL",
                Integer.class, eventId);
    }

    private ConsumerRecord<String, String> awaitRecord(UUID orderId) {
        Properties props = new Properties();
        props.put("bootstrap.servers", broker.getBrokersAsString());
        props.put("group.id", "outbox-it-" + UUID.randomUUID());
        props.put("auto.offset.reset", "earliest");
        props.put("key.deserializer", StringDeserializer.class.getName());
        props.put("value.deserializer", StringDeserializer.class.getName());

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of("orders.placed"));
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(200))) {
                    if (orderId.toString().equals(record.key())) {
                        return record;
                    }
                }
            }
        }
        throw new AssertionError("Timed out waiting for a record with key " + orderId);
    }

    private void awaitUntil(java.util.function.BooleanSupplier condition, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out waiting for " + what);
    }
}
