package io.archlens.domain.source;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FileSelectorTest {

    @ParameterizedTest
    @CsvSource({
            "pom.xml, BUILD",
            "svc/build.gradle.kts, BUILD",
            "web/package.json, BUILD",
            "go.mod, BUILD",
            "README.md, README",
            "Dockerfile, CONTAINER",
            "svc/api.Dockerfile, CONTAINER",
            "docker-compose.yml, ORCHESTRATION",
            "compose.prod.yaml, ORCHESTRATION",
            "k8s/deploy.yaml, ORCHESTRATION",
            "charts/shop/Chart.yaml, ORCHESTRATION",
            "svc/src/main/resources/application-prod.yml, APP_CONFIG",
            "svc/src/main/resources/bootstrap.properties, APP_CONFIG",
            "docs/openapi.yaml, API_SPEC",
            "openapi/orders.yaml, API_SPEC",
            "api/swagger.json, API_SPEC",
            "infra/main.tf, IAC",
            "svc/src/main/java/a/B.java, SOURCE",
            "svc/src/main/java/io/x/adapter/out/db/Repo.java, SOURCE",
            "src/main/java/com/acme/build/Builder.java, SOURCE"
    })
    void categorizesKnownFiles(String path, FileCategory expected) {
        assertThat(FileSelector.categorize(new TreeEntry(path, 10), false)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "node_modules/x/package.json",
            "svc/target/classes/application.yml",
            "out/production/x/A.java",
            "web/dist/assets/openapi.json",
            "src/main/node_modules/x/package.json",
            "svc/src/test/java/a/BTest.java",
            "svc/src/test/resources/application.yml",
            "docs/README.md",
            "src/main/resources/logback.xml",
            "image.png"
    })
    void ignoresIrrelevantFiles(String path) {
        assertThat(FileSelector.categorize(new TreeEntry(path, 10), false)).isEmpty();
    }

    @Test
    void cdkSourcesOnlyCountWhenCdkJsonPresent() {
        var entry = new TreeEntry("infra/lib/stack.ts", 10);

        assertThat(FileSelector.categorize(entry, false)).isEmpty();
        assertThat(FileSelector.categorize(entry, true)).contains(FileCategory.IAC);
    }

    @Test
    void prioritisesBuildAndInfraOverSourceWithinFileBudget() {
        var tree = List.of(
                new TreeEntry("svc/src/main/java/a/A.java", 100),
                new TreeEntry("svc/src/main/java/a/B.java", 100),
                new TreeEntry("docker-compose.yml", 100),
                new TreeEntry("pom.xml", 100));

        var selection = FileSelector.select(tree, new IngestLimits(3, 1_000, 10_000, 0));

        assertThat(selection.selected()).containsExactly("pom.xml", "docker-compose.yml", "svc/src/main/java/a/A.java");
        assertThat(selection.skipped()).containsExactly("svc/src/main/java/a/B.java");
    }

    @Test
    void skipsFilesOverSizeAndTotalBudget() {
        var tree = List.of(
                new TreeEntry("pom.xml", 5_000),
                new TreeEntry("a/pom.xml", 600),
                new TreeEntry("b/pom.xml", 600));

        var selection = FileSelector.select(tree, new IngestLimits(10, 1_000, 1_000, 0));

        assertThat(selection.selected()).containsExactly("a/pom.xml");
        assertThat(selection.skipped()).containsExactlyInAnyOrder("pom.xml", "b/pom.xml");
    }

    @Test
    void selectionIsDeterministic() {
        var tree = List.of(new TreeEntry("b/pom.xml", 1), new TreeEntry("a/pom.xml", 1), new TreeEntry("pom.xml", 1));
        var limits = IngestLimits.defaults();

        assertThat(FileSelector.select(tree, limits)).isEqualTo(FileSelector.select(tree.reversed(), limits));
    }
}
