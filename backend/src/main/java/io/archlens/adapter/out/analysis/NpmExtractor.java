package io.archlens.adapter.out.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.BuildModule;
import io.archlens.domain.facts.FactSheet.BuildTool;
import io.archlens.domain.facts.FactSheet.Dependency;
import io.archlens.domain.facts.ModuleResolver;
import io.archlens.domain.source.SourceSnapshot;

import java.util.ArrayList;
import java.util.List;

/** package.json → module, runtime + dev dependencies, workspaces. */
public class NpmExtractor implements FactExtractor {

    private final ObjectMapper json;

    public NpmExtractor(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public String name() {
        return "npm";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        for (var file : snapshot.filesNamed("package.json")) {
            String path = file.getKey();
            try {
                JsonNode root = json.readTree(file.getValue());
                var deps = new ArrayList<Dependency>();
                for (String section : List.of("dependencies", "devDependencies", "peerDependencies")) {
                    root.path(section).fields().forEachRemaining(
                            e -> deps.add(new Dependency(e.getKey(), e.getValue().asText())));
                }
                var workspaces = new ArrayList<String>();
                JsonNode ws = root.path("workspaces");
                (ws.isArray() ? ws : ws.path("packages")).forEach(n -> workspaces.add(n.asText()));
                String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
                collector.addModule(new BuildModule(
                        ModuleResolver.idOfDirectory(dir),
                        root.path("name").asText(dir.isEmpty() ? "root" : dir),
                        BuildTool.NPM,
                        root.path("private").asBoolean(false) ? "private" : "package",
                        workspaces,
                        deps,
                        List.of(path)));
            } catch (Exception e) {
                collector.warn("Could not parse " + path + ": " + e.getClass().getSimpleName());
            }
        }
    }
}
