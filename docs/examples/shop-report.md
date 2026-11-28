# Architecture of acme/shop

Commit [`0123456789ab`](https://github.com/acme/shop/tree/0123456789abcdef0123456789abcdef01234567) · generated 2026-11-28T12:00:00Z by ArchLens

| Level | Elements |
|---|---|
| L1 | 4 |
| L2 | 6 |
| L3 | 9 |
| Relationships | 20 |
| Drift violations | 0 |

## System Context: acme/shop

```mermaid
C4Context
  title System Context: acme/shop
  Person(customer, "Customer", "Shop user who browses and places orders via the web frontend.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/frontend/package.json")
  System(acme_shop, "Acme Shop", "Sample microservices shop handling orders and inventory.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/README.md")
  System_Ext(shipping_api, "Shipping API", "External shipping provider at api.shipping.example.com/v2 used to create shipments.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/ShippingGateway.java")
  System_Ext(payments_api, "Payments API", "External payments provider configured via payments.base-url, no calling code found.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/resources/application.yml")
  Rel(customer, acme_shop, "Uses the shop web UI", "rest")
  Rel(acme_shop, shipping_api, "Creates shipment (POST /shipments/{id})", "rest")
  Rel(acme_shop, payments_api, "Configured payments base URL", "rest")
  UpdateLayoutConfig($c4ShapeInRow="4", $c4BoundaryInRow="1")
```

| Element | Type | Technology | Description | Evidence |
|---|---|---|---|---|
| **Customer** | person |  | Shop user who browses and places orders via the web frontend. | […/package.json](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/frontend/package.json) |
| **Acme Shop** | system | Spring Boot 3.3.4, React 18 | Sample microservices shop handling orders and inventory. | [README.md](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/README.md)<br>[pom.xml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/pom.xml)<br>[docker-compose.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml) |
| **Shipping API** | external-system | HTTPS REST | External shipping provider at api.shipping.example.com/v2 used to create shipments. | […/ShippingGateway.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/ShippingGateway.java) |
| **Payments API** | external-system | HTTPS REST | External payments provider configured via payments.base-url; no calling code found. | […/application.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/resources/application.yml) |

## Containers: Acme Shop

```mermaid
C4Container
  title Containers: Acme Shop
  Person(customer, "Customer", "Shop user who browses and places orders via the web frontend.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/frontend/package.json")
  System_Ext(shipping_api, "Shipping API", "External shipping provider at api.shipping.example.com/v2 used to create shipments.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/ShippingGateway.java")
  System_Ext(payments_api, "Payments API", "External payments provider configured via payments.base-url, no calling code found.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/resources/application.yml")
  System_Boundary(acme_shop, "Acme Shop") {
    Container(web, "Web Frontend", "React 18, Vite, TypeScript", "Single-page web app served on port 3000.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/frontend/package.json")
    Container(order_service, "Order Service", "Spring Boot 3.3.4, Spring MVC, JPA, OpenFeign, Kafka", "Manages orders via REST API (/api/orders), reserves stock and publishes order events.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/pom.xml")
    Container(inventory_service, "Inventory Service", "Spring Boot 3.3.4, Spring MVC, JDBC, Kafka, Redis", "Manages stock reservations (/api/stock/reserve) and consumes order events.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/pom.xml")
    ContainerDb(orders_db, "Orders Database", "PostgreSQL 16", "Database 'orders', shared by order-service and inventory-service.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml")
    ContainerDb(cache, "Cache", "Redis 7", "Redis cache configured for inventory-service.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml")
    ContainerQueue(kafka, "Kafka Broker", "Apache Kafka 3.7", "Message broker carrying topics order-events and order-cancellations.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml")
  }
  Rel(customer, web, "Uses the shop web UI", "rest")
  Rel(order_service, shipping_api, "Creates shipment (POST /shipments/{id})", "rest")
  Rel(order_service, payments_api, "Configured payments base URL", "rest")
  Rel(order_service, inventory_service, "Reserves stock (POST /api/stock/reserve)", "rest")
  Rel(order_service, orders_db, "Reads/writes orders (JPA)", "db")
  Rel(order_service, kafka, "Publishes order placed (order-events)", "event")
  Rel(inventory_service, orders_db, "Updates stock table (JDBC, shared DB)", "db")
  Rel(inventory_service, cache, "Uses Redis cache", "db")
  Rel(kafka, inventory_service, "Delivers order-events and order-cancellations", "event")
  UpdateLayoutConfig($c4ShapeInRow="4", $c4BoundaryInRow="1")
```

| Element | Type | Technology | Description | Evidence |
|---|---|---|---|---|
| **Web Frontend** | container | React 18, Vite, TypeScript | Single-page web app served on port 3000. | […/package.json](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/frontend/package.json)<br>[docker-compose.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml) |
| **Order Service** | container | Spring Boot 3.3.4, Spring MVC, JPA, OpenFeign, Kafka | Manages orders via REST API (/api/orders), reserves stock and publishes order events. | […/pom.xml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/pom.xml)<br>[…/Dockerfile](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/Dockerfile)<br>[…/order-service.yaml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/k8s/order-service.yaml) +1 |
| **Inventory Service** | container | Spring Boot 3.3.4, Spring MVC, JDBC, Kafka, Redis | Manages stock reservations (/api/stock/reserve) and consumes order events. | […/pom.xml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/pom.xml)<br>[…/Dockerfile](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/Dockerfile) |
| **Orders Database** | database | PostgreSQL 16 | Database 'orders'; shared by order-service and inventory-service. | [docker-compose.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml)<br>[…/main.tf](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/infra/main.tf)<br>[…/application.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/resources/application.yml) +1 |
| **Cache** | database | Redis 7 | Redis cache configured for inventory-service. | [docker-compose.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml)<br>[…/application.properties](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/resources/application.properties) |
| **Kafka Broker** | queue | Apache Kafka 3.7 | Message broker carrying topics order-events and order-cancellations. | [docker-compose.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml)<br>[…/main.tf](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/infra/main.tf) |

## Components: Order Service

```mermaid
C4Component
  title Components: Order Service
  System_Ext(shipping_api, "Shipping API", "External shipping provider at api.shipping.example.com/v2 used to create shipments.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/ShippingGateway.java")
  Container(inventory_service, "Inventory Service", "Spring Boot 3.3.4, Spring MVC, JDBC, Kafka, Redis", "Manages stock reservations (/api/stock/reserve) and consumes order events.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/pom.xml")
  ContainerDb(orders_db, "Orders Database", "PostgreSQL 16", "Database 'orders', shared by order-service and inventory-service.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml")
  ContainerQueue(kafka, "Kafka Broker", "Apache Kafka 3.7", "Message broker carrying topics order-events and order-cancellations.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml")
  Container_Boundary(order_service, "Order Service") {
    Component(order_controller, "OrderController", "Spring MVC", "REST endpoints to list, get, place and cancel orders.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/api/OrderController.java")
    Component(order_service_domain, "OrderService", "Spring", "Order business logic: reserves stock, persists orders, publishes events.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/domain/OrderService.java")
    Component(order_jpa_repository, "OrderJpaRepository", "Spring Data JPA", "JPA repository for Order entities.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/OrderJpaRepository.java")
    Component(inventory_client, "InventoryClient", "Spring Cloud OpenFeign", "Feign client calling inventory-service stock reservation.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/InventoryClient.java")
    Component(order_events_publisher, "OrderEventsPublisher", "Spring Kafka", "Publishes placed orders to Kafka topic order-events.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/OrderEventsPublisher.java")
    Component(shipping_gateway, "ShippingGateway", "Spring RestClient", "Creates shipments via external shipping API.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/ShippingGateway.java")
  }
  Rel(order_controller, order_service_domain, "Delegates order operations", "depends-on")
  Rel(order_service_domain, order_jpa_repository, "Persists and loads orders", "depends-on")
  Rel(order_service_domain, inventory_client, "Reserves stock before saving order", "depends-on")
  Rel(order_service_domain, order_events_publisher, "Publishes order placed event", "depends-on")
  Rel(order_jpa_repository, orders_db, "Order CRUD (JPA)", "db")
  Rel(inventory_client, inventory_service, "Reserves stock (POST /api/stock/reserve)", "rest")
  Rel(order_events_publisher, kafka, "Order placed (topic order-events)", "event")
  Rel(shipping_gateway, shipping_api, "Creates shipment (POST /shipments/{id})", "rest")
  UpdateLayoutConfig($c4ShapeInRow="4", $c4BoundaryInRow="1")
```

| Element | Type | Technology | Description | Evidence |
|---|---|---|---|---|
| **OrderController** | component | Spring MVC | REST endpoints to list, get, place and cancel orders. | […/OrderController.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/api/OrderController.java) |
| **OrderService** | component | Spring | Order business logic: reserves stock, persists orders, publishes events. | […/OrderService.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/domain/OrderService.java)<br>[…/Order.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/domain/Order.java) |
| **OrderJpaRepository** | component | Spring Data JPA | JPA repository for Order entities. | […/OrderJpaRepository.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/OrderJpaRepository.java) |
| **InventoryClient** | component | Spring Cloud OpenFeign | Feign client calling inventory-service stock reservation. | […/InventoryClient.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/InventoryClient.java) |
| **OrderEventsPublisher** | component | Spring Kafka | Publishes placed orders to Kafka topic order-events. | […/OrderEventsPublisher.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/OrderEventsPublisher.java) |
| **ShippingGateway** | component | Spring RestClient | Creates shipments via external shipping API. | […/ShippingGateway.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/ShippingGateway.java) |

## Components: Inventory Service

```mermaid
C4Component
  title Components: Inventory Service
  Container(order_service, "Order Service", "Spring Boot 3.3.4, Spring MVC, JPA, OpenFeign, Kafka", "Manages orders via REST API (/api/orders), reserves stock and publishes order events.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/pom.xml")
  ContainerDb(orders_db, "Orders Database", "PostgreSQL 16", "Database 'orders', shared by order-service and inventory-service.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml")
  ContainerQueue(kafka, "Kafka Broker", "Apache Kafka 3.7", "Message broker carrying topics order-events and order-cancellations.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/docker-compose.yml")
  Container_Boundary(inventory_service, "Inventory Service") {
    Component(stock_controller, "StockController", "Spring MVC", "REST endpoint to reserve stock.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/StockController.java")
    Component(stock_repository, "StockRepository", "Spring JDBC", "Decrements stock quantities via JdbcTemplate.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/StockRepository.java")
    Component(order_events_listener, "OrderEventsListener", "Spring Kafka", "Consumes order-events and order-cancellations to update projections.", $link="https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/OrderEventsListener.java")
  }
  Rel(order_service, stock_controller, "Reserves stock (POST /api/stock/reserve)", "rest")
  Rel(kafka, order_events_listener, "order-events, order-cancellations (group inventory)", "event")
  Rel(stock_controller, stock_repository, "Reserves stock quantity", "depends-on")
  Rel(stock_repository, orders_db, "Updates stock table (SQL)", "db")
  UpdateLayoutConfig($c4ShapeInRow="4", $c4BoundaryInRow="1")
```

| Element | Type | Technology | Description | Evidence |
|---|---|---|---|---|
| **StockController** | component | Spring MVC | REST endpoint to reserve stock. | […/StockController.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/StockController.java) |
| **StockRepository** | component | Spring JDBC | Decrements stock quantities via JdbcTemplate. | […/StockRepository.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/StockRepository.java) |
| **OrderEventsListener** | component | Spring Kafka | Consumes order-events and order-cancellations to update projections. | […/OrderEventsListener.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/OrderEventsListener.java) |

## Relationships

| From | To | Kind | Label | Evidence |
|---|---|---|---|---|
| Customer | Web Frontend | rest | Uses the shop web UI | […/package.json](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/frontend/package.json) |
| Order Service | Inventory Service | rest | Reserves stock (POST /api/stock/reserve) | […/InventoryClient.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/InventoryClient.java)<br>[…/application.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/resources/application.yml) |
| Order Service | Orders Database | db | Reads/writes orders (JPA) | […/application.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/resources/application.yml) |
| Inventory Service | Orders Database | db | Updates stock table (JDBC, shared DB) | […/application.properties](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/resources/application.properties) |
| Inventory Service | Cache | db | Uses Redis cache | […/application.properties](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/resources/application.properties) |
| Order Service | Kafka Broker | event | Publishes order placed (order-events) | […/OrderEventsPublisher.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/OrderEventsPublisher.java) |
| Kafka Broker | Inventory Service | event | Delivers order-events and order-cancellations | […/OrderEventsListener.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/OrderEventsListener.java) |
| Order Service | Shipping API | rest | Creates shipment (POST /shipments/{id}) | […/ShippingGateway.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/ShippingGateway.java) |
| Order Service | Payments API | rest | Configured payments base URL | […/application.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/resources/application.yml) |
| OrderController | OrderService | depends-on | Delegates order operations | […/OrderController.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/api/OrderController.java) |
| OrderService | OrderJpaRepository | depends-on | Persists and loads orders | […/OrderService.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/domain/OrderService.java) |
| OrderService | InventoryClient | depends-on | Reserves stock before saving order | […/OrderService.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/domain/OrderService.java) |
| OrderService | OrderEventsPublisher | depends-on | Publishes order placed event | […/OrderService.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/domain/OrderService.java) |
| OrderJpaRepository | Orders Database | db | Order CRUD (JPA) | […/OrderJpaRepository.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/OrderJpaRepository.java)<br>[…/application.yml](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/resources/application.yml) |
| InventoryClient | StockController | rest | Reserves stock (POST /api/stock/reserve) | […/InventoryClient.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/InventoryClient.java)<br>[…/StockController.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/StockController.java) |
| OrderEventsPublisher | Kafka Broker | event | Order placed (topic order-events) | […/OrderEventsPublisher.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/OrderEventsPublisher.java) |
| ShippingGateway | Shipping API | rest | Creates shipment (POST /shipments/{id}) | […/ShippingGateway.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/order-service/src/main/java/com/acme/order/infrastructure/ShippingGateway.java) |
| StockController | StockRepository | depends-on | Reserves stock quantity | […/StockController.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/StockController.java) |
| StockRepository | Orders Database | db | Updates stock table (SQL) | […/StockRepository.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/StockRepository.java) |
| Kafka Broker | OrderEventsListener | event | order-events, order-cancellations (group inventory) | […/OrderEventsListener.java](https://github.com/acme/shop/blob/0123456789abcdef0123456789abcdef01234567/inventory-service/src/main/java/com/acme/inventory/OrderEventsListener.java) |

## Drift violations

No violations.

## Open questions

- The frontend's backend calls are not visible; it is unclear which APIs the web app invokes.
- ShippingGateway is not referenced by OrderService in the excerpts; it is unclear what triggers shipments.
- Payments base URL is configured but no code calling the payments API was found.
- No producer for topic order-cancellations was found in the repository.
- Redis is configured for inventory-service but no code using it was found.
- Terraform defines aws_db_instance 'orders' and aws_msk_cluster 'events'; mapping to compose services is assumed by name.
- inventory-service shares the orders database with order-service, which looks like deliberate architectural drift.

## Provenance

Model generated by `claude-cli` (claude-opus-5-5) in 1 attempt(s); ~12325 input / 3983 output tokens; 15 source excerpts. Every element and relationship cites repository files; diagrams are compiled deterministically.
