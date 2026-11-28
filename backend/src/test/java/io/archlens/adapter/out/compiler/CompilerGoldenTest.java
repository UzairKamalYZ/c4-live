package io.archlens.adapter.out.compiler;

import io.archlens.application.port.out.ModelCompiler.CompileInput;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.C4Views;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.model.SourceLinks;
import io.archlens.testsupport.Graphs;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Golden files for every format, generated from real model output (graphs/shop-graph.json).
 * Regenerate after an intentional change with:
 * <pre>./mvnw test -Dtest=CompilerGoldenTest -Darchlens.updateGolden=true</pre>
 * and review the diff. Mermaid goldens are additionally parsed by mermaid.js
 * (scripts/validate-mermaid.mjs, run in the frontend test suite).
 */
class CompilerGoldenTest {

    static final Path GOLDEN = Path.of("src/test/resources/golden/shop");
    static final boolean UPDATE = Boolean.getBoolean("archlens.updateGolden");

    static CompileInput shopInput() {
        C4Graph graph = Graphs.shop();
        var stats = new GenerationStats("claude-cli", "claude-opus-5-5", 1, 7533, 12325, 3983, 15);
        return new CompileInput(graph, C4Views.of(graph), SourceLinks.of(graph), null, stats);
    }

    @Test
    void mermaidViewsMatchGolden() throws IOException {
        var compiled = new MermaidC4Compiler().compile(shopInput());

        assertThat(compiled.views().keySet()).containsExactly(
                "context", "containers:acme-shop", "components:order-service", "components:inventory-service");
        for (var view : compiled.views().entrySet()) {
            golden("mermaid/" + view.getKey().replace(':', '_') + ".mmd", view.getValue());
        }
        assertThat(compiled.document()).isEqualTo(compiled.views().get("containers:acme-shop"));
    }

    @Test
    void plantUmlMatchesGolden() throws IOException {
        golden("shop.puml", new PlantUmlC4Compiler().compile(shopInput()).document());
    }

    @Test
    void structurizrMatchesGolden() throws IOException {
        golden("shop.dsl", new StructurizrDslCompiler().compile(shopInput()).document());
    }

    @Test
    void markdownMatchesGolden() throws IOException {
        golden("shop.md", new MarkdownReportCompiler().compile(shopInput()).document());
    }

    @Test
    void allLinksPointToGithubPermalinks() {
        var input = shopInput();
        var all = new ArrayList<String>();
        DefaultCompilers.all().forEach(c -> all.add(c.compile(input).document()));
        all.addAll(new MermaidC4Compiler().compile(input).views().values());

        var urls = new ArrayList<String>();
        var m = java.util.regex.Pattern.compile("https?://[^\\s\")]+").matcher(String.join("\n", all));
        while (m.find()) urls.add(m.group());
        assertThat(urls).isNotEmpty().allSatisfy(u ->
                assertThat(u).startsWith("https://github.com/acme/shop/").contains(input.graph().commitSha()));
    }

    @Test
    void compilersAreDeterministic() {
        var a = DefaultCompilers.all().stream().map(c -> c.compile(shopInput()).document()).toList();
        var b = DefaultCompilers.all().stream().map(c -> c.compile(shopInput()).document()).toList();
        assertThat(a).isEqualTo(b);
    }

    static void golden(String name, String actual) throws IOException {
        Path file = GOLDEN.resolve(name);
        if (UPDATE || !Files.exists(file)) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, actual);
            if (!UPDATE) throw new AssertionError("Golden file created, review and re-run: " + file);
        }
        assertThat(actual).as("golden " + name + " (re-run with -Darchlens.updateGolden=true if intended)")
                .isEqualTo(Files.readString(file));
    }

    static List<String> mermaidGoldens() throws IOException {
        try (var files = Files.list(GOLDEN.resolve("mermaid"))) {
            return files.map(Path::toString).sorted().toList();
        }
    }
}
