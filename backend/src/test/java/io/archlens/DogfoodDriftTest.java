package io.archlens;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.adapter.out.analysis.ArchlensYmlParser;
import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.application.service.StaticAnalysisService;
import io.archlens.domain.drift.DriftEngine;
import io.archlens.domain.model.C4.Violation;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.FileSelector;
import io.archlens.domain.source.IngestLimits;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.domain.source.TreeEntry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ArchLens analyses its own source with its own archlens.yml: static analysis + drift, no LLM. */
class DogfoodDriftTest {

    static final Path ROOT = Path.of("..").toAbsolutePath().normalize();

    @Test
    void ownArchlensYmlIsValid() throws IOException {
        var config = new ArchlensYmlParser().parse(Files.readString(ROOT.resolve("archlens.yml")), "archlens.yml");

        assertThat(config.problems()).isEmpty();
        assertThat(config.forbidden()).hasSize(3);
    }

    @Test
    void archlensHasNoArchitectureDrift() throws IOException {
        List<TreeEntry> tree;
        try (var walk = Files.walk(ROOT.resolve("backend/src/main"))) {
            tree = walk.filter(Files::isRegularFile)
                    .map(p -> new TreeEntry(ROOT.relativize(p).toString().replace('\\', '/'), p.toFile().length()))
                    .sorted(java.util.Comparator.comparing(TreeEntry::path)).toList();
        }
        tree = new java.util.ArrayList<>(tree);
        tree.add(new TreeEntry("backend/pom.xml", Files.size(ROOT.resolve("backend/pom.xml"))));
        tree.add(new TreeEntry("archlens.yml", Files.size(ROOT.resolve("archlens.yml"))));
        var selection = FileSelector.select(tree, new IngestLimits(5_000, 500_000, 50_000_000, 0));
        var files = new LinkedHashMap<String, String>();
        for (String p : selection.selected()) files.put(p, Files.readString(ROOT.resolve(p)));
        var snapshot = new SourceSnapshot(new RepoCoordinates("archlens", "archlens"), "main", "0".repeat(40), tree, false,
                files, selection.skipped());
        var facts = new StaticAnalysisService(DefaultExtractors.all(new ObjectMapper())).analyze(snapshot);
        var config = new ArchlensYmlParser().parse(files.get("archlens.yml"), "archlens.yml");
        var noModel = new C4Graph("archlens/archlens", "0".repeat(40), Instant.EPOCH, List.of(), List.of(), List.of(), List.of());

        List<Violation> violations = DriftEngine.evaluate(noModel, facts, config);

        assertThat(facts.importGraph().packages()).hasSizeGreaterThan(20); // it really analysed our code
        assertThat(violations).as("drift in ArchLens itself").isEmpty();
    }
}
