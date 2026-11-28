package io.archlens.domain.prompt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class SecretRedactorTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "    password: s3cr3t-value",
            "spring.datasource.password=s3cr3t-value",
            "DB_PASSWORD=s3cr3t-value",
            "  \"apiKey\": \"s3cr3t-value\",",
            "client-secret: s3cr3t-value",
            "private static final String API_TOKEN = \"s3cr3t-value\";",
            "url: https://admin:s3cr3t-value@db.example.com/x",
            "token ghp_0123456789abcdefghijklmnopqrstuvwxyz",
            "aws AKIAIOSFODNN7EXAMPLE key",
            "OPENAI=sk-proj-abcdefghijklmnopqrstuvwx"
    })
    void redactsSecrets(String line) {
        String redacted = SecretRedactor.redact(line);

        assertThat(redacted).contains(SecretRedactor.MASK)
                .doesNotContain("s3cr3t-value", "ghp_0123", "AKIAIOSFODNN7EXAMPLE", "sk-proj-abc");
    }

    @Test
    void redactsPrivateKeyBlocks() {
        String pem = "a\n-----BEGIN RSA PRIVATE KEY-----\nMIIEow\nxyz\n-----END RSA PRIVATE KEY-----\nb";

        assertThat(SecretRedactor.redact(pem)).isEqualTo("a\n" + SecretRedactor.MASK + "\nb");
    }

    @Test
    void leavesOrdinaryCodeAlone() {
        String code = """
                spring.datasource.url=jdbc:postgresql://orders-db:5432/orders
                username: shop
                public boolean reserve(String sku) { return true; }
                passwordEncoder.encode(raw);
                """;

        assertThat(SecretRedactor.redact(code)).isEqualTo(code);
    }
}
