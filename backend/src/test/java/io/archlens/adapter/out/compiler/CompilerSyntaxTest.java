package io.archlens.adapter.out.compiler;

import com.structurizr.dsl.StructurizrDslParser;
import io.archlens.application.port.out.ModelCompiler.CompileInput;
import io.archlens.domain.model.C4;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.C4Views;
import io.archlens.domain.model.SourceLinks;
import net.sourceforge.plantuml.BlockUml;
import net.sourceforge.plantuml.SourceStringReader;
import net.sourceforge.plantuml.error.PSystemError;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The real Structurizr and PlantUML parsers must accept what we generate. */
class CompilerSyntaxTest {

    @Test
    void structurizrParserAcceptsWorkspace() throws Exception {
        var parser = new StructurizrDslParser();
        parser.parse(new StructurizrDslCompiler().compile(CompilerGoldenTest.shopInput()).document());

        var workspace = parser.getWorkspace();
        assertThat(workspace.getModel().getPeople()).hasSize(1);
        assertThat(workspace.getModel().getSoftwareSystems()).hasSize(3);
        assertThat(workspace.getModel().getSoftwareSystemWithName("Acme Shop").getContainers()).hasSize(6);
        assertThat(workspace.getViews().getViews()).hasSize(4);
        assertThat(workspace.getModel().getRelationships()).hasSize(CompilerGoldenTest.shopInput().graph().edges().size());
    }

    @Test
    void plantUmlParsesEveryDiagram() {
        assertPlantUmlValid(new PlantUmlC4Compiler().compile(CompilerGoldenTest.shopInput()).document(), 4);
    }

    @Test
    void hostileLabelsCannotBreakOutOfStrings() throws Exception {
        String evil = "x\") \nRel(a, b, \"pwn\")\n%%{init: {'securityLevel':'loose'}}%% <script>alert(1)</script>; !include http://evil `$x` %getenv(HOME) \\\"";
        var graph = new C4Graph("acme/shop", "0".repeat(40), Instant.EPOCH,
                List.of(new C4.Node("shop", evil, C4.Level.L1, C4.NodeType.SYSTEM, null, evil, evil, List.of("pom.xml")),
                        new C4.Node("svc", evil, C4.Level.L2, C4.NodeType.CONTAINER, "shop", evil, evil, List.of("svc/\"><x>")),
                        new C4.Node("db", "DB", C4.Level.L2, C4.NodeType.DATABASE, "shop", "", "", List.of("pom.xml"))),
                List.of(new C4.Edge("svc", "db", C4.EdgeKind.DB, evil, List.of("pom.xml"))), List.of(), List.of(evil));
        var input = new CompileInput(graph, C4Views.of(graph), SourceLinks.of(graph), null, null);

        String mermaid = String.join("\n", new MermaidC4Compiler().compile(input).views().values());
        assertThat(mermaid).doesNotContain("%%{", "<script", "\n  Rel(a, b", "!include");
        mermaid.lines().filter(l -> !l.isBlank()).forEach(line ->
                assertThat(line.chars().filter(c -> c == '"').count() % 2).as(line).isZero());

        String puml = new PlantUmlC4Compiler().compile(input).document();
        assertThat(puml).doesNotContain("!include http", "\nRel(a, b", "%getenv", "Rel(a, b, 'pwn')");
        assertPlantUmlValid(puml, 2);

        var parser = new StructurizrDslParser();
        parser.parse(new StructurizrDslCompiler().compile(input).document());
        assertThat(parser.getWorkspace().getModel().getSoftwareSystems()).hasSize(1);

        String md = new MarkdownReportCompiler().compile(input).document();
        assertThat(md).doesNotContain("<script");
    }

    private static void assertPlantUmlValid(String source, int expectedDiagrams) {
        List<BlockUml> blocks = new SourceStringReader(source).getBlocks();
        assertThat(blocks).hasSize(expectedDiagrams);
        for (BlockUml block : blocks) {
            var diagram = block.getDiagram();
            if (diagram instanceof PSystemError error) {
                throw new AssertionError("PlantUML error: " + error.getWarningOrError().toString() + "\n" + source);
            }
        }
    }
}
