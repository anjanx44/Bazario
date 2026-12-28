# 🚀 Bazario Kafka Learning & Implementation Roadmap

> **Current source of truth — 2026-12-28:** the full backend suite passed on Temurin JDK 21: 137 tests, 0 failures, 0 errors, 0 skipped. Passing tests do not prove production availability, zero loss, or independent microservices.
>
> Important boundaries: Bazario is currently a modular Spring Boot backend, not a set of independently deployed microservices. `OrderService` still deducts stock synchronously. Kafka consumers currently record processed-event markers but their inventory reservation methods are placeholders; do not claim that Kafka performs the stock deduction. `acks=all` with the local single-replica broker is not a zero-loss guarantee.

This document tracks Kafka learning, implementation progress, verified behavior, and remaining work in Bazario.

---

## 📌 ১. ওভারভিউ ও আর্কিটেকচারাল লক্ষ্য

* **Core goal:** Maintain a reliable event flow inside the current modular backend. Kafka does not by itself make independently deployed or fully decoupled services.
* **টুলস ও এনভায়রনমেন্ট:**
  * Apache Kafka 4.4.0 (KRaft Mode - ZooKeeper-less)
  * Spring Boot 4.0.1 + Spring Kafka
  * Hexagonal Architecture (Ports and Adapters)
  * Java 21 Record Based Immutable Events

---

## 🧩 ২. Implementation and verified behavior

```
[Phase 1: KRaft CLI Lab]  ✅ (Topic, Partitions, Key Routing, Lag)
         ↓
[Phase 2: Spring Boot Integration] ✅ (Producer, Consumer, Hexagonal Ports)
         ↓
[Phase 3: Consumer Reliability & DLT] ✅ (Manual Ack, ErrorHandler, Dead Letter Topic)
         ↓
[Phase 4: Advanced Architectural Patterns] ✅ (Transactional Outbox, Deduplication)
         ↓
[Phase 5: Consumer Rebalance Protocol] ✅ (CooperativeStickyAssignor, RebalanceListener)
         ↓
[Phase 6: Batch Consumer & High-Throughput Tuning] ✅ (Snappy, Linger, Batch Size, List<T>)
```

### 🎯 Milestone 1: CLI ও কোর মেকানিক্স যাচাইকরণ (Completed)
- [x] **KRaft Kafka ক্লাস্টার সেটআপ:** `docker-compose.yaml`-এ `apache/kafka:4.4.0` কনটেইনার চালুকরণ।
- [x] **টপিক তৈরি ও পার্টিশনিং:** ৩টি Partition সহ `orders.events` টপিক সফলভাবে তৈরি (`Replication Factor: 1`, `Partitions: 3`)।
- [x] **Key-based Partition Pinning প্রমাণ:** Console Producer দিয়ে `Key:Value` (`cust1`, `cust2`, `cust3`) পাঠিয়ে Murmur2 হ্যাশ অ্যালগরিদমের মাধ্যমে নির্দিষ্ট পার্টিশনে মেসেজ যাওয়া এবং Strict Ordering চাক্ষুষ প্রমাণ করা।
- [x] **Partition-Scoped Offsets:** প্রতিটি পার্টিশনের জন্য স্বাধীন অফসেট বৃদ্ধি (Partition 0-এ Offset 0..10, Partition 2-এ Offset 0..2) পর্যবেক্ষণ।
- [x] **Consumer Group ও Live Lag টেস্ট:** `bazario-inventory-group` কনজিউমার গ্রুপ তৈরি করে `CURRENT-OFFSET`, `LOG-END-OFFSET` এবং `LAG` বৃদ্ধি ও প্রসেসিং যাচাই।

---

### 🎯 Milestone 2: Bazario-তে Spring Boot + Kafka ইন্টিগ্রেশন (Completed)
- [x] **Dependencies:** `pom.xml`-এ `spring-kafka` এবং `spring-kafka-test` যোগ।
- [x] **Immutable Domain Event:** `OrderPlacedEvent` এবং নেস্টেড `OrderItemPayload` রেকর্ড তৈরি।
- [x] **Hexagonal Outbound Port & Adapter:**
  - `OrderEventPublisherPort` ইন্টারফেস তৈরি।
  - `KafkaOrderEventPublisher` অ্যাডাপ্টারে `KafkaTemplate<String, Object>` দিয়ে `customerId`-কে Partition Key হিসেবে ব্যবহার করে অ্যাসিনক্রোনাস পাবলিশ ও মেটাডাটা লগিং।
- [x] **Hexagonal Inbound Adapter (Consumer):**
  - `InventoryOrderConsumer`-এ `@KafkaListener` যুক্ত করে Partition, Offset, Key মেটাডাটা রিডিং কার্যকর করা।
- [x] **Kafka Configuration (`KafkaConfig.java`):**
  - `orders.events` Topic Builder Bean (Partitions: 3)।
  - Producer Factory (`acks=all`, `enable.idempotence=true`, `JsonSerializer`)।
  - Consumer Factory-তে `ErrorHandlingDeserializer` wrapper, JSON delegate ও trusted packages।
  - Listener Factory কনফিগারেশন।
- [x] **Domain Service Integration:** `OrderService` একই DB transaction-এ order ও outbox row লেখে; `@Primary` outbox adapter-ই স্বাভাবিক injected path। Direct Kafka adapter আছে, তবে সেটি normal path নয়।
- [x] **Verification:** the full backend suite passed, including outbox/consumer unit tests and embedded-Kafka/PostgreSQL integration tests.

---

### 🎯 Milestone 3: Consumer Reliability, Manual Offset Ack & Dead Letter Topic (Completed)
- [x] **Manual Offset Acknowledgment:**
  - `enable.auto.commit=false` এবং manual acknowledgment ব্যবহার করা; একে একা data-loss prevention guarantee বলা যাবে না।
  - `ConcurrentKafkaListenerContainerFactory`-তে `AckMode.MANUAL_IMMEDIATE` চালু করা।
  - Consumer DB transaction commit হওয়ার পর acknowledgment দেওয়া; commit ব্যর্থ হলে offset ack না করার জন্য deferred callback ব্যবহার করা হয়েছে।
- [x] **Retry Mechanism & Backoff:**
  - `DefaultErrorHandler` ও `FixedBackOff(1000L, 3L)` কনফিগার করে ৩ বার ১ সেকেন্ড ব্যবধানে রিট্রাই নীতি কার্যকর করা।
- [x] **Dead Letter Topic (DLT):**
  - ৩টি Partition সহ `orders.events.DLT` টপিক তৈরি (`NewTopic` Bean)।
  - `DeadLetterPublishingRecoverer` কনফিগার করে ফেইল্ড মেসেজ স্বয়ংক্রিয়ভাবে DLT-তে পাঠানো।
  - `InventoryOrderDltConsumer` অ্যাডাপ্টার তৈরি করে Poison Pill ও এরর মেটাডাটা লগিং ও একনলেজমেন্ট।
  - Malformed JSON-কে `ErrorHandlingDeserializer` দিয়ে listener error handler-এ পাঠানো হয়; recoverer DLT-তে পাঠাতে পারে। DLT listener বর্তমানে শুধু log ও acknowledge করে—automatic replay নেই।
- [x] **Verification:** embedded Kafka confirmed malformed-record delivery to `orders.events.DLT` with original bytes. Ordinary retry counts and recovery after database failure remain unverified.

---

### 🎯 Milestone 4: Transactional Outbox Pattern & Idempotent Consumer (Completed)
- [x] **Database Schema Migrations:**
  - `V6__create_outbox_events_table.sql`: `outbox_events` টেবিল ও ইনডেক্স তৈরি (`aggregate_type`, `aggregate_id`, `payload`, `status: PENDING/PUBLISHED/FAILED`, `retry_count`, `published_at`)।
  - `V7__create_processed_events_table.sql`: `processed_events` টেবিল ও কমপোজিট প্রাইমারি কি (`event_id`, `consumer_group`) তৈরি।
- [x] **Transactional Outbox Implementation:**
  - `OutboxEventJpaEntity` ও `SpringDataOutboxEventRepository` তৈরি।
  - `OutboxOrderEventPublisher` (`@Primary`) তৈরি—`OrderService.createOrder`-এর একই ACID ডাটাবেজ ট্রানজ্যাকশনে `outbox_events` টেবিলে ইভেন্ট সেভ করা নিশ্চিত করা (Dual-Write সমস্যা সমাধান)।
  - `@EnableScheduling` ও `OutboxEventRelay` pending row poll করে; row lock নিয়ে Kafka send-এর broker confirmation অপেক্ষা করে, তারপর `PUBLISHED` লেখে। Send/parse failure retry count বাড়ায়; পাঁচবারে `FAILED` হয়।
  - Broker ack-এর পর DB commit ব্যর্থ হলে পুনরায় publish হতে পারে; তাই এটি at-least-once, exactly-once নয়। Timeout-এর পর late broker success-ও duplicate তৈরি করতে পারে।
- [x] **Idempotent Consumer & Deduplication:**
  - `ProcessedEventJpaEntity` ও `SpringDataProcessedEventRepository` তৈরি।
  - Consumers configured group ID সহ `(event_id, consumer_group)` marker রাখে; batch consumer একই batch-এর repeated IDs একবারই রাখে। Reservation method এখনও placeholder, তাই এটাই inventory processing নয়।
- [x] **Verification:** PostgreSQL verified an outbox write rolls back with its surrounding transaction; embedded Kafka verified relay delivery, consumer markers, duplicate suppression, and concurrent row claims. This is not a full order-to-inventory test.

---

### 🎯 Milestone 5: Consumer Rebalance Protocol & Rebalance Listener (Completed)
- [x] **Cooperative Sticky Rebalance Strategy:**
  - `ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG` হিসেবে `org.apache.kafka.clients.consumer.CooperativeStickyAssignor` কনফিগারেশন—Eager Rebalance-এর Stop-the-World ডাউনটাইম সমস্যা সমাধান।
- [x] **Rebalance Lifecycle Listener:**
  - `InventoryConsumerRebalanceListener` তৈরি করে `ConsumerAwareRebalanceListener` ইন্টারফেস ইমপ্লিমেন্ট করা।
  - `onPartitionsRevokedBeforeCommit`, `onPartitionsRevokedAfterCommit`, `onPartitionsAssigned`, এবং `onPartitionsLost` হুকের মাধ্যমে পার্টিশন স্টেট ট্র্যাকিং ও ক্লিনিং নিশ্চিতকরণ।
- [x] **Spring Kafka Container Registration:**
  - `KafkaConfig.java`-তে `factory.getContainerProperties().setConsumerRebalanceListener(rebalanceListener)` দিয়ে স্প্রিং লিসেনারে হুক রেজিস্টার করা।
- [x] **Test code exists:** rebalance callback-এর mock-based test আছে; real broker rebalance behavior এখনও যাচাই করা হয়নি।

---

### 🎯 Milestone 6: Batch Consumer & High-Throughput Tuning (Completed)
- [x] **Producer High-Throughput Tuning:**
  - `linger.ms=20`, `batch.size=32KB`, `compression.type=snappy`, `buffer.memory=32MB` কনফিগারেশন—নেটওয়ার্ক ব্যান্ডউইথ সাশ্রয় ও মেমরি বাফারিং।
- [x] **Consumer Batch Fetching:**
  - `max.poll.records=50`, `fetch.min.bytes=1KB`, `fetch.max.wait.ms=500ms` কনফিগারেশন।
- [x] **Spring Batch Container Factory:**
  - `KafkaConfig.java`-তে `batchKafkaListenerContainerFactory` Bean তৈরি (`setBatchListener(true)` সহ)।
- [x] **Batch Inventory Consumer Adapter:**
  - `BatchInventoryOrderConsumer.java` `List<OrderPlacedEvent>` গ্রহণ করে; duplicate ID filter ও `saveAll` করে এবং DB commit-এর পরে batch acknowledgment দেয়।
- [x] **Verification:** unit and embedded-broker tests exercise the batch listener and duplicate markers. Restart and DB-failure redelivery remain unverified.

---

## 🗺️ ৩. Remaining verification and operations

### Verified in this session
- Four `KafkaReliabilityIntegrationTest` cases passed with embedded Kafka and PostgreSQL Testcontainers: outbox rollback with its surrounding transaction, broker-confirmed relay delivery, duplicate suppression for both consumer groups, concurrent pending-row claims, and original malformed bytes routed to the declared DLT.
- Full suite: 137 tests passed, with 0 failures, 0 errors, and 0 skipped. The integration test does not run the local Compose Kafka image or establish production guarantees.
- Inventory stock remains deducted synchronously by `OrderService`. Consumer reservation is still a placeholder; do not add a second deduction.

### Still not verified
- A real order request with seeded customer/product data, consumer database-failure/redelivery, process-restart recovery, ordinary listener retry counts, or broker-failure behavior.
- Consumer lag is not currently exported as a custom Micrometer metric. Use Kafka's consumer-group CLI command below; set thresholds only after establishing service objectives.
- The local Compose cluster has one broker and replication factor one; it cannot validate replication, ISR, or broker failover.

### Operational metrics
- `bazario.outbox.events{status="pending|failed"}` reports the outbox queue and exhausted rows.
- `bazario.kafka.outbox.publish{result="success|failure"}` and `bazario.kafka.outbox.publish.duration` report relay outcomes and latency.
- `bazario.kafka.dlt.received` counts records handled by the DLT monitor.
- In the `dev` profile, scrape `/actuator/prometheus`. The endpoint is not exposed in production by the current configuration.

### Safe operator recovery
1. Check Kafka and database health, then inspect failed rows:
   ```sql
   SELECT id, aggregate_id, event_type, retry_count, created_at
   FROM outbox_events
   WHERE status = 'FAILED'
   ORDER BY created_at;
   ```
2. After correcting the cause, requeue **one reviewed row at a time** in a database transaction. Commit only when the update affects exactly one row:
   ```sql
   UPDATE outbox_events
   SET status = 'PENDING', retry_count = 0, published_at = NULL
   WHERE id = '<outbox-uuid>' AND status = 'FAILED';
   ```
   There is no admin replay endpoint. Do not blindly replay a row whose event type or payload is unsupported.
3. Inspect DLT records with a separate, non-committing inspection group; the application DLT listener only logs and acknowledges, it does not repair or replay:
   ```powershell
   docker exec bazario-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic orders.events.DLT --from-beginning --group bazario-dlt-inspect --consumer-property enable.auto.commit=false --property print.key=true --property print.partition=true --property print.offset=true --property print.headers=true
   ```
   DLT replay is not automated. Correct the cause and use a controlled replay process; preserve the event ID and account for consumer deduplication before replaying.
4. Check lag for each relevant consumer group:
   ```powershell
   docker exec bazario-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group bazario-inventory-group
   docker exec bazario-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group bazario-batch-inventory-group
   docker exec bazario-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group bazario-dlt-monitoring-group
   ```

### Deferred by design
- Microservice boundaries and inventory ownership/Saga design are deferred until the separate microservice effort. Preserve the current synchronous stock deduction in the meantime.
- Kafka transactions/EOS remain an optional learning lab. Kafka transactions do not make PostgreSQL and Kafka one atomic resource.

---

## 🛠️ ৪. Quick reference

### Inspect topics and consumer lag
```powershell
docker exec bazario-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
docker exec bazario-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --describe --topic orders.events
docker exec bazario-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group bazario-inventory-group
```

### Run backend tests with project-required JDK 21
The Maven project compiles with Java release 21. This selects an installed Temurin 21 only in the current PowerShell process; it does not change Windows or system-wide `JAVA_HOME`.
```powershell
$jdk21 = Get-ChildItem "$env:USERPROFILE\.jdks" -Directory | Where-Object Name -Like 'temurin-21*' | Sort-Object Name -Descending | Select-Object -First 1
if (-not $jdk21) { throw 'Install a JDK 21 under %USERPROFILE%\.jdks or set JAVA_HOME to a JDK 21 path.' }
$env:JAVA_HOME = $jdk21.FullName
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
Push-Location 'apps\backend'
try {
    .\mvnw.cmd '-Dtest=KafkaReliabilityIntegrationTest,OutboxEventRelayTest,InventoryOrderConsumerTest,BatchInventoryOrderConsumerTest,InventoryOrderDltConsumerTest,KafkaOperationalMetricsTest' 'test'
    .\mvnw.cmd 'test'
} finally { Pop-Location }
```
