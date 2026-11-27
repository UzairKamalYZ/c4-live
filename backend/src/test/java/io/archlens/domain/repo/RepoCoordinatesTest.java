package io.archlens.domain.repo;

import io.archlens.domain.DomainException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RepoCoordinatesTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "https://github.com/spring-projects/spring-petclinic",
            "https://github.com/spring-projects/spring-petclinic/",
            "https://github.com/spring-projects/spring-petclinic.git",
            "http://www.github.com/spring-projects/spring-petclinic",
            "github.com/spring-projects/spring-petclinic",
            "  https://GitHub.com/spring-projects/spring-petclinic#readme  "
    })
    void parsesSupportedUrlForms(String url) {
        var repo = RepoCoordinates.fromUrl(url);

        assertThat(repo.owner()).isEqualTo("spring-projects");
        assertThat(repo.name()).isEqualTo("spring-petclinic");
        assertThat(repo.htmlUrl()).isEqualTo("https://github.com/spring-projects/spring-petclinic");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://gitlab.com/a/b",
            "https://github.com/onlyowner",
            "https://github.com/a/b/tree/main",
            "https://evil.com/github.com/a/b",
            "https://github.com.evil.com/a/b",
            "javascript:alert(1)//github.com/a/b",
            "https://github.com/../etc"
    })
    void rejectsNonGithubOrMalformedUrls(String url) {
        assertThatThrownBy(() -> RepoCoordinates.fromUrl(url)).isInstanceOf(DomainException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsBlank(String url) {
        assertThatThrownBy(() -> RepoCoordinates.fromUrl(url)).isInstanceOf(DomainException.class);
    }

    @Test
    void keyIsCaseInsensitive() {
        assertThat(new RepoCoordinates("Foo", "Bar").key()).isEqualTo(new RepoCoordinates("foo", "bar").key());
    }
}
