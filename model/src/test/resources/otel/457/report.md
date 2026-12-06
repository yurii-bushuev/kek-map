# Architecture change

3 nodes added; 3 edges added.

## Nodes

- added `service accountingservice as AccountingService on go`
  - `at docker-compose.yml | accountingservice:`
  - `on go at src/accountingservice/go.mod | go 1.19`
- added `service frauddetectionservice as FraudDetectionService on kotlin`
  - `at docker-compose.yml | frauddetectionservice:`
  - `on kotlin at src/frauddetectionservice/build.gradle.kts | kotlin("jvm") version "1.7.20"`
- added `channel orders on kafka`
  - `at src/checkoutservice/kafka/producer.go | Topic           = "orders"`
  - `on kafka at docker-compose.yml | image: confluentinc/cp-kafka:7.2.2-1-ubi8`

## Edges

### Added

- `accountingservice consume orders`
  - `at src/accountingservice/main.go | if err := kafka.StartConsumerGroup(ctx, brokerList, log); err != nil {`
  - `at src/accountingservice/kafka/consumer.go | Topic           = "orders"`
- `checkoutservice publish orders`
  - `at src/checkoutservice/main.go | svc.KafkaProducerClient, err = kafka.CreateKafkaProducer([]string{svc.kafkaBrokerSvcAddr}, log)`
  - `at src/checkoutservice/kafka/producer.go | Topic           = "orders"`
- `frauddetectionservice consume orders`
  - `at src/frauddetectionservice/src/main/kotlin/frauddetectionservice/main.kt | val consumer = KafkaConsumer<String, ByteArray>(props).apply {`
  - `at src/frauddetectionservice/src/main/kotlin/frauddetectionservice/main.kt | const val topic = "orders"`
