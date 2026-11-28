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

/**
 * build.gradle(.kts) → module + dependencies, settings.gradle → submodules. Regex based:
 * Gradle scripts are programs, so only literal coordinates are recognised.
 */
public class GradleExtractor implements FactExtractor {

    private static final Pattern DEPENDENCY = Pattern.compile(
            "\\b(?:implementation|api|compileOnly|runtimeOnly|kapt|annotationProcessor)\\s*\\(?\\s*['\"]([\\w.-]+):([\\w.-]+)(?::([\\w.${}-]+))?['\"]");
    private static final Pattern INCLUDE = Pattern.compile("include\\s*\\(?([^)\\n]+)\\)?");
    private static final Pattern QUOTED = Pattern.compile("['\"]:?([\\w:.-]+)['\"]");
    private static final Pattern SPRING_BOOT_PLUGIN = Pattern.compile(
            "id\\s*\\(?\\s*['\"]org\\.springframework\\.boot['\"]\\s*\\)?\\s*version\\s*['\"]([\\w.-]+)['\"]");
    private static final Pattern ROOT_NAME = Pattern.compile("rootProject\\.name\\s*=\\s*['\"]([^'\"]+)['\"]");

    @Override
    public String name() {
        return "gradle";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        for (String buildFile : List.of("build.gradle", "build.gradle.kts")) {
            for (var file : snapshot.filesNamed(buildFile)) {
                String path = file.getKey();
                String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
                String settingsPath = (dir.isEmpty() ? "" : dir + "/") + "settings.gradle" + (buildFile.endsWith(".kts") ? ".kts" : "");
                String settings = snapshot.content(settingsPath).orElse("");
                var evidence = new ArrayList<>(List.of(path));
                if (!settings.isEmpty()) evidence.add(settingsPath);
                collector.addModule(new BuildModule(
                        ModuleResolver.idOfDirectory(dir),
                        rootName(settings, dir),
                        BuildTool.GRADLE,
                        "jar",
                        includes(settings),
                        dependencies(file.getValue()),
                        evidence));
            }
        }
    }

    static List<Dependency> dependencies(String script) {
        var deps = new ArrayList<Dependency>();
        var boot = SPRING_BOOT_PLUGIN.matcher(script);
        if (boot.find()) deps.add(new Dependency("org.springframework.boot:spring-boot-gradle-plugin", boot.group(1)));
        var m = DEPENDENCY.matcher(script);
        while (m.find()) deps.add(new Dependency(m.group(1) + ":" + m.group(2), m.group(3)));
        return deps;
    }

    static List<String> includes(String settings) {
        var out = new ArrayList<String>();
        var m = INCLUDE.matcher(settings);
        while (m.find()) {
            var q = QUOTED.matcher(m.group(1));
            while (q.find()) out.add(q.group(1).replace(':', '/'));
        }
        return out;
    }

    private static String rootName(String settings, String dir) {
        var m = ROOT_NAME.matcher(settings);
        if (m.find()) return m.group(1);
        return dir.isEmpty() ? "root" : dir.substring(dir.lastIndexOf('/') + 1);
    }
}
