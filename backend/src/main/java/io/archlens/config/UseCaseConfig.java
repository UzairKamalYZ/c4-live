package io.archlens.config;

import io.archlens.adapter.out.persistence.InMemoryAnalysisRepository;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.application.service.AnalysisService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Composition root: application services are framework-free classes and get wired here.
 */
@Configuration(proxyBeanMethods = false)
class UseCaseConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    AnalysisRepositoryPort analysisRepository() {
        return new InMemoryAnalysisRepository();
    }

    @Bean
    AnalysisService analysisService(AnalysisRepositoryPort analyses, Clock clock) {
        return new AnalysisService(analyses, clock);
    }
}
