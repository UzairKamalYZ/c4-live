package io.archlens.adapter.out.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.facts.FactSheet.Dependency;
import io.archlens.domain.facts.FactSheet.Direction;
import io.archlens.domain.facts.FactSheet.MessagingTechnology;
import io.archlens.domain.facts.FactSheet.OutboundKind;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.domain.source.TreeEntry;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Focused cases per extractor, on inline snapshots. */
class ExtractorUnitTest {

    private static FactSheet run(FactExtractor extractor, Map<String, String> files) {
        var tree = files.entrySet().stream().map(e -> new TreeEntry(e.getKey(), e.getValue().length())).toList();
        var snapshot = new SourceSnapshot(new RepoCoordinates("acme", "x"), "main",
                "0123456789abcdef0123456789abcdef01234567", tree, false, new LinkedHashMap<>(files), java.util.List.of());
        var collector = new FactCollector(snapshot);
        extractor.extract(snapshot, collector);
        return collector.build();
    }

    @Nested
    class Gradle {
        @Test
        void parsesKotlinAndGroovyDependencyNotationAndIncludes() {
            var sheet = run(new GradleExtractor(), Map.of(
                    "build.gradle.kts", """
                            plugins { id("org.springframework.boot") version "3.3.0" }
                            dependencies {
                                implementation("org.springframework.boot:spring-boot-starter-webflux")
                                runtimeOnly("org.postgresql:postgresql:42.7.3")
                                testImplementation("org.junit.jupiter:junit-jupiter:5.10.0")
                            }
                            """,
                    "settings.gradle.kts", """
                            rootProject.name = "fleet"
                            include(":api", ":worker")
                            """));

            var module = sheet.modules().getFirst();
            assertThat(module.name()).isEqualTo("fleet");
            assertThat(module.submodules()).containsExactly("api", "worker");
            assertThat(module.dependencies()).containsExactly(
                    new Dependency("org.springframework.boot:spring-boot-gradle-plugin", "3.3.0"),
                    new Dependency("org.springframework.boot:spring-boot-starter-webflux", null),
                    new Dependency("org.postgresql:postgresql", "42.7.3"));
            assertThat(sheet.frameworks()).extracting(FactSheet.Framework::name).contains("Spring Boot", "Spring WebFlux");
        }
    }

    @Nested
    class GoMod {
        @Test
        void parsesModuleAndRequireBlock() {
            var sheet = run(new GoModExtractor(), Map.of("svc/go.mod", """
                    module github.com/acme/fleet

                    go 1.22

                    require (
                        github.com/gin-gonic/gin v1.10.0
                        google.golang.org/grpc v1.64.0 // indirect
                    )
                    require github.com/segmentio/kafka-go v0.4.47
                    """));

            var module = sheet.modules().getFirst();
            assertThat(module.id()).isEqualTo("svc");
            assertThat(module.name()).isEqualTo("github.com/acme/fleet");
            assertThat(module.dependencies()).extracting(Dependency::coordinate)
                    .containsExactly("github.com/gin-gonic/gin", "google.golang.org/grpc", "github.com/segmentio/kafka-go");
            assertThat(sheet.frameworks()).extracting(FactSheet.Framework::name).containsExactly("Gin", "gRPC", "kafka-go");
        }
    }

    @Nested
    class Maven {
        @Test
        void rejectsXxePayloads() {
            var sheet = run(new MavenExtractor(), Map.of("pom.xml", """
                    <?xml version="1.0"?>
                    <!DOCTYPE project [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                    <project><artifactId>&xxe;</artifactId></project>
                    """));

            assertThat(sheet.modules()).isEmpty();
            assertThat(sheet.warnings()).singleElement().asString().startsWith("Could not parse pom.xml");
        }
    }

    @Nested
    class Java {
        private final JavaSourceExtractor java = new JavaSourceExtractor();

        @Test
        void jaxRsEndpoints() {
            var sheet = run(java, Map.of("src/main/java/a/Res.java", """
                    package a;
                    import jakarta.ws.rs.*;
                    @Path("/fleet")
                    public class Res {
                        @GET @Path("{id}") public String get() { return ""; }
                        @POST public void create() {}
                    }
                    """));

            assertThat(sheet.endpoints()).extracting(FactSheet.Endpoint::method, FactSheet.Endpoint::path)
                    .containsExactly(tuple("POST", "/fleet"), tuple("GET", "/fleet/{id}"));
        }

        @Test
        void rabbitAndWebClientAndValueInjectedTarget() {
            var sheet = run(java, Map.of("src/main/java/a/Svc.java", """
                    package a;
                    import org.springframework.amqp.rabbit.core.RabbitTemplate;
                    import org.springframework.amqp.rabbit.annotation.RabbitListener;
                    import org.springframework.beans.factory.annotation.Value;
                    import org.springframework.web.reactive.function.client.WebClient;
                    public class Svc {
                        private final RabbitTemplate rabbit;
                        private final WebClient web;
                        Svc(RabbitTemplate rabbit, @Value("${billing.base-url}") String url) {
                            this.rabbit = rabbit;
                            this.web = WebClient.create(url);
                        }
                        void publish(Object o) { rabbit.convertAndSend("billing.exchange", "invoice.created", o); }
                        void dynamic(String q, Object o) { rabbit.convertAndSend(q, o); }
                        @RabbitListener(queues = "invoices") void on(String m) {}
                    }
                    """));

            assertThat(sheet.messaging()).extracting(FactSheet.MessagingChannel::technology,
                            FactSheet.MessagingChannel::destination, FactSheet.MessagingChannel::direction)
                    .containsExactly(
                            tuple(MessagingTechnology.RABBITMQ, "<dynamic>", Direction.PRODUCE),
                            tuple(MessagingTechnology.RABBITMQ, "billing.exchange", Direction.PRODUCE),
                            tuple(MessagingTechnology.RABBITMQ, "invoices", Direction.CONSUME));
            assertThat(sheet.outboundCalls()).extracting(FactSheet.OutboundCall::kind, FactSheet.OutboundCall::target)
                    .containsExactly(tuple(OutboundKind.WEB_CLIENT, "${billing.base-url}"));
        }

        @Test
        void unparsableFileIsAWarningNotAFailure() {
            var sheet = run(java, Map.of("src/main/java/a/Broken.java", "package a; class {"));

            assertThat(sheet.warnings()).containsExactly("Could not parse src/main/java/a/Broken.java");
        }

        @Test
        void staticAndNestedImportsResolveToPackages() {
            var sheet = run(java, Map.of(
                    "src/main/java/a/A.java", "package a; import static b.Util.helper; import b.Outer.Inner; import c.*; class A {}",
                    "src/main/java/b/Util.java", "package b; public class Util {}",
                    "src/main/java/c/C.java", "package c; public class C {}"));

            assertThat(sheet.importGraph().packageEdges()).extracting(FactSheet.ImportEdge::from, FactSheet.ImportEdge::to)
                    .containsExactly(tuple("a", "b"), tuple("a", "c"));
        }
    }

    @Nested
    class Connections {
        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "jdbc:postgresql://db.internal:5432/orders?ssl=true | postgresql | db.internal | orders",
                "jdbc:mysql://${DB_HOST:mysql}:3306/shop               | mysql      | mysql       | shop",
                "jdbc:sqlserver://sql:1433;databaseName=fleet          | sqlserver  | sql         | fleet",
                "mongodb://admin:pw@mongo:27017/catalog                | mongodb    | mongo       | catalog",
                "r2dbc:postgresql://pg/app                             | postgresql | pg          | app",
                "jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1                  | h2         | in-memory   | testdb"
        })
        void parsesConnectionStrings(String url, String tech, String host, String db) {
            assertThat(ConnectionStrings.parse(url)).contains(new ConnectionStrings.Target(tech, host, db));
        }

        @Test
        void neverReturnsCredentials() {
            assertThat(ConnectionStrings.parse("mongodb://admin:pw@mongo/catalog").orElseThrow().toString()).doesNotContain("pw");
            assertThat(ConnectionStrings.stripCredentials("https://u:p@h.example.com/x")).isEqualTo("https://h.example.com/x");
        }
    }

    @Nested
    class Kubernetes {
        @Test
        void cronJobsHelmChartsAndTemplatesAreSkippedGracefully() {
            var sheet = run(new KubernetesExtractor(), Map.of(
                    "deploy/cron.yaml", """
                            apiVersion: batch/v1
                            kind: CronJob
                            metadata: { name: nightly }
                            spec:
                              jobTemplate:
                                spec:
                                  template:
                                    spec:
                                      containers: [{ name: job, image: "acme/report:2" }]
                            """,
                    "charts/shop/Chart.yaml", "name: shop\nappVersion: \"1.4.0\"\ndependencies:\n  - name: postgresql\n",
                    "charts/shop/templates/deploy.yaml", "apiVersion: apps/v1\nkind: Deployment\nmetadata:\n  name: {{ .Release.Name }}\n"));

            assertThat(sheet.deployables()).extracting(FactSheet.Deployable::kind, FactSheet.Deployable::name,
                            FactSheet.Deployable::image)
                    .containsExactly(
                            tuple(FactSheet.DeployableKind.HELM_CHART, "shop", "1.4.0"),
                            tuple(FactSheet.DeployableKind.K8S_WORKLOAD, "nightly", "acme/report:2"));
            assertThat(sheet.warnings()).isEmpty();
        }
    }

    @Nested
    class Npm {
        @Test
        void workspacesAndMalformedJson() {
            var sheet = run(new NpmExtractor(new ObjectMapper()), Map.of(
                    "package.json", "{\"name\":\"mono\",\"private\":true,\"workspaces\":[\"apps/*\"],\"dependencies\":{\"@nestjs/core\":\"10\"}}",
                    "apps/web/package.json", "{ not json"));

            assertThat(sheet.modules()).singleElement().satisfies(m -> {
                assertThat(m.submodules()).containsExactly("apps/*");
                assertThat(m.packaging()).isEqualTo("private");
            });
            assertThat(sheet.frameworks()).extracting(FactSheet.Framework::name).containsExactly("NestJS");
            assertThat(sheet.warnings()).singleElement().asString().contains("apps/web/package.json");
        }
    }

    @Nested
    class Iac {
        @Test
        void cdkConstructsWhenCdkJsonPresent() {
            var sheet = run(new IacExtractor(), Map.of(
                    "cdk.json", "{\"app\":\"npx ts-node bin/app.ts\"}",
                    "lib/stack.ts", "new rds.DatabaseInstance(this, 'OrdersDb', {}); new sqs.Queue(this, \"Events\");"));

            assertThat(sheet.infrastructure()).extracting(FactSheet.InfraResource::type, FactSheet.InfraResource::name)
                    .containsExactly(tuple("rds.DatabaseInstance", "OrdersDb"), tuple("sqs.Queue", "Events"));
            assertThat(sheet.frameworks()).extracting(FactSheet.Framework::name).containsExactly("AWS CDK");
        }
    }
}
