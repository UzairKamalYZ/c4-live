package io.archlens.domain.repo;

import io.archlens.domain.DomainException;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Identifies a repository on github.com. Only github.com is accepted, which is also
 * what keeps every link we generate pointing at github.com.
 */
public record RepoCoordinates(String owner, String name) {

    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9._-]{0,99})");
    private static final Pattern URL = Pattern.compile(
            "^(?:https?://)?(?:www\\.)?github\\.com/([^/\\s]+)/([^/\\s#?]+?)(?:\\.git)?/?(?:[#?].*)?$",
            Pattern.CASE_INSENSITIVE);

    public RepoCoordinates {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        if (!SEGMENT.matcher(owner).matches() || !SEGMENT.matcher(name).matches()) {
            throw new DomainException("Invalid GitHub owner/repository: " + owner + "/" + name);
        }
    }

    /** Parses {@code https://github.com/owner/repo[.git]} (scheme optional). */
    public static RepoCoordinates fromUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new DomainException("Repository URL is required");
        }
        var matcher = URL.matcher(url.trim());
        if (!matcher.matches()) {
            throw new DomainException("Only github.com repository URLs are supported, e.g. https://github.com/owner/repo");
        }
        return new RepoCoordinates(matcher.group(1), matcher.group(2));
    }

    /** Lower-cased key used for lookups and caching; GitHub names are case-insensitive. */
    public String key() {
        return (owner + "/" + name).toLowerCase(Locale.ROOT);
    }

    public String htmlUrl() {
        return "https://github.com/" + owner + "/" + name;
    }

    @Override
    public String toString() {
        return owner + "/" + name;
    }
}
