package io.archlens.domain.drift;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PackagePatternTest {

    @ParameterizedTest
    @CsvSource({
            "com.acme.order..,      com.acme.order,                 true",
            "com.acme.order..,      com.acme.order.domain.model,    true",
            "com.acme.order..,      com.acme.orders,                false",
            "..domain..,            com.acme.order.domain,          true",
            "..domain..,            domain.x,                       true",
            "..domain..,            com.acme.domainx,               false",
            "org.springframework.., org.springframework.stereotype, true",
            "com.*.web,             com.acme.web,                   true",
            "com.*.web,             com.acme.x.web,                 false",
            "com..web,              com.acme.x.web,                 true",
            "*,                     anything.at.all,                true",
            "com.acme.order,        com.acme.order,                 true",
            "com.acme.order,        com.acme.order.domain,          false"
    })
    void matches(String pattern, String value, boolean expected) {
        assertThat(new PackagePattern(pattern).matches(value)).isEqualTo(expected);
    }

    @Test
    void rejectsGarbage() {
        assertThatThrownBy(() -> new PackagePattern("com acme")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PackagePattern("(.*)")).isInstanceOf(IllegalArgumentException.class);
    }
}
