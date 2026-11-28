package io.archlens.domain.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Everything the compile stage produced for one model.
 *
 * @param views     the C4 views (keys and titles), in display order
 * @param documents one complete document per format
 * @param mermaid   Mermaid source per view key (a Mermaid file holds a single diagram)
 */
public record ModelArtifacts(List<ViewInfo> views, Map<ExportFormat, String> documents, Map<String, String> mermaid) {

    public record ViewInfo(String key, C4View.Kind kind, String title) {
    }

    public ModelArtifacts {
        views = List.copyOf(views);
        documents = Map.copyOf(documents);
        mermaid = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(mermaid));
    }

    public Optional<String> document(ExportFormat format) {
        return Optional.ofNullable(documents.get(format));
    }

    public Optional<String> mermaidView(String key) {
        return Optional.ofNullable(mermaid.get(key));
    }
}
