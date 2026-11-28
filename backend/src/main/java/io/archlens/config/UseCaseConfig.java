package io.archlens.config;

import io.archlens.adapter.out.persistence.InMemoryAnalysisRepository;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.application.service.AnalysisPipeline;
import io.archlens.application.service.AnalysisService;
import io.archlens.application.service.FactSheetService;
import io.archlens.application.service.ModelGenerationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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

    /** Bounded: each analysis may run a local LLM CLI, which is CPU/memory heavy. */
    @Bean(destroyMethod = "shutdownNow")
    ExecutorService analysisExecutor(@Value("${archlens.analysis.max-concurrent:2}") int maxConcurrent) {
        return Executors.newFixedThreadPool(maxConcurrent, Thread.ofVirtual().name("analysis-", 0).factory());
    }

    @Bean
    AnalysisPipeline analysisPipeline(AnalysisRepositoryPort analyses, FactSheetService facts,
                                      ModelGenerationService modeling, Clock clock) {
        return new AnalysisPipeline(analyses, facts, modeling, clock);
    }

    @Bean
    AnalysisService analysisService(AnalysisRepositoryPort analyses, Clock clock, ExecutorService analysisExecutor,
                                    AnalysisPipeline pipeline) {
        return new AnalysisService(analyses, clock, analysisExecutor, pipeline);
    }
}
