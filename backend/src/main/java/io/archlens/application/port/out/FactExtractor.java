package io.archlens.application.port.out;

import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.source.SourceSnapshot;

/**
 * One deterministic static analyzer (build files, Java sources, compose, …). Implementations
 * live in {@code adapter.out.analysis} because they depend on parsing libraries.
 * An extractor must only cite paths that exist in the snapshot tree.
 */
public interface FactExtractor {

    String name();

    void extract(SourceSnapshot snapshot, FactCollector collector);
}
