package io.archlens.adapter.out.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.archlens.application.service.StaticAnalysisService;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.facts.FactSheet.BuildModule;
import io.archlens.domain.facts.FactSheet.CodeComponent;
import io.archlens.domain.facts.FactSheet.DataStore;
import io.archlens.domain.facts.FactSheet.Deployable;
import io.archlens.domain.facts.FactSheet.DeployableKind;
import io.archlens.domain.facts.FactSheet.Direction;
import io.archlens.domain.facts.FactSheet.Endpoint;
import io.archlens.domain.facts.FactSheet.Evidenced;
import io.archlens.domain.facts.FactSheet.Framework;
import io.archlens.domain.facts.FactSheet.ImportEdge;
import io.archlens.domain.facts.FactSheet.InfraResource;
import io.archlens.domain.facts.FactSheet.MessagingChannel;
import io.archlens.domain.facts.FactSheet.MessagingTechnology;
import io.archlens.domain.facts.FactSheet.OutboundCall;
import io.archlens.domain.facts.FactSheet.OutboundKind;
import io.archlens.domain.facts.FactSheet.Stereotype;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Runs every built-in extractor over the "shop" fixture repository. */
class SampleRepoFactSheetTest {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static SourceSnapshot snapshot;
    private static FactSheet sheet;

    @BeforeAll
    static void analyze() throws Exception {
        snapshot = SampleRepos.snapshot("shop");
        sheet = new StaticAnalysisService(DefaultExtractors.all(JSON)).analyze(snapshot);
        // Human-inspectable output for review; not asserted on.
        Path out = Path.of("target/factsheets/shop.json");
        Files.createDirectories(out.getParent());
        Files.writeString(out, JSON.writeValueAsString(sheet));
    }

    @Test
    void ingestSelectionSkipsTestsAndExcludedDirectories() {
        assertThat(snapshot.files().keySet())
                .contains("pom.xml", "order-service/src/main/java/com/acme/order/domain/OrderService.java")
                .noneMatch(p -> p.contains("node_modules"))
                .noneMatch(p -> p.contains("src/test/"))
                .doesNotContain("frontend/src/main.tsx");
    }

    @Test
    void languages() {
        assertThat(sheet.languages()).extracting(FactSheet.LanguageStat::language)
                .startsWith("Java").contains("TypeScript", "HCL");
    }

    @Test
    void modulesFromMavenAndNpm() {
        assertThat(sheet.modules()).extracting(BuildModule::id, BuildModule::name, BuildModule::buildTool)
                .containsExactly(
                        tuple(".", "shop-parent", FactSheet.BuildTool.MAVEN),
                        tuple("frontend", "shop-web", FactSheet.BuildTool.NPM),
                        tuple("inventory-service", "inventory-service", FactSheet.BuildTool.MAVEN),
                        tuple("order-service", "order-service", FactSheet.BuildTool.MAVEN));
        assertThat(sheet.modules().getFirst().submodules()).containsExactly("order-service", "inventory-service");
        var feign = sheet.modules().getLast().dependencies().stream()
                .filter(d -> d.coordinate().endsWith("openfeign")).findFirst().orElseThrow();
        assertThat(feign.version()).isEqualTo("4.1.3");
        assertThat(sheet.modules().getLast().dependencies()).noneMatch(d -> d.coordinate().contains("junit"));
    }

    @Test
    void frameworks() {
        assertThat(sheet.frameworks()).extracting(Framework::name).contains(
                "React", "Spring Boot", "Spring MVC", "Spring Data JPA", "Spring Kafka",
                "Spring Cloud OpenFeign", "Spring JDBC", "Spring Data Redis");
        var boot = sheet.frameworks().stream().filter(f -> f.name().equals("Spring Boot")).findFirst().orElseThrow();
        assertThat(boot.version()).isEqualTo("3.3.4");
        assertThat(sheet.frameworks()).extracting(Framework::name).doesNotContain("Express"); // node_modules ignored
    }

    @Test
    void springComponents() {
        assertThat(sheet.components()).extracting(CodeComponent::name, CodeComponent::stereotype, CodeComponent::module)
                .contains(
                        tuple("OrderApplication", Stereotype.APPLICATION, "order-service"),
                        tuple("OrderController", Stereotype.CONTROLLER, "order-service"),
                        tuple("OrderService", Stereotype.SERVICE, "order-service"),
                        tuple("OrderJpaRepository", Stereotype.REPOSITORY, "order-service"),
                        tuple("Order", Stereotype.ENTITY, "order-service"),
                        tuple("InventoryClient", Stereotype.CLIENT, "order-service"),
                        tuple("OrderEventsListener", Stereotype.LISTENER, "inventory-service"),
                        tuple("StockRepository", Stereotype.REPOSITORY, "inventory-service"));
    }

    @Test
    void restEndpoints() {
        assertThat(sheet.endpoints()).extracting(Endpoint::method, Endpoint::path, Endpoint::handler)
                .containsExactly(
                        tuple("GET", "/api/orders", "OrderController#list"),
                        tuple("POST", "/api/orders", "OrderController#place"),
                        tuple("GET", "/api/orders/{id}", "OrderController#get"),
                        tuple("PUT", "/api/orders/{id}/cancel", "OrderController#cancel"),
                        tuple("POST", "/api/stock/reserve", "StockController#reserve"));
    }

    @Test
    void outboundCalls() {
        assertThat(sheet.outboundCalls()).extracting(OutboundCall::kind, OutboundCall::target, OutboundCall::module)
                .contains(
                        tuple(OutboundKind.FEIGN, "inventory (${inventory.url})", "order-service"),
                        tuple(OutboundKind.REST_CLIENT, "https://api.shipping.example.com/v2", "order-service"),
                        tuple(OutboundKind.CONFIGURED_URL, "inventory.url=http://inventory-service:8081", "order-service"),
                        tuple(OutboundKind.CONFIGURED_URL, "payments.base-url=https://payments.example.com/api", "order-service"));
    }

    @Test
    void messaging() {
        assertThat(sheet.messaging()).extracting(MessagingChannel::technology, MessagingChannel::destination,
                        MessagingChannel::direction, MessagingChannel::module)
                .contains(
                        tuple(MessagingTechnology.KAFKA, "order-events", Direction.PRODUCE, "order-service"),
                        tuple(MessagingTechnology.KAFKA, "order-events", Direction.CONSUME, "inventory-service"),
                        tuple(MessagingTechnology.KAFKA, "order-cancellations", Direction.CONSUME, "inventory-service"),
                        tuple(MessagingTechnology.KAFKA, "kafka:9092", Direction.BROKER, "order-service"),
                        tuple(MessagingTechnology.KAFKA, "kafka", Direction.BROKER, "."));
    }

    @Test
    void sharedDatabaseIsMergedAcrossServicesAndCompose() {
        var orders = sheet.dataStores().stream()
                .filter(d -> d.technology().equals("postgresql") && "orders".equals(d.database()))
                .findFirst().orElseThrow();
        assertThat(orders.host()).isEqualTo("orders-db");
        assertThat(orders.modules()).containsExactly("inventory-service", "order-service");
        assertThat(orders.evidence()).containsExactly(
                "docker-compose.yml",
                "inventory-service/src/main/resources/application.properties",
                "order-service/src/main/resources/application.yml");
        assertThat(sheet.dataStores()).extracting(DataStore::technology, DataStore::host)
                .contains(tuple("redis", "cache"));
    }

    @Test
    void deployables() {
        assertThat(sheet.deployables()).extracting(Deployable::kind, Deployable::name, Deployable::module)
                .contains(
                        tuple(DeployableKind.COMPOSE_SERVICE, "order-service", "order-service"),
                        tuple(DeployableKind.COMPOSE_SERVICE, "inventory-service", "inventory-service"),
                        tuple(DeployableKind.COMPOSE_SERVICE, "web", "frontend"),
                        tuple(DeployableKind.COMPOSE_SERVICE, "orders-db", "."),
                        tuple(DeployableKind.DOCKERFILE, "order-service", "order-service"),
                        tuple(DeployableKind.K8S_WORKLOAD, "order-service", "."),
                        tuple(DeployableKind.K8S_SERVICE, "order-service", "."));
        var dockerfile = sheet.deployables().stream()
                .filter(d -> d.kind() == DeployableKind.DOCKERFILE && d.name().equals("order-service")).findFirst().orElseThrow();
        assertThat(dockerfile.image()).isEqualTo("eclipse-temurin:21-jre");
        assertThat(dockerfile.ports()).containsExactly("8080");
        var inventory = sheet.deployables().stream()
                .filter(d -> d.kind() == DeployableKind.COMPOSE_SERVICE && d.name().equals("inventory-service")).findFirst().orElseThrow();
        assertThat(inventory.dependsOn()).containsExactly("orders-db", "kafka");
    }

    @Test
    void apiSpecAndInfrastructure() {
        assertThat(sheet.apiSpecs()).singleElement().satisfies(spec -> {
            assertThat(spec.title()).isEqualTo("Order API");
            assertThat(spec.operations()).containsExactly("GET /api/orders", "POST /api/orders", "GET /api/orders/{id}");
        });
        assertThat(sheet.infrastructure()).extracting(InfraResource::type, InfraResource::name)
                .containsExactly(tuple("aws_db_instance", "orders"), tuple("aws_msk_cluster", "events"),
                        tuple("module", "network"));
    }

    @Test
    void importGraphShowsDomainDependingOnInfrastructure() {
        assertThat(sheet.importGraph().packageEdges()).extracting(ImportEdge::from, ImportEdge::to)
                .contains(
                        tuple("com.acme.order.api", "com.acme.order.domain"),
                        tuple("com.acme.order.domain", "com.acme.order.infrastructure"),
                        tuple("com.acme.order.infrastructure", "com.acme.order.domain"))
                .noneMatch(t -> t.toList().contains("org.springframework.web.bind.annotation"));
        assertThat(sheet.importGraph().moduleEdges()).isEmpty(); // services don't import each other
        assertThat(sheet.importGraph().externalImports()).extracting(ImportEdge::from, ImportEdge::to)
                .contains(tuple("com.acme.order.domain", "org.springframework.stereotype"),
                        tuple("com.acme.order.domain", "jakarta.persistence"))
                .noneMatch(t -> String.valueOf(t.toList().get(1)).startsWith("java."));
    }

    @Test
    void everyFactCitesExistingPaths() {
        var all = new ArrayList<Evidenced>();
        Stream.of(sheet.frameworks(), sheet.modules(), sheet.components(), sheet.endpoints(), sheet.outboundCalls(),
                        sheet.messaging(), sheet.dataStores(), sheet.deployables(), sheet.apiSpecs(), sheet.infrastructure(),
                        sheet.importGraph().packageEdges())
                .forEach(all::addAll);

        assertThat(all).isNotEmpty().allSatisfy(fact ->
                assertThat(fact.evidence()).isNotEmpty().allSatisfy(p -> assertThat(snapshot.exists(p)).isTrue()));
        assertThat(sheet.warnings()).isEmpty();
    }

    @Test
    void noSecretsInFactSheet() throws Exception {
        String json = JSON.writeValueAsString(sheet);

        assertThat(json).doesNotContain("s3cr3t", "hunter2", "also-secret", "POSTGRES_PASSWORD", "example\"");
    }

    @Test
    void deterministic() {
        var again = new StaticAnalysisService(DefaultExtractors.all(JSON)).analyze(SampleRepos.snapshot("shop"));

        assertThat(again).isEqualTo(sheet);
    }

    @Test
    void factSheetIsSerializableWithoutAnnotations() throws Exception {
        var tree = JSON.readTree(JSON.writeValueAsString(sheet));

        assertThat(tree.path("endpoints").get(0).path("evidence").get(0).asText())
                .isEqualTo("order-service/src/main/java/com/acme/order/api/OrderController.java");
        assertThat(List.of("repo", "commitSha", "languages", "frameworks", "modules", "components", "endpoints",
                "outboundCalls", "messaging", "dataStores", "deployables", "apiSpecs", "infrastructure", "importGraph",
                "warnings")).allSatisfy(field -> assertThat(tree.has(field)).as(field).isTrue());
    }
}
