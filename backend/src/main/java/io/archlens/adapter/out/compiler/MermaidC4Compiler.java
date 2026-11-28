package io.archlens.adapter.out.compiler;

import io.archlens.application.port.out.DiffDiagramPort;
import io.archlens.application.port.out.ModelCompiler;
import io.archlens.domain.diff.DiffGraph;
import io.archlens.domain.diff.GraphDiff.ChangeType;
import io.archlens.domain.model.C4;
import io.archlens.domain.model.C4View;
import io.archlens.domain.model.ExportFormat;
import io.archlens.domain.model.SourceLinks;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mermaid C4 diagrams (C4Context / C4Container / C4Component), one per view. Elements link to
 * their first evidence file on GitHub via {@code $link}. The "document" is the first containers
 * view (or the context view if the model has no containers).
 */
public class MermaidC4Compiler implements ModelCompiler, DiffDiagramPort {

    static final String ADDED = "#16a34a";
    static final String REMOVED = "#dc2626";
    static final String CHANGED = "#d97706";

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

    /**
     * Visual diff: the union of both snapshots, styled green (added), red (removed) and amber
     * (changed). A lifted relationship is coloured only if every underlying change agrees.
     */
    @Override
    public Map<String, String> render(DiffGraph diff, List<C4View> views, SourceLinks links) {
        var parents = new HashMap<String, String>();
        diff.union().nodes().forEach(n -> parents.put(n.id(), n.parent()));
        var out = new LinkedHashMap<String, String>();
        for (C4View view : views) {
            var text = new StringBuilder(render(view, links));
            var shown = new java.util.LinkedHashSet<String>();
            if (view.boundary() != null) shown.add(view.boundary().id());
            view.inside().forEach(n -> shown.add(n.id()));
            view.outside().forEach(n -> shown.add(n.id()));
            for (String id : shown) {
                ChangeType status = diff.nodeStatus().get(id);
                if (status != null) {
                    String color = color(status);
                    text.append("  UpdateElementStyle(").append(Labels.alias(id)).append(", $bgColor=\"").append(color)
                            .append("\", $borderColor=\"").append(color).append("\")\n");
                }
            }
            for (C4.Edge e : view.edges()) {
                ChangeType status = liftedStatus(e, diff, parents);
                if (status != null) {
                    String color = color(status);
                    text.append("  UpdateRelStyle(").append(Labels.alias(e.from())).append(", ").append(Labels.alias(e.to()))
                            .append(", $textColor=\"").append(color).append("\", $lineColor=\"").append(color).append("\")\n");
                }
            }
            out.put(view.key(), text.toString());
        }
        return out;
    }

    private static ChangeType liftedStatus(C4.Edge viewEdge, DiffGraph diff, Map<String, String> parents) {
        ChangeType found = null;
        boolean unchangedMatch = false;
        for (C4.Edge e : diff.union().edges()) {
            if (!liftsTo(e.from(), viewEdge.from(), parents) || !liftsTo(e.to(), viewEdge.to(), parents)) continue;
            ChangeType s = diff.edgeStatus().get(DiffGraph.edgeKey(e.from(), e.to()));
            if (s == null) {
                unchangedMatch = true;
            } else if (found == null) {
                found = s;
            } else if (found != s) {
                return null;
            }
        }
        return unchangedMatch ? null : found;
    }

    private static boolean liftsTo(String id, String target, Map<String, String> parents) {
        for (String cur = id; cur != null; cur = parents.get(cur)) {
            if (cur.equals(target)) return true;
        }
        return false;
    }

    private static String color(ChangeType status) {
        return switch (status) {
            case ADDED -> ADDED;
            case REMOVED -> REMOVED;
            case CHANGED -> CHANGED;
        };
    }
}
