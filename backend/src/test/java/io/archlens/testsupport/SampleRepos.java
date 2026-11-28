package io.archlens.testsupport;

import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.FileSelector;
import io.archlens.domain.source.IngestLimits;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.domain.source.TreeEntry;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Stream;

/** Loads fixture repositories from {@code src/test/resources/sample-repos/<name>}. */
public final class SampleRepos {

    public static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private SampleRepos() {
    }

    public static Path dir(String name) {
        return Path.of("src/test/resources/sample-repos", name).toAbsolutePath();
    }

    public static List<TreeEntry> tree(String name) {
        Path root = dir(name);
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .sorted()
                    .map(p -> new TreeEntry(root.relativize(p).toString().replace('\\', '/'), size(p)))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Same selection logic as real ingest, contents read from disk. */
    public static SourceSnapshot snapshot(String name, IngestLimits limits) {
        var tree = tree(name);
        var selection = FileSelector.select(tree, limits);
        var files = new LinkedHashMap<String, String>();
        for (String path : selection.selected()) {
            try {
                files.put(path, Files.readString(dir(name).resolve(path)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return new SourceSnapshot(new RepoCoordinates("acme", name), "main", SHA, tree, false, files, selection.skipped());
    }

    public static SourceSnapshot snapshot(String name) {
        return snapshot(name, IngestLimits.defaults());
    }

    private static long size(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
