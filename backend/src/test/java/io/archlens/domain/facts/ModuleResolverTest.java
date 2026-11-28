package io.archlens.domain.facts;

import io.archlens.domain.source.TreeEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ModuleResolverTest {

    private final ModuleResolver resolver = new ModuleResolver(List.of(
            new TreeEntry("pom.xml", 1),
            new TreeEntry("services/orders/pom.xml", 1),
            new TreeEntry("services/orders/web/package.json", 1),
            new TreeEntry("node_modules/x/package.json", 1)));

    @Test
    void resolvesNearestBuildFileDirectory() {
        assertThat(resolver.moduleOf("services/orders/src/main/java/A.java")).isEqualTo("services/orders");
        assertThat(resolver.moduleOf("services/orders/web/src/main.tsx")).isEqualTo("services/orders/web");
        assertThat(resolver.moduleOf("docs/readme.md")).isEqualTo(ModuleResolver.ROOT);
    }

    @Test
    void doesNotConfusePrefixSiblings() {
        assertThat(resolver.moduleOf("services/orders-legacy/A.java")).isEqualTo(ModuleResolver.ROOT);
    }

    @Test
    void ignoresExcludedDirectories() {
        assertThat(resolver.moduleIds()).containsExactly(".", "services/orders", "services/orders/web");
    }

    @Test
    void rootFallbackWithoutAnyBuildFile() {
        assertThat(new ModuleResolver(List.of(new TreeEntry("a/b.go", 1))).moduleOf("a/b.go")).isEqualTo(".");
    }
}
