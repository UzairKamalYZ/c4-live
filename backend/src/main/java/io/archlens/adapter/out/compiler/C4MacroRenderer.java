package io.archlens.adapter.out.compiler;

import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4View;
import io.archlens.domain.model.SourceLinks;

import java.util.Set;

/**
 * Mermaid C4 and C4-PlantUML share the same macro vocabulary (Person, System_Ext, Container,
 * ContainerDb, System_Boundary, Rel, …). This renders a view's body in that vocabulary;
 * the format-specific compilers add header and footer.
 */
final class C4MacroRenderer {

    private C4MacroRenderer() {
    }

    static void body(StringBuilder out, C4View view, SourceLinks links, String indent) {
        Set<String> drawn = new java.util.HashSet<>();
        for (Node n : view.outside()) {
            element(out, n, links, indent);
            drawn.add(n.id());
        }
        if (view.boundary() != null) {
            String macro = view.kind() == C4View.Kind.COMPONENT ? "Container_Boundary" : "System_Boundary";
            out.append(indent).append(macro).append('(').append(Labels.alias(view.boundary().id())).append(", \"")
                    .append(Labels.macro(view.boundary().name())).append("\") {\n");
            for (Node n : view.inside()) element(out, n, links, indent + "  ");
            out.append(indent).append("}\n");
        } else {
            for (Node n : view.inside()) {
                if (drawn.add(n.id())) element(out, n, links, indent);
            }
        }
        for (Edge e : view.edges()) {
            out.append(indent).append("Rel(").append(Labels.alias(e.from())).append(", ").append(Labels.alias(e.to()))
                    .append(", \"").append(Labels.macro(e.label().isEmpty() ? e.kind().wire() : e.label()))
                    .append("\", \"").append(e.kind().wire()).append("\")\n");
        }
    }

    static void element(StringBuilder out, Node n, SourceLinks links, String indent) {
        String alias = Labels.alias(n.id());
        String name = Labels.macro(n.name());
        String tech = Labels.macro(n.tech());
        String desc = Labels.macro(n.description());
        String link = n.paths().isEmpty() ? null : links.file(n.paths().getFirst());
        String macro = switch (n.type()) {
            case PERSON -> "Person";
            case SYSTEM -> "System";
            case EXTERNAL_SYSTEM -> "System_Ext";
            case CONTAINER -> "Container";
            case DATABASE -> "ContainerDb";
            case QUEUE -> "ContainerQueue";
            case COMPONENT -> "Component";
        };
        out.append(indent).append(macro).append('(').append(alias).append(", \"").append(name).append('"');
        boolean hasTech = switch (n.type()) {
            case CONTAINER, DATABASE, QUEUE, COMPONENT -> true;
            default -> false;
        };
        if (hasTech) out.append(", \"").append(tech).append('"');
        out.append(", \"").append(desc).append('"');
        if (link != null) out.append(", $link=\"").append(link).append('"');
        out.append(")\n");
    }
}
