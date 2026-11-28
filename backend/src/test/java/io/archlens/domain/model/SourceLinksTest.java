package io.archlens.domain.model;

import io.archlens.domain.repo.RepoCoordinates;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceLinksTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
    private final SourceLinks links = new SourceLinks(new RepoCoordinates("acme", "shop"), SHA);

    @Test
    void permalinkPinnedToCommit() {
        assertThat(links.file("order-service/src/main/java/A.java"))
                .isEqualTo("https://github.com/acme/shop/blob/" + SHA + "/order-service/src/main/java/A.java");
        assertThat(links.file("svc/")).endsWith("/blob/" + SHA + "/svc");
        assertThat(links.commit()).isEqualTo("https://github.com/acme/shop/tree/" + SHA);
    }

    @Test
    void encodesHostileCharactersSoLinksStayOnGithub() {
        String url = links.file("docs/a b/\"><script>/../../evil.com?x#y");

        assertThat(url).startsWith("https://github.com/acme/shop/blob/" + SHA + "/")
                .doesNotContain(" ", "\"", "<", ">", "?", "#");
    }

    @Test
    void rejectsNonShaRefs() {
        assertThatThrownBy(() -> new SourceLinks(new RepoCoordinates("a", "b"), "main"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
