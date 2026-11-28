package io.archlens.adapter.out.analysis;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.BuildModule;
import io.archlens.domain.facts.FactSheet.BuildTool;
import io.archlens.domain.facts.FactSheet.Dependency;
import io.archlens.domain.facts.ModuleResolver;
import io.archlens.domain.source.SourceSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** go.mod → module path and required modules. */
public class GoModExtractor implements FactExtractor {

    private static final Pattern MODULE = Pattern.compile("(?m)^module\\s+(\\S+)");
    private static final Pattern REQUIRE_LINE = Pattern.compile("(?m)^\\s*(?:require\\s+)?([\\w.-]+\\.[\\w./-]+)\\s+(v[\\w.+-]+)");

    @Override
    public String name() {
        return "go";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        for (var file : snapshot.filesNamed("go.mod")) {
            String path = file.getKey();
            String content = file.getValue();
            var module = MODULE.matcher(content);
            var deps = new ArrayList<Dependency>();
            var req = REQUIRE_LINE.matcher(content);
            while (req.find()) deps.add(new Dependency(req.group(1), req.group(2)));
            String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
            collector.addModule(new BuildModule(
                    ModuleResolver.idOfDirectory(dir),
                    module.find() ? module.group(1) : dir,
                    BuildTool.GO,
                    "module",
                    List.of(),
                    deps,
                    List.of(path)));
        }
    }
}
