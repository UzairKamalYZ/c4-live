package io.archlens.application.port.out;

import io.archlens.domain.drift.DriftConfig;

/** Reads a repository's archlens.yml. Never throws for bad content: problems go into the config. */
public interface DriftConfigPort {

    DriftConfig parse(String content, String path);
}
