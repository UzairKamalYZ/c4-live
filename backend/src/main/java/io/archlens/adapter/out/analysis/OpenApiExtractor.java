package io.archlens.adapter.out.analysis;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.ApiSpec;
import io.archlens.domain.source.SourceSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** OpenAPI 3 / Swagger 2 documents (YAML or JSON) → title, version and operations. */
public class OpenApiExtractor implements FactExtractor {

    private static final Set<String> VERBS = Set.of("get", "post", "put", "delete", "patch", "head", "options");
    private static final int MAX_OPERATIONS = 100;

    @Override
    public String name() {
        return "openapi";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        snapshot.files().forEach((path, content) -> {
            String lower = path.toLowerCase(Locale.ROOT);
            if (!(lower.endsWith(".yaml") || lower.endsWith(".yml") || lower.endsWith(".json"))) return;
            if (!(content.contains("openapi") || content.contains("swagger")) || !content.contains("paths")) return;
            try {
                for (var doc : Yamls.loadMaps(content)) {
                    String spec = Yamls.str(doc.containsKey("openapi") ? doc.get("openapi") : doc.get("swagger"));
                    if (spec == null || !doc.containsKey("paths")) continue;
                    var operations = new ArrayList<String>();
                    Yamls.asMap(doc.get("paths")).forEach((p, ops) -> Yamls.asMap(ops).keySet().stream()
                            .filter(VERBS::contains).sorted()
                            .forEach(v -> operations.add(v.toUpperCase(Locale.ROOT) + " " + p)));
                    collector.addApiSpec(new ApiSpec(
                            Yamls.str(Yamls.at(doc, "info", "title")),
                            Yamls.str(Yamls.at(doc, "info", "version")),
                            spec,
                            operations.stream().limit(MAX_OPERATIONS).toList(),
                            collector.moduleOf(path),
                            List.of(path)));
                }
            } catch (Exception e) {
                collector.warn("Could not parse " + path + ": " + e.getClass().getSimpleName());
            }
        });
    }
}
