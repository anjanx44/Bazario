# 🚀 Bazario Kafka Learning & Implementation Roadmap

> এই ডকুমেন্টটি Bazario ই-কমার্স প্রজেক্টে Apache Kafka শেখা এবং প্রোডাকশন-গ্রেড আর্কিটেকচার বাস্তবায়নের সামগ্রিক অগ্রগতি (Completed Milestones) এবং ভবিষ্যতের সুনির্দিষ্ট কর্মপরিকল্পনা (Upcoming Milestones) ট্র্যাক রাখার জন্য তৈরি করা হয়েছে।

---

## 📌 ১. ওভারভিউ ও আর্কিটেকচারাল লক্ষ্য

* **কোর গোল:** সিনক্রোনাস ও টাইটলি কাপল্ড মাইক্রোসার্ভিস আর্কিটেকচার থেকে সম্পূর্ণ ডিকাপল্ড, হাই-থ্রুপুট এবং ফল্ট-টলারেন্ট **Event-Driven Architecture (EDA)**-তে রূপান্তর।
* **টুলস ও এনভায়রনমেন্ট:**
  * Apache Kafka 4.4.0 (KRaft Mode - ZooKeeper-less)
  * Spring Boot 3.4.x + Spring Kafka
  * Hexagonal Architecture (Ports and Adapters)
  * Java 21 Record Based Immutable Events

---

## ✅ ২. যা যা সম্পন্ন করা হয়েছে (Completed Milestones)

```
[Phase 1: KRaft CLI Lab]  ✅ (Topic, Partitions, Key Routing, Lag)
         ↓
[Phase 2: Spring Boot Integration] ✅ (Producer, Consumer, Hexagonal Ports, Tests)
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
  - Consumer Factory (`JsonDeserializer`, `trusted.packages: "com.bazario.*"`).
  - Listener Factory কনফিগারেশন।
- [x] **Domain Service Integration:** `OrderService`-এ অর্ডার সেভ হওয়ার পর স্বয়ংক্রিয়ভাবে ইভেন্ট পাবলিশ।
- [x] **Automated Tests:** `OrderServiceTest` এবং `KafkaOrderEventPublisherTest` সহ প্রজেক্টের টেস্ট সফলভাবে পাস।

---

### 🎯 Milestone 3: Consumer Reliability, Manual Offset Ack & Dead Letter Topic (Completed)
- [x] **Manual Offset Acknowledgment:**
  - `enable.auto.commit=false` কনফিগার করে ডাটা লস প্রতিরোধ করা।
  - `ConcurrentKafkaListenerContainerFactory`-তে `AckMode.MANUAL_IMMEDIATE` চালু করা।
  - `InventoryOrderConsumer`-এ শুধুমাত্র বিজনেস প্রসেসিং সফল হলে `acknowledgment.acknowledge()` কল করা।
- [x] **Retry Mechanism & Backoff:**
  - `DefaultErrorHandler` ও `FixedBackOff(1000L, 3L)` কনফিগার করে ৩ বার ১ সেকেন্ড ব্যবধানে রিট্রাই নীতি কার্যকর করা।
- [x] **Dead Letter Topic (DLT):**
  - ৩টি Partition সহ `orders.events.DLT` টপিক তৈরি (`NewTopic` Bean)।
  - `DeadLetterPublishingRecoverer` কনফিগার করে ফেইল্ড মেসেজ স্বয়ংক্রিয়ভাবে DLT-তে পাঠানো।
  - `InventoryOrderDltConsumer` অ্যাডাপ্টার তৈরি করে Poison Pill ও এরর মেটাডাটা লগিং ও একনলেজমেন্ট।
- [x] **Automated Tests:** `InventoryOrderConsumerTest` এবং `InventoryOrderDltConsumerTest` সহ মোট **১১৫টি টেস্ট** সফলভাবে পাস।

---

### 🎯 Milestone 4: Transactional Outbox Pattern & Idempotent Consumer (Completed)
- [x] **Database Schema Migrations:**
  - `V6__create_outbox_events_table.sql`: `outbox_events` টেবিল ও ইনডেক্স তৈরি (`aggregate_type`, `aggregate_id`, `payload`, `status: PENDING/PUBLISHED/FAILED`, `retry_count`, `published_at`)।
  - `V7__create_processed_events_table.sql`: `processed_events` টেবিল ও কমপোজিট প্রাইমারি কি (`event_id`, `consumer_group`) তৈরি।
- [x] **Transactional Outbox Implementation:**
  - `OutboxEventJpaEntity` ও `SpringDataOutboxEventRepository` তৈরি।
  - `OutboxOrderEventPublisher` (`@Primary`) তৈরি—`OrderService.createOrder`-এর একই ACID ডাটাবেজ ট্রানজ্যাকশনে `outbox_events` টেবিলে ইভেন্ট সেভ করা নিশ্চিত করা (Dual-Write সমস্যা সমাধান)।
  - `@EnableScheduling` ও `OutboxEventRelay` ব্যাকগ্রাউন্ড ওয়ার্কার সার্ভিস তৈরি—পিরিওডিক্যালি পেন্ডিং ইভেন্ট কুয়েরি করে Kafka-তে পাবলিশ ও `PUBLISHED` স্ট্যাটাস আপডেট।
- [x] **Idempotent Consumer & Deduplication:**
  - `ProcessedEventJpaEntity` ও `SpringDataProcessedEventRepository` তৈরি।
  - `InventoryOrderConsumer`-এ `existsByEventIdAndConsumerGroup` চেক করে ডুপ্লিকেট মেসেজ এলে বিজনেস লজিক স্কিপ করা এবং সফল হলে প্রসেসড রেকর্ড সেভ করা।
- [x] **Automated Tests:** `OutboxOrderEventPublisherTest`, `OutboxEventRelayTest`, এবং `InventoryOrderConsumerTest` (Deduplication Scenario) সহ মোট **১১৯টি টেস্ট** সফলভাবে পাস।

---

### 🎯 Milestone 5: Consumer Rebalance Protocol & Rebalance Listener (Completed)
- [x] **Cooperative Sticky Rebalance Strategy:**
  - `ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG` হিসেবে `org.apache.kafka.clients.consumer.CooperativeStickyAssignor` কনফিগারেশন—Eager Rebalance-এর Stop-the-World ডাউনটাইম সমস্যা সমাধান।
- [x] **Rebalance Lifecycle Listener:**
  - `InventoryConsumerRebalanceListener` তৈরি করে `ConsumerAwareRebalanceListener` ইন্টারফেস ইমপ্লিমেন্ট করা।
  - `onPartitionsRevokedBeforeCommit`, `onPartitionsRevokedAfterCommit`, `onPartitionsAssigned`, এবং `onPartitionsLost` হুকের মাধ্যমে পার্টিশন স্টেট ট্র্যাকিং ও ক্লিনিং নিশ্চিতকরণ।
- [x] **Spring Kafka Container Registration:**
  - `KafkaConfig.java`-তে `factory.getContainerProperties().setConsumerRebalanceListener(rebalanceListener)` দিয়ে স্প্রিং লিসেনারে হুক রেজিস্টার করা।
- [x] **Automated Tests:** `InventoryConsumerRebalanceListenerTest` সহ মোট **১২২টি টেস্ট** সফলভাবে পাস।

---

### 🎯 Milestone 6: Batch Consumer & High-Throughput Tuning (Completed)
- [x] **Producer High-Throughput Tuning:**
  - `linger.ms=20`, `batch.size=32KB`, `compression.type=snappy`, `buffer.memory=32MB` কনফিগারেশন—নেটওয়ার্ক ব্যান্ডউইথ সাশ্রয় ও মেমরি বাফারিং।
- [x] **Consumer Batch Fetching:**
  - `max.poll.records=50`, `fetch.min.bytes=1KB`, `fetch.max.wait.ms=500ms` কনফিগারেশন।
- [x] **Spring Batch Container Factory:**
  - `KafkaConfig.java`-তে `batchKafkaListenerContainerFactory` Bean তৈরি (`setBatchListener(true)` সহ)।
- [x] **Batch Inventory Consumer Adapter:**
  - `BatchInventoryOrderConsumer.java` তৈরি করে `List<OrderPlacedEvent>` গ্রহণ, বাল্ক ডিডুপ্লিকেশন (`saveAll`) এবং পুরো ব্যাচের জন্য সিঙ্গেল অফসেট কমিট (`acknowledgment.acknowledge()`) নিশ্চিতকরণ।
- [x] **Automated Tests:** `BatchInventoryOrderConsumerTest` সহ মোট **১২৫টি টেস্ট** সফলভাবে পাস।

---

## 🗺️ ৩. ভবিষ্যতে যা যা করব (Upcoming Milestones & Step-by-Step Plan)

```
[Phase 5: Production Durability & EOS] ⏳ (Transactions, Idempotent Consumers, min.insync.replicas)
         ↓
[Phase 6: Monitoring, Metrics & Tuning] ⏳ (Consumer Lag, Micrometer, Backpressure)
```

---

### ⏳ Milestone 5: Producer Durability & Exactly-Once Semantics (EOS)
* **Gap কভারেজ:** *Gap 03 (Producer Mechanics), Gap 06 (Replication/ISR), Gap 07 (EOS)*
1. **Kafka Transactions (`@Transactional` / Transactional Producer):**
   - "Read-Process-Write" লুপে Consumer Offset Commit এবং নতুন Topic-এ Produce একই অ্যাটমিক ট্রানজ্যাকশনে রাখা।
2. **Cluster Failure Simulation:**
   - ব্রোকার ডাউন হলে `min.insync.replicas=2` এবং `acks=all` কীভাবে ডাটা লস প্রতিরোধ করে তা পরীক্ষা করা।

---

### ⏳ Milestone 6: প্রোডাকশন মনিটরিং, Lag অ্যালার্ট ও টিউনিং
* **Gap কভারেজ:** *Gap 08 (Monitoring, Consumer Lag & Troubleshooting)*
1. **Micrometer & Prometheus Metrics:**
   - Spring Boot Actuator-এর মাধ্যমে `kafka.consumer.fetch.manager.records.lag` মেট্রিক এক্সপোজ করা।
2. **Consumer Rebalance Listeners:**
   - `ConsumerRebalanceListener` ইমপ্লিমেন্ট করে পারটিশন রিঅ্যাসাইনমেন্ট ও রিভোক হওয়া ট্র্যাক করা।
3. **Batch Consumer Optimization:**
   - উচ্চ থ্রুপুটের জন্য `List<OrderPlacedEvent>` ব্যাচ কনজিউমিং এবং `linger.ms` / `batch.size` টিউনিং।

---

## 🛠️ ৪. কুইক রেফারেন্স ও কমান্ডবুক

### CLI কমান্ডস (KRaft Docker):
```bash
# ১. টপিক লিস্ট দেখা
docker exec -it bazario-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list

# ২. টপিক ডেসক্রাইব করা
docker exec -it bazario-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --describe --topic orders.events

# ৩. কনজিউমার ল্যাগ চেক করা
docker exec -it bazario-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group bazario-inventory-group

# ৪. টপিকের সব মেসেজ প্রথম থেকে পড়া
docker exec -it bazario-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic orders.events --from-beginning --property print.key=true --property print.partition=true --property print.offset=true
```

### প্রজেক্ট টেস্ট রান কমান্ড:
```bash
./mvnw test -Dtest=OrderServiceTest,KafkaOrderEventPublisherTest
./mvnw test
```
