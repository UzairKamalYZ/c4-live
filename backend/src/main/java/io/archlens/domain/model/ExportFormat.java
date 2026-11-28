package io.archlens.domain.model;

import io.archlens.domain.DomainException;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/** Deterministic output formats of the compile stage. */
public enum ExportFormat {
    MERMAID("mermaid", "mmd", "text/plain"),
    STRUCTURIZR("structurizr", "dsl", "text/plain"),
    PLANTUML("plantuml", "puml", "text/plain"),
    MARKDOWN("md", "md", "text/markdown");

    private final String param;
    private final String extension;
    private final String mediaType;

    ExportFormat(String param, String extension, String mediaType) {
        this.param = param;
        this.extension = extension;
        this.mediaType = mediaType;
    }

    public String param() { return param; }
    public String extension() { return extension; }
    public String mediaType() { return mediaType; }

    public static ExportFormat fromParam(String value) {
        String v = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(f -> f.param.equals(v) || f.name().equalsIgnoreCase(v)).findFirst()
                .orElseThrow(() -> new DomainException("Unknown export format '" + value + "'. Supported: "
                        + Arrays.stream(values()).map(ExportFormat::param).collect(Collectors.joining(", "))));
    }
}
