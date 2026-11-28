package io.archlens.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.adapter.out.github.GitHubSourceRepository;
import io.archlens.application.port.out.FactExtractor;
import io.archlens.application.port.out.SourceRepositoryPort;
import io.archlens.application.service.FactSheetService;
import io.archlens.application.service.StaticAnalysisService;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.source.IngestLimits;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IngestConfig.GitHubProperties.class)
class IngestConfig {

    @ConfigurationProperties("archlens.github")
    record GitHubProperties(
            URI apiUrl,
            String defaultToken,
            int maxFiles,
            long maxFileBytes,
            long maxTotalBytes,
            int maxTreeRequests,
            int concurrency,
            Duration requestTimeout) {

        @Override
        public String toString() {
            return "GitHubProperties[apiUrl=" + apiUrl + ", defaultToken=****]";
        }
    }

    @Bean
    IngestLimits ingestLimits(GitHubProperties p) {
        return new IngestLimits(p.maxFiles(), p.maxFileBytes(), p.maxTotalBytes(), p.maxTreeRequests());
    }

    @Bean
    SourceRepositoryPort sourceRepository(GitHubProperties p, ObjectMapper json) {
        var http = HttpClient.newBuilder()
                .proxy(ProxySelector.getDefault())
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        return new GitHubSourceRepository(http, json, p.apiUrl(), AccessToken.of(p.defaultToken()),
                p.concurrency(), p.requestTimeout());
    }

    @Bean
    List<FactExtractor> factExtractors(ObjectMapper json) {
        return DefaultExtractors.all(json);
    }

    @Bean
    StaticAnalysisService staticAnalysisService(List<FactExtractor> factExtractors) {
        return new StaticAnalysisService(factExtractors);
    }

    @Bean
    FactSheetService factSheetService(SourceRepositoryPort source, StaticAnalysisService analysis, IngestLimits limits) {
        return new FactSheetService(source, analysis, limits);
    }
}
