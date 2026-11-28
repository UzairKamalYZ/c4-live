package io.archlens.domain.facts;

import io.archlens.domain.source.FileSelector;
import io.archlens.domain.source.TreeEntry;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Maps any path to the module that owns it: the nearest ancestor directory containing a
 * build file. Module ids are directories ("." for the root).
 */
public final class ModuleResolver {

    public static final String ROOT = ".";
    private static final Set<String> BUILD_FILES = Set.of(
            "pom.xml", "build.gradle", "build.gradle.kts", "package.json", "go.mod");

    /** Longest first, so the first prefix match is the nearest module. */
    private final List<String> moduleDirs;

    public ModuleResolver(List<TreeEntry> tree) {
        this.moduleDirs = tree.stream()
                .filter(e -> BUILD_FILES.contains(e.fileName()) && !FileSelector.isExcluded(e.path()))
                .map(TreeEntry::directory)
                .distinct()
                .sorted(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()))
                .toList();
    }

    public String moduleOf(String path) {
        for (String dir : moduleDirs) {
            if (dir.isEmpty()) return ROOT;
            if (path.startsWith(dir + "/")) return dir;
        }
        return ROOT;
    }

    public static String idOfDirectory(String directory) {
        return directory.isEmpty() ? ROOT : directory;
    }

    public List<String> moduleIds() {
        return moduleDirs.stream().map(ModuleResolver::idOfDirectory).sorted().toList();
    }
}
