package io.archlens.domain.repo;

import java.util.Optional;

/**
 * A GitHub access token supplied by the user. The raw value is only reachable through
 * {@link #reveal()}; {@link #toString()} is masked so it can never leak into logs.
 */
public final class AccessToken {

    private static final AccessToken NONE = new AccessToken(null);

    private final String value;

    private AccessToken(String value) {
        this.value = value;
    }

    public static AccessToken of(String value) {
        return value == null || value.isBlank() ? NONE : new AccessToken(value.strip());
    }

    public static AccessToken none() {
        return NONE;
    }

    public boolean isPresent() {
        return value != null;
    }

    /** Only outbound adapters that talk to GitHub (or the encryption adapter) should call this. */
    public Optional<String> reveal() {
        return Optional.ofNullable(value);
    }

    @Override
    public String toString() {
        return isPresent() ? "AccessToken[****]" : "AccessToken[none]";
    }
}
