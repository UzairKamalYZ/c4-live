package io.archlens.adapter.out.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.FactExtractor;

import java.util.List;

/** The full set of built-in static analyzers. */
public final class DefaultExtractors {

    private DefaultExtractors() {
    }

    public static List<FactExtractor> all(ObjectMapper json) {
        return List.of(
                new MavenExtractor(), new GradleExtractor(), new NpmExtractor(json), new GoModExtractor(),
                new JavaSourceExtractor(), new SpringConfigExtractor(), new ContainerExtractor(),
                new KubernetesExtractor(), new OpenApiExtractor(), new IacExtractor());
    }
}
