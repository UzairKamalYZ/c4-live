package io.archlens.domain.facts;

import io.archlens.domain.facts.FactSheet.LanguageStat;
import io.archlens.domain.source.TreeEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LanguageDetectorTest {

    @Test
    void aggregatesByExtensionSortedByBytes() {
        var stats = LanguageDetector.detect(List.of(
                new TreeEntry("a/A.java", 300),
                new TreeEntry("a/B.java", 200),
                new TreeEntry("web/app.tsx", 900),
                new TreeEntry("node_modules/x/index.js", 99_999),
                new TreeEntry("Makefile", 10),
                new TreeEntry(".gitignore", 10)));

        assertThat(stats).containsExactly(
                new LanguageStat("TypeScript", 1, 900),
                new LanguageStat("Java", 2, 500));
    }
}
