package io.archlens.domain.facts;

import io.archlens.domain.facts.FactSheet.BuildModule;
import io.archlens.domain.facts.FactSheet.Dependency;
import io.archlens.domain.facts.FactSheet.Framework;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Derives frameworks from declared dependencies. A key matches a dependency coordinate
 * exactly, or as a prefix when it ends in ':' or '/' (group / path prefix).
 */
public final class FrameworkCatalog {

    private static final Map<String, String> CATALOG = new LinkedHashMap<>();

    static {
        // JVM
        CATALOG.put("org.springframework.boot:", "Spring Boot");
        CATALOG.put("org.springframework.boot:spring-boot-starter-web", "Spring MVC");
        CATALOG.put("org.springframework.boot:spring-boot-starter-webflux", "Spring WebFlux");
        CATALOG.put("org.springframework.boot:spring-boot-starter-data-jpa", "Spring Data JPA");
        CATALOG.put("org.springframework.boot:spring-boot-starter-data-mongodb", "Spring Data MongoDB");
        CATALOG.put("org.springframework.boot:spring-boot-starter-data-redis", "Spring Data Redis");
        CATALOG.put("org.springframework.boot:spring-boot-starter-jdbc", "Spring JDBC");
        CATALOG.put("org.springframework.boot:spring-boot-starter-amqp", "Spring AMQP");
        CATALOG.put("org.springframework.boot:spring-boot-starter-security", "Spring Security");
        CATALOG.put("org.springframework.kafka:spring-kafka", "Spring Kafka");
        CATALOG.put("org.springframework.cloud:spring-cloud-starter-openfeign", "Spring Cloud OpenFeign");
        CATALOG.put("org.springframework.cloud:spring-cloud-starter-gateway", "Spring Cloud Gateway");
        CATALOG.put("io.awspring.cloud:", "Spring Cloud AWS");
        CATALOG.put("io.quarkus:", "Quarkus");
        CATALOG.put("io.micronaut:", "Micronaut");
        CATALOG.put("io.grpc:", "gRPC");
        CATALOG.put("org.flywaydb:", "Flyway");
        CATALOG.put("org.liquibase:", "Liquibase");
        CATALOG.put("org.hibernate.orm:", "Hibernate");
        CATALOG.put("software.amazon.awscdk:", "AWS CDK");
        // Node
        CATALOG.put("react", "React");
        CATALOG.put("vue", "Vue");
        CATALOG.put("@angular/core", "Angular");
        CATALOG.put("svelte", "Svelte");
        CATALOG.put("next", "Next.js");
        CATALOG.put("express", "Express");
        CATALOG.put("@nestjs/core", "NestJS");
        CATALOG.put("fastify", "Fastify");
        CATALOG.put("kafkajs", "KafkaJS");
        CATALOG.put("amqplib", "amqplib (RabbitMQ)");
        CATALOG.put("prisma", "Prisma");
        CATALOG.put("@prisma/client", "Prisma");
        CATALOG.put("typeorm", "TypeORM");
        CATALOG.put("aws-cdk-lib", "AWS CDK");
        // Go
        CATALOG.put("github.com/gin-gonic/gin", "Gin");
        CATALOG.put("github.com/labstack/echo/", "Echo");
        CATALOG.put("github.com/gofiber/fiber/", "Fiber");
        CATALOG.put("github.com/go-chi/chi/", "chi");
        CATALOG.put("google.golang.org/grpc", "gRPC");
        CATALOG.put("github.com/segmentio/kafka-go", "kafka-go");
        CATALOG.put("gorm.io/gorm", "GORM");
    }

    private FrameworkCatalog() {
    }

    public static List<Framework> detect(List<BuildModule> modules) {
        record Acc(Set<String> versions, Set<String> modules, Set<String> evidence) {
        }
        var found = new LinkedHashMap<String, Acc>();
        for (var module : modules) {
            for (Dependency dep : module.dependencies()) {
                for (var entry : CATALOG.entrySet()) {
                    if (matches(entry.getKey(), dep.coordinate())) {
                        var acc = found.computeIfAbsent(entry.getValue(),
                                k -> new Acc(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>()));
                        if (dep.version() != null && !dep.version().isBlank()) acc.versions().add(dep.version());
                        acc.modules().add(module.id());
                        acc.evidence().addAll(module.evidence());
                    }
                }
            }
        }
        var result = new ArrayList<Framework>();
        found.forEach((name, acc) -> result.add(new Framework(name,
                acc.versions().stream().sorted().findFirst().orElse(null),
                acc.modules().stream().sorted().toList(),
                acc.evidence().stream().sorted().toList())));
        result.sort(Comparator.comparing(Framework::name));
        return result;
    }

    static boolean matches(String key, String coordinate) {
        if (key.endsWith(":") || key.endsWith("/")) {
            return coordinate.startsWith(key);
        }
        return coordinate.equals(key);
    }
}
