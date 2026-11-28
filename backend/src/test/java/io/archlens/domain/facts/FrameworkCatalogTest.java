package io.archlens.domain.facts;

import io.archlens.domain.facts.FactSheet.BuildModule;
import io.archlens.domain.facts.FactSheet.BuildTool;
import io.archlens.domain.facts.FactSheet.Dependency;
import io.archlens.domain.facts.FactSheet.Framework;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FrameworkCatalogTest {

    private static BuildModule module(String id, BuildTool tool, Dependency... deps) {
        return new BuildModule(id, id, tool, "jar", List.of(), List.of(deps), List.of(id + "/build"));
    }

    @Test
    void detectsFrameworksAcrossModulesWithEvidence() {
        var frameworks = FrameworkCatalog.detect(List.of(
                module("orders", BuildTool.MAVEN,
                        new Dependency("org.springframework.boot:spring-boot-starter-web", "3.3.4"),
                        new Dependency("org.springframework.kafka:spring-kafka", null)),
                module("web", BuildTool.NPM, new Dependency("react", "^18.3.1")),
                module("billing", BuildTool.MAVEN, new Dependency("org.springframework.boot:spring-boot-starter-web", null))));

        assertThat(frameworks).extracting(Framework::name)
                .containsExactly("React", "Spring Boot", "Spring Kafka", "Spring MVC");
        var mvc = frameworks.stream().filter(f -> f.name().equals("Spring MVC")).findFirst().orElseThrow();
        assertThat(mvc.modules()).containsExactly("billing", "orders");
        assertThat(mvc.version()).isEqualTo("3.3.4");
        assertThat(mvc.evidence()).containsExactly("billing/build", "orders/build");
    }

    @Test
    void prefixKeysMatchOnlyOnBoundary() {
        assertThat(FrameworkCatalog.matches("io.quarkus:", "io.quarkus:quarkus-core")).isTrue();
        assertThat(FrameworkCatalog.matches("react", "react-dom")).isFalse();
        assertThat(FrameworkCatalog.matches("github.com/labstack/echo/", "github.com/labstack/echo/v4")).isTrue();
    }
}
