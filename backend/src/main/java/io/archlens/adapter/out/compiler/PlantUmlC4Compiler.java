package io.archlens.adapter.out.compiler;

import io.archlens.application.port.out.ModelCompiler;
import io.archlens.domain.model.C4View;
import io.archlens.domain.model.ExportFormat;

import java.util.LinkedHashMap;

/**
 * C4-PlantUML. One file with one {@code @startuml} block per view (PlantUML renders each block
 * as its own diagram). Uses the C4 library bundled with PlantUML ({@code <C4/...>}), so
 * rendering needs no network access.
 */
public class PlantUmlC4Compiler implements ModelCompiler {

    @Override
    public ExportFormat format() {
        return ExportFormat.PLANTUML;
    }

    @Override
    public Compiled compile(CompileInput input) {
        var views = new LinkedHashMap<String, String>();
        var document = new StringBuilder();
        document.append("' ArchLens C4 model for ").append(input.graph().repo()).append(" @ ")
                .append(input.graph().commitSha()).append("\n' Generated deterministically from the validated graph.\n\n");
        for (C4View view : input.views()) {
            String block = render(view, input);
            views.put(view.key(), block);
            document.append(block).append('\n');
        }
        return new Compiled(document.toString(), views);
    }

    private static String render(C4View view, CompileInput input) {
        var out = new StringBuilder();
        out.append("@startuml ").append(view.key().replaceAll("[^A-Za-z0-9_-]", "_")).append('\n');
        out.append("!include <C4/").append(switch (view.kind()) {
            case CONTEXT -> "C4_Context";
            case CONTAINER -> "C4_Container";
            case COMPONENT -> "C4_Component";
        }).append(">\n");
        out.append("title ").append(Labels.macro(view.title())).append('\n');
        C4MacroRenderer.body(out, view, input.links(), "");
        out.append("SHOW_LEGEND()\n@enduml\n");
        return out.toString();
    }
}
