package io.archlens.adapter.out.compiler;

import io.archlens.application.port.out.ModelCompiler;
import io.archlens.domain.model.C4View;
import io.archlens.domain.model.ExportFormat;
import io.archlens.domain.model.SourceLinks;

import java.util.LinkedHashMap;

/**
 * Mermaid C4 diagrams (C4Context / C4Container / C4Component), one per view. Elements link to
 * their first evidence file on GitHub via {@code $link}. The "document" is the first containers
 * view (or the context view if the model has no containers).
 */
public class MermaidC4Compiler implements ModelCompiler {

    @Override
    public ExportFormat format() {
        return ExportFormat.MERMAID;
    }

    @Override
    public Compiled compile(CompileInput input) {
        var views = new LinkedHashMap<String, String>();
        for (C4View view : input.views()) views.put(view.key(), render(view, input.links()));
        String document = input.views().stream().filter(v -> v.kind() == C4View.Kind.CONTAINER).findFirst()
                .or(() -> input.views().stream().findFirst())
                .map(v -> views.get(v.key())).orElse("");
        return new Compiled(document, views);
    }

    static String render(C4View view, SourceLinks links) {
        var out = new StringBuilder();
        out.append(switch (view.kind()) {
            case CONTEXT -> "C4Context";
            case CONTAINER -> "C4Container";
            case COMPONENT -> "C4Component";
        }).append('\n');
        out.append("  title ").append(Labels.macro(view.title())).append('\n');
        C4MacroRenderer.body(out, view, links, "  ");
        out.append("  UpdateLayoutConfig($c4ShapeInRow=\"4\", $c4BoundaryInRow=\"1\")\n");
        return out.toString();
    }
}
