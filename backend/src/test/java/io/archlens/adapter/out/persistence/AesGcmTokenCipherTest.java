package io.archlens.adapter.out.persistence;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesGcmTokenCipherTest {

    private static String key(int fill) {
        byte[] k = new byte[32];
        java.util.Arrays.fill(k, (byte) fill);
        return Base64.getEncoder().encodeToString(k);
    }

    private final AesGcmTokenCipher cipher = new AesGcmTokenCipher(key(7));

    @Test
    void roundTripsWithRandomIv() {
        String a = cipher.encrypt("ghp_secret", "acme/shop");
        String b = cipher.encrypt("ghp_secret", "acme/shop");

        assertThat(a).startsWith("v1:").doesNotContain("ghp_secret").isNotEqualTo(b);
        assertThat(cipher.decrypt(a, "acme/shop")).isEqualTo("ghp_secret");
    }

    @Test
    void boundToRepositoryKeyAndIntegrityProtected() {
        String stored = cipher.encrypt("ghp_secret", "acme/shop");
        byte[] raw = Base64.getDecoder().decode(stored.substring(3));
        raw[raw.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(raw);

        assertThatThrownBy(() -> cipher.decrypt(stored, "evil/repo")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cipher.decrypt(tampered, "acme/shop")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AesGcmTokenCipher(key(8)).decrypt(stored, "acme/shop"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("ghp");
    }

    @Test
    void rejectsWeakOrMalformedKeys() {
        assertThatThrownBy(() -> new AesGcmTokenCipher(Base64.getEncoder().encodeToString(new byte[16])))
                .hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> new AesGcmTokenCipher("not base64!!")).hasMessageContaining("base64");
    }
}
