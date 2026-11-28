package io.archlens.domain.facts;

import io.archlens.domain.facts.FactSheet.LanguageStat;
import io.archlens.domain.source.FileSelector;
import io.archlens.domain.source.TreeEntry;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Language breakdown by file extension over the whole tree (no content needed). */
public final class LanguageDetector {

    private static final Map<String, String> BY_EXTENSION = Map.ofEntries(
            Map.entry("java", "Java"), Map.entry("kt", "Kotlin"), Map.entry("kts", "Kotlin"),
            Map.entry("scala", "Scala"), Map.entry("groovy", "Groovy"),
            Map.entry("ts", "TypeScript"), Map.entry("tsx", "TypeScript"),
            Map.entry("js", "JavaScript"), Map.entry("jsx", "JavaScript"), Map.entry("mjs", "JavaScript"),
            Map.entry("go", "Go"), Map.entry("py", "Python"), Map.entry("rb", "Ruby"), Map.entry("rs", "Rust"),
            Map.entry("cs", "C#"), Map.entry("php", "PHP"), Map.entry("swift", "Swift"),
            Map.entry("c", "C"), Map.entry("h", "C"), Map.entry("cpp", "C++"), Map.entry("hpp", "C++"),
            Map.entry("sql", "SQL"), Map.entry("tf", "HCL"), Map.entry("sh", "Shell"),
            Map.entry("vue", "Vue"), Map.entry("svelte", "Svelte"), Map.entry("dart", "Dart"),
            Map.entry("ex", "Elixir"), Map.entry("exs", "Elixir"), Map.entry("proto", "Protocol Buffers"));

    private LanguageDetector() {
    }

    public static List<LanguageStat> detect(List<TreeEntry> tree) {
        record Acc(int files, long bytes) {
        }
        var acc = new HashMap<String, Acc>();
        for (var entry : tree) {
            if (FileSelector.isExcluded(entry.path())) continue;
            String name = entry.fileName();
            int dot = name.lastIndexOf('.');
            if (dot <= 0) continue;
            String language = BY_EXTENSION.get(name.substring(dot + 1).toLowerCase(Locale.ROOT));
            if (language == null) continue;
            acc.merge(language, new Acc(1, entry.size()), (a, b) -> new Acc(a.files() + b.files(), a.bytes() + b.bytes()));
        }
        return acc.entrySet().stream()
                .map(e -> new LanguageStat(e.getKey(), e.getValue().files(), e.getValue().bytes()))
                .sorted(Comparator.comparingLong(LanguageStat::bytes).reversed().thenComparing(LanguageStat::language))
                .toList();
    }
}
