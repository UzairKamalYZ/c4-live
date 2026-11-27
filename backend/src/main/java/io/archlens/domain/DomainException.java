package io.archlens.domain;

/** Base type for violations of domain invariants. Mapped to HTTP 4xx by the web adapter. */
public class DomainException extends RuntimeException {

    public DomainException(String message) {
        super(message);
    }
}
