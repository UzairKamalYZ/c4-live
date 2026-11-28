package io.archlens.domain.drift;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.adapter.out.analysis.ArchlensYmlParser;
import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.adapter.out.json.JacksonC4JsonCodec;
import io.archlens.application.service.StaticAnalysisService;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.facts.FactSheet.ImportEdge;
import io.archlens.domain.facts.FactSheet.ImportGraph;
import io.archlens.domain.model.C4.Severity;
import io.archlens.domain.model.C4.Violation;
import io.archlens.domain.model.C4Graph;
import io.archlens.testsupport.FakeLlm;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class DriftEngineTest {

    private static FactSheet facts;
    private static C4Graph graph;
    private final ArchlensYmlParser yml = new ArchlensYmlParser();

    @BeforeAll
    static void load() {
        facts = new StaticAnalysisService(DefaultExtractors.all(new ObjectMapper())).analyze(SampleRepos.snapshot("shop"));
        graph = new JacksonC4JsonCodec(new ObjectMapper()).parseDraft(FakeLlm.shopDraft()).draft().orElseThrow()
                .toGraph("acme/shop", SampleRepos.SHA, Instant.EPOCH);
    }

    private static List<Violation> rule(List<Violation> all, String id) {
        return all.stream().filter(v -> v.ruleId().equals(id)).toList();
    }

    @Test
    void sampleRepoHasTheDeliberateDrift() {
        var violations = DriftEngine.evaluate(graph, facts, DriftConfig.defaults());

        assertThat(rule(violations, DriftConfig.DOMAIN_INDEPENDENCE)).extracting(Violation::from, Violation::to)
                .containsExactlyInAnyOrder(
                        tuple("com.acme.order.domain", "com.acme.order.infrastructure"),
                        tuple("com.acme.order.domain", "org.springframework"),
                        tuple("com.acme.order.domain", "jakarta.persistence"));
        assertThat(rule(violations, DriftConfig.NO_SHARED_DATABASE)).singleElement().satisfies(v -> {
            assertThat(v.from()).isEqualTo("inventory-service, order-service");
            assertThat(v.to()).isEqualTo("orders-db");
            assertThat(v.severity()).isEqualTo(Severity.HIGH);
            assertThat(v.evidence()).contains("inventory-service/src/main/resources/application.properties");
        });
        assertThat(rule(violations, DriftConfig.NO_CYCLES)).singleElement().satisfies(v -> {
            assertThat(v.from()).isEqualTo("com.acme.order.domain");
            assertThat(v.to()).isEqualTo("com.acme.order.infrastructure");
            assertThat(v.severity()).isEqualTo(Severity.MEDIUM);
            assertThat(v.suggestedFix()).contains("cycle");
        });
        assertThat(rule(violations, DriftConfig.ADAPTERS_DEPEND_ON_PORTS)).isEmpty();
        // high before medium, evidence always present
        assertThat(violations.getFirst().severity()).isEqualTo(Severity.HIGH);
        assertThat(violations).allSatisfy(v -> assertThat(v.evidence()).isNotEmpty());
    }

    @Test
    void deterministic() {
        assertThat(DriftEngine.evaluate(graph, facts, DriftConfig.defaults()))
                .isEqualTo(DriftEngine.evaluate(graph, facts, DriftConfig.defaults()));
    }

    @Test
    void adaptersDependOnPortsAndModuleCycles() {
        var imports = new ImportGraph(List.of(),
                List.of(edge("com.x.application.port", "com.x.adapter.out.db"), edge("com.x.application", "com.x.web")),
                List.of(edge("billing", "orders"), edge("orders", "billing"), edge("orders", "shared")),
                List.of());
        var f = factsWith(imports);

        var violations = DriftEngine.evaluate(emptyGraph(), f, DriftConfig.defaults());

        assertThat(rule(violations, DriftConfig.ADAPTERS_DEPEND_ON_PORTS)).extracting(Violation::from, Violation::to)
                .containsExactly(tuple("com.x.application", "com.x.web"), tuple("com.x.application.port", "com.x.adapter.out.db"));
        assertThat(rule(violations, DriftConfig.NO_CYCLES)).extracting(Violation::from, Violation::to)
                .containsExactly(tuple("billing", "orders"));
    }

    @Test
    void stronglyConnectedComponentsFindLongerCycles() {
        var sccs = DriftEngine.stronglyConnected(List.of(edge("a", "b"), edge("b", "c"), edge("c", "a"), edge("c", "d"),
                edge("x", "y"), edge("y", "x")));

        assertThat(sccs).containsExactly(List.of("a", "b", "c"), List.of("x", "y"));
    }

    @Test
    void archlensYmlConfiguresRulesForbidsAndIgnores() {
        var config = yml.parse("""
                version: 1
                rules:
                  no-shared-database: false
                  no-cycles: { severity: low, scope: modules }
                  domain-independence: { severity: medium }
                frameworks: [org.springframework]
                forbidden:
                  - id: no-feign-in-api
                    from: "com.acme.order.api.."
                    to: "com.acme.order.domain.."
                    severity: low
                    reason: "Controllers should use application services"
                ignore:
                  - rule: domain-independence
                    to: com.acme.order.infrastructure
                """, "archlens.yml");

        var violations = DriftEngine.evaluate(graph, facts, config);

        assertThat(rule(violations, DriftConfig.NO_SHARED_DATABASE)).isEmpty();
        assertThat(rule(violations, DriftConfig.NO_CYCLES)).isEmpty(); // package cycles out of scope
        assertThat(rule(violations, DriftConfig.DOMAIN_INDEPENDENCE)).singleElement().satisfies(v -> {
            assertThat(v.to()).isEqualTo("org.springframework"); // jakarta not listed, infra ignored
            assertThat(v.severity()).isEqualTo(Severity.MEDIUM);
        });
        assertThat(violations).filteredOn(v -> v.ruleId().equals("forbidden-dependency:no-feign-in-api")).singleElement()
                .satisfies(v -> {
                    assertThat(v.from()).isEqualTo("com.acme.order.api");
                    assertThat(v.suggestedFix()).isEqualTo("Controllers should use application services");
                    assertThat(v.severity()).isEqualTo(Severity.LOW);
                });
    }

    @Test
    void configProblemsBecomeLowFindingsNotFailures() {
        var config = yml.parse("""
                version: 2
                rulez: {}
                rules:
                  no-magic: true
                  no-cycles: { severity: urgent, scope: galaxy }
                forbidden:
                  - from: "com acme"
                """, "archlens.yml");

        var problems = rule(DriftEngine.evaluate(graph, facts, config), DriftConfig.CONFIG_PROBLEM);

        assertThat(problems).allSatisfy(v -> {
            assertThat(v.severity()).isEqualTo(Severity.LOW);
            assertThat(v.evidence()).containsExactly("archlens.yml");
        });
        assertThat(problems).extracting(Violation::suggestedFix).anyMatch(m -> m.contains("Unknown key 'rulez'"))
                .anyMatch(m -> m.contains("Unsupported version '2'"))
                .anyMatch(m -> m.contains("Unknown rule 'no-magic'"))
                .anyMatch(m -> m.contains("severity must be high, medium or low"))
                .anyMatch(m -> m.contains("scope must be modules, packages or both"))
                .anyMatch(m -> m.contains("forbidden[1].from"))
                .anyMatch(m -> m.contains("forbidden[1].to is required"));
    }

    @Test
    void invalidYamlFallsBackToDefaults() {
        var config = yml.parse("rules: [unclosed", "archlens.yml");

        assertThat(config.problems()).singleElement().asString().contains("not valid YAML");
        assertThat(DriftEngine.evaluate(graph, facts, config)).anyMatch(v -> v.ruleId().equals(DriftConfig.NO_SHARED_DATABASE));
    }

    @Test
    void sharedDatabaseFallsBackToConfigFactsWhenModelHasNoDbEdges() {
        var noDbEdges = new C4Graph(graph.repo(), graph.commitSha(), graph.generatedAt(), graph.nodes(),
                graph.edges().stream().filter(e -> e.kind() != io.archlens.domain.model.C4.EdgeKind.DB).toList(), List.of(), List.of());

        var shared = rule(DriftEngine.evaluate(noDbEdges, facts, DriftConfig.defaults()), DriftConfig.NO_SHARED_DATABASE);

        assertThat(shared).singleElement().satisfies(v -> {
            assertThat(v.from()).isEqualTo("inventory-service, order-service");
            assertThat(v.to()).isEqualTo("orders-db/orders");
        });
    }

    @Test
    void layerIsDecidedByDeepestSegment() {
        var d = DriftConfig.defaults();
        assertThat(DriftEngine.layer("com.acme.domain.adapter", d)).isEqualTo(DriftConfig.Layer.ADAPTER);
        assertThat(DriftEngine.layer("com.acme.adapter.domain", d)).isEqualTo(DriftConfig.Layer.DOMAIN);
        assertThat(DriftEngine.layer("com.acme.billing", d)).isNull();
    }

    private static ImportEdge edge(String from, String to) {
        return new ImportEdge(from, to, 1, List.of("src/" + from + ".java"));
    }

    private static C4Graph emptyGraph() {
        return new C4Graph("a/b", SampleRepos.SHA, Instant.EPOCH, List.of(), List.of(), List.of(), List.of());
    }

    private static FactSheet factsWith(ImportGraph imports) {
        return new FactSheet(facts.repo(), facts.commitSha(), facts.defaultBranch(), facts.tree(), facts.languages(),
                facts.frameworks(), facts.modules(), facts.components(), facts.endpoints(), facts.outboundCalls(),
                facts.messaging(), List.of(), facts.deployables(), facts.apiSpecs(), facts.infrastructure(), imports,
                facts.warnings());
    }
}
