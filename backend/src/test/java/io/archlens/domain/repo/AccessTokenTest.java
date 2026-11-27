package io.archlens.domain.repo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AccessTokenTest {

    @Test
    void neverExposesValueInToString() {
        var token = AccessToken.of("ghp_supersecret");

        assertThat(token.toString()).doesNotContain("supersecret").contains("****");
        assertThat(token.reveal()).contains("ghp_supersecret");
    }

    @Test
    void blankMeansNone() {
        assertThat(AccessToken.of("  ").isPresent()).isFalse();
        assertThat(AccessToken.of(null).reveal()).isEmpty();
    }
}
