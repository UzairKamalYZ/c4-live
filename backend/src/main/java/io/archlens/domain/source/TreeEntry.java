package io.archlens.domain.source;

import java.util.Objects;

/** A file (blob) in the repository tree at a given commit. Directories are not listed. */
public record TreeEntry(String path, long size) {

    public TreeEntry {
        Objects.requireNonNull(path, "path");
        if (path.isBlank() || path.startsWith("/")) {
            throw new IllegalArgumentException("Tree paths are repo-relative: " + path);
        }
    }

    public String fileName() {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    /** Directory part without trailing slash; empty string for files at the root. */
    public String directory() {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }
}
