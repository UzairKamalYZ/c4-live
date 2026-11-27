package io.archlens.domain.analysis;

import io.archlens.domain.DomainException;

import java.util.Objects;
import java.util.UUID;

public record AnalysisId(UUID value) {

    public AnalysisId {
        Objects.requireNonNull(value, "value");
    }

    public static AnalysisId newId() {
        return new AnalysisId(UUID.randomUUID());
    }

    public static AnalysisId parse(String raw) {
        try {
            return new AnalysisId(UUID.fromString(raw));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new DomainException("Invalid analysis id: " + raw);
        }
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
