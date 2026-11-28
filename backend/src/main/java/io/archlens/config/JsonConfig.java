package io.archlens.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import io.archlens.domain.model.WireValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

/** Keeps Jackson annotations out of the domain: wire names for enums are applied here. */
@Configuration(proxyBeanMethods = false)
class JsonConfig {

    @Bean
    Module archlensDomainModule() {
        return domainModule();
    }

    static SimpleModule domainModule() {
        var module = new SimpleModule("archlens-domain");
        module.addSerializer(WireValue.class, new JsonSerializer<>() {
            @Override
            public void serialize(WireValue value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
                gen.writeString(value.wire());
            }
        });
        return module;
    }
}
