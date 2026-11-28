package io.archlens.config;

import io.archlens.adapter.out.analysis.ArchlensYmlParser;
import io.archlens.adapter.out.compiler.DefaultCompilers;
import io.archlens.adapter.out.metrics.MeteredEventPublisher;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.application.port.out.SnapshotRepositoryPort;
import io.archlens.application.port.out.TokenVaultPort;
import io.archlens.application.service.AnalysisEventBus;
import io.archlens.application.service.AnalysisPipeline;
import io.archlens.application.service.AnalysisService;
import io.archlens.application.service.DriftService;
import io.archlens.application.service.WebhookService;
import io.archlens.application.service.ExportService;
import io.archlens.application.service.ModelCompilationService;
import io.archlens.application.service.FactSheetService;
import io.archlens.application.service.ModelGenerationService;
import io.micrometer.core.instrument.MeterRegistry;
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


    /** Bounded: each analysis may run a local LLM CLI, which is CPU/memory heavy. */
    @Bean(destroyMethod = "shutdownNow")
    ExecutorService analysisExecutor(@Value("${archlens.analysis.max-concurrent:2}") int maxConcurrent) {
        return Executors.newFixedThreadPool(maxConcurrent, Thread.ofVirtual().name("analysis-", 0).factory());
    }

    @Bean
    ModelCompilationService modelCompilationService() {
        return new ModelCompilationService(DefaultCompilers.all());
    }

    @Bean
    AnalysisEventBus analysisEventBus(AnalysisRepositoryPort analyses, Clock clock) {
        return new AnalysisEventBus(analyses, clock, 1_000);
    }

    @Bean
    AnalysisPipeline analysisPipeline(AnalysisRepositoryPort analyses, FactSheetService facts,
                                      ModelGenerationService modeling, ModelCompilationService compilation,
                                      AnalysisEventBus bus, MeterRegistry registry, SnapshotRepositoryPort snapshots,
                                      Clock clock) {
        return new AnalysisPipeline(analyses, facts, modeling, compilation, new MeteredEventPublisher(bus, registry),
                snapshots, new DriftService(new ArchlensYmlParser()), clock);
    }

    @Bean
    ExportService exportService(AnalysisRepositoryPort analyses) {
        return new ExportService(analyses);
    }

    @Bean
    AnalysisService analysisService(AnalysisRepositoryPort analyses, Clock clock, ExecutorService analysisExecutor,
                                    AnalysisPipeline pipeline, TokenVaultPort tokens) {
        return new AnalysisService(analyses, clock, analysisExecutor, pipeline, tokens);
    }

    @Bean
    WebhookService webhookService(@Value("${archlens.security.webhook-secret:}") String secret,
                                  AnalysisService analyses, TokenVaultPort tokens) {
        return new WebhookService(secret, analyses, tokens);
    }
}
