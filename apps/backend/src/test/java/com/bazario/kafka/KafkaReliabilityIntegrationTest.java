package com.bazario.kafka;

import com.bazario.AbstractPostgresTest;
import com.bazario.config.KafkaConfig;
import com.bazario.inventory.adapters.out.persistence.SpringDataProcessedEventRepository;
import com.bazario.orders.adapters.out.kafka.OutboxEventRelay;
import com.bazario.orders.adapters.out.persistence.OutboxOrderEventPublisher;
import com.bazario.orders.adapters.out.persistence.OutboxEventJpaEntity;
import com.bazario.orders.adapters.out.persistence.SpringDataOutboxEventRepository;
import com.bazario.orders.domain.event.OrderPlacedEvent;
import com.bazario.orders.domain.model.OutboxStatus;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.group-id=bazario-inventory-group",
        "spring.kafka.consumer.batch-group-id=bazario-batch-inventory-group",
        "bazario.outbox.poll-interval-ms=3600000"
})
@EmbeddedKafka(
        partitions = 3,
        topics = {KafkaConfig.ORDERS_EVENTS_TOPIC, KafkaConfig.ORDERS_EVENTS_DLT_TOPIC},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers"
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaReliabilityIntegrationTest extends AbstractPostgresTest {

    private static final String INVENTORY_GROUP = "bazario-inventory-group";
    private static final String BATCH_INVENTORY_GROUP = "bazario-batch-inventory-group";

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Autowired
    private SpringDataOutboxEventRepository outboxEventRepository;

    @Autowired
    private SpringDataProcessedEventRepository processedEventRepository;

    @Autowired
    private OutboxEventRelay outboxEventRelay;

    @Autowired
    private OutboxOrderEventPublisher outboxOrderEventPublisher;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void outboxRelayPublishesToKafkaAndBothConsumersPersistDeduplicationMarkers() throws Exception {
        UUID orderId = UUID.randomUUID();
        OrderPlacedEvent event = createEvent(orderId);
        OutboxEventJpaEntity outboxEvent = outboxEventRepository.saveAndFlush(OutboxEventJpaEntity.builder()
                .aggregateType("ORDER")
                .aggregateId(orderId.toString())
                .eventType("OrderPlacedEvent")
                .payload(objectMapper.writeValueAsString(event))
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .build());

        outboxEventRelay.relayPendingEvents();

        OutboxEventJpaEntity published = outboxEventRepository.findById(outboxEvent.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, published.getStatus());
        assertTrue(awaitProcessed(orderId, INVENTORY_GROUP, Duration.ofSeconds(15)));
        assertTrue(awaitProcessed(orderId, BATCH_INVENTORY_GROUP, Duration.ofSeconds(15)));

        kafkaTemplate.send(KafkaConfig.ORDERS_EVENTS_TOPIC, event.customerId().toString(), event)
                .get(10, TimeUnit.SECONDS);

        Thread.sleep(500);
        assertEquals(1, countProcessed(orderId, INVENTORY_GROUP));
        assertEquals(1, countProcessed(orderId, BATCH_INVENTORY_GROUP));
    }

    @Test
    void outboxWriteRollsBackWithItsSurroundingDatabaseTransaction() throws Exception {
        UUID orderId = UUID.randomUUID();
        OrderPlacedEvent event = createEvent(orderId);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            try {
                outboxOrderEventPublisher.publishOrderPlaced(event);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            status.setRollbackOnly();
        });

        Integer remaining = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ?", Integer.class, orderId.toString());
        assertEquals(0, remaining);
    }

    @Test
    void pessimisticOutboxLockPreventsTwoTransactionsClaimingTheSamePendingRow() throws Exception {
        UUID orderId = UUID.randomUUID();
        outboxEventRepository.saveAndFlush(OutboxEventJpaEntity.builder()
                .aggregateType("ORDER")
                .aggregateId(orderId.toString())
                .eventType("OrderPlacedEvent")
                .payload(objectMapper.writeValueAsString(createEvent(orderId)))
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .build());

        CountDownLatch firstTransactionLockedRow = new CountDownLatch(1);
        CountDownLatch allowFirstTransactionToCommit = new CountDownLatch(1);
        CountDownLatch secondTransactionStarted = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try {
            Future<List<UUID>> firstClaim = executor.submit(() -> transaction.execute(status -> {
                List<OutboxEventJpaEntity> claimed = outboxEventRepository
                        .findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
                firstTransactionLockedRow.countDown();
                try {
                    if (!allowFirstTransactionToCommit.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting to release the first outbox claim");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                claimed.forEach(event -> event.setStatus(OutboxStatus.PUBLISHED));
                outboxEventRepository.saveAll(claimed);
                return claimed.stream().map(OutboxEventJpaEntity::getId).toList();
            }));

            assertTrue(firstTransactionLockedRow.await(10, TimeUnit.SECONDS));
            Future<List<UUID>> secondClaim = executor.submit(() -> transaction.execute(status -> {
                secondTransactionStarted.countDown();
                return outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING)
                        .stream().map(OutboxEventJpaEntity::getId).toList();
            }));
            assertTrue(secondTransactionStarted.await(10, TimeUnit.SECONDS));
            Thread.sleep(100);
            allowFirstTransactionToCommit.countDown();

            assertEquals(1, firstClaim.get(10, TimeUnit.SECONDS).size());
            assertTrue(secondClaim.get(10, TimeUnit.SECONDS).isEmpty());
        } finally {
            allowFirstTransactionToCommit.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void deserializationFailurePublishesTheOriginalBytesToTheDeadLetterTopic() throws Exception {
        byte[] malformedJson = "{not-valid-json".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, Object> producerProperties = new HashMap<>(KafkaTestUtils.producerProps(embeddedKafkaBroker));
        producerProperties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerProperties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);

        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(producerProperties)) {
            producer.send(new ProducerRecord<>(KafkaConfig.ORDERS_EVENTS_TOPIC, "bad-json", malformedJson))
                    .get(10, TimeUnit.SECONDS);
        }

        assertTrue(awaitDeadLetterBytes(malformedJson, Duration.ofSeconds(30)));
    }

    private OrderPlacedEvent createEvent(UUID orderId) {
        return new OrderPlacedEvent(orderId, "ORD-" + orderId, UUID.randomUUID(),
                new BigDecimal("42.50"), "PENDING", List.of(), Instant.now());
    }

    private boolean awaitProcessed(UUID orderId, String consumerGroup, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (processedEventRepository.existsByEventIdAndConsumerGroup(orderId.toString(), consumerGroup)) {
                return true;
            }
            Thread.sleep(100);
        }
        return false;
    }

    private Integer countProcessed(UUID orderId, String consumerGroup) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM processed_events WHERE event_id = ? AND consumer_group = ?",
                Integer.class, orderId.toString(), consumerGroup);
    }

    private boolean awaitDeadLetterBytes(byte[] expected, Duration timeout) {
        Map<String, Object> consumerProperties = new HashMap<>(KafkaTestUtils.consumerProps(
                "dlt-verification-" + UUID.randomUUID(), "false", embeddedKafkaBroker));
        consumerProperties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProperties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        consumerProperties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(consumerProperties)) {
            consumer.subscribe(List.of(KafkaConfig.ORDERS_EVENTS_DLT_TOPIC));
            long deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, byte[]> record : consumer.poll(Duration.ofMillis(250))) {
                    if (java.util.Arrays.equals(expected, record.value())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}