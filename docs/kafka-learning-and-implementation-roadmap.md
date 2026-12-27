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

## 🗺️ ৩. ভবিষ্যতে যা যা করব (Upcoming Milestones & Step-by-Step Plan)

```
[Phase 4: Advanced Architectural Patterns] ⏳ (Transactional Outbox, Deduplication)
         ↓
[Phase 5: Production Durability & EOS] ⏳ (Transactions, Idempotent Consumers, min.insync.replicas)
         ↓
[Phase 6: Monitoring, Metrics & Tuning] ⏳ (Consumer Lag, Micrometer, Backpressure)
```

---

### ⏳ Milestone 4: আর্কিটেকচারাল প্যাটার্নস (Outbox & Deduplication)
* **Gap কভারেজ:** *Senior/Lead Backend Architecture & Banking Grade Consistency*
1. **Transactional Outbox Pattern (Dual-Write সমস্যা সমাধান):**
   - সমস্যা: ডাটাবেজে অর্ডার সেভ হলো কিন্তু Kafka ডাউন থাকায় ইভেন্ট গেল না, অথবা ইভেন্ট গেল কিন্তু DB রোলব্যাক হলো।
   - সমাধান: একই DB ট্রানজ্যাকশনে `outbox_events` টেবিলে ইভেন্ট সেভ করা এবং একটি ব্যাকগ্রাউন্ড রিলে সার্ভিস / Debezium CDC দিয়ে Kafka-তে নির্ভরযোগ্যভাবে পুশ করা।
2. **Idempotent Consumer (At-Least-Once Delivery Handling):**
   - নেটওয়ার্ক রিট্রাইয়ের কারণে একই অর্ডার মেসেজ দুইবার আসলে যেন ডুপ্লিকেট স্টক ডিডাক্ট বা ডাবল চার্জ না হয়।
   - Redis বা DB-তে `processed_events(event_id, processed_at)` টেবিল দিয়ে ইভেন্ট ডিডুপ্লিকেশন কার্যকর করা।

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
