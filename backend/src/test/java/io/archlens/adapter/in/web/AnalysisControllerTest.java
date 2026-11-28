package io.archlens.adapter.in.web;

import io.archlens.application.port.in.ExportAnalysisQuery;
import io.archlens.application.port.in.GetAnalysisQuery;
import io.archlens.application.port.in.StartAnalysisUseCase;
import io.archlens.domain.DomainException;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.repo.RepoCoordinates;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnalysisController.class)
class AnalysisControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    StartAnalysisUseCase startAnalysis;

    @MockitoBean
    GetAnalysisQuery getAnalysis;

    @MockitoBean
    ExportAnalysisQuery exportAnalysis;

    @MockitoBean
    io.archlens.application.port.in.RateLimitUseCase rateLimits;

    @org.junit.jupiter.api.BeforeEach
    void allowByDefault() {
        when(rateLimits.tryStartAnalysis(any())).thenReturn(new io.archlens.application.port.in.RateLimitUseCase.Decision(true, 10, 0));
    }

    @Test
    void startReturnsAcceptedWithId() throws Exception {
        var id = AnalysisId.newId();
        when(startAnalysis.start(argThat(c -> c.token().isPresent()))).thenReturn(id);

        mvc.perform(post("/api/analyses").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/acme/shop\",\"token\":\"ghp_x\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.analysisId").value(id.toString()));
    }

    @Test
    void blankUrlIsBadRequest() throws Exception {
        mvc.perform(post("/api/analyses").contentType(MediaType.APPLICATION_JSON).content("{\"repoUrl\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void domainErrorBecomesProblemDetail() throws Exception {
        when(startAnalysis.start(any())).thenThrow(new DomainException("Only github.com repository URLs are supported"));

        mvc.perform(post("/api/analyses").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://gitlab.com/a/b\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Only github.com repository URLs are supported"));
    }

    @Test
    void getReturnsAnalysis() throws Exception {
        var analysis = Analysis.queue(new RepoCoordinates("acme", "shop"), Instant.parse("2026-01-01T00:00:00Z"));
        when(getAnalysis.find(analysis.id())).thenReturn(Optional.of(analysis));

        mvc.perform(get("/api/analyses/{id}", analysis.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repo").value("acme/shop"))
                .andExpect(jsonPath("$.status").value("QUEUED"));
    }

    @Test
    void getUnknownIs404() throws Exception {
        when(getAnalysis.find(any())).thenReturn(Optional.empty());

        mvc.perform(get("/api/analyses/{id}", AnalysisId.newId())).andExpect(status().isNotFound());
    }

    @Test
    void exportReturnsContentWithFilename() throws Exception {
        var id = AnalysisId.newId();
        when(exportAnalysis.export(id, "md", null))
                .thenReturn(Optional.of(new ExportAnalysisQuery.Export("# Report", "text/markdown", "shop-abc.md")));

        mvc.perform(get("/api/analyses/{id}/export", id).param("format", "md"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string("# Report"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Content-Disposition", "inline; filename=\"shop-abc.md\""))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Content-Type", "text/markdown;charset=UTF-8"));
    }

    @Test
    void exportOfInvalidFormatIsBadRequest() throws Exception {
        when(exportAnalysis.export(any(), any(), any())).thenThrow(new DomainException("Unknown export format 'svg'"));

        mvc.perform(get("/api/analyses/{id}/export", AnalysisId.newId()).param("format", "svg"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Unknown export format 'svg'"));
    }

    @Test
    void exportRequiresFormat() throws Exception {
        mvc.perform(get("/api/analyses/{id}/export", AnalysisId.newId())).andExpect(status().isBadRequest());
    }

    @Test
    void rateLimitedStartIs429WithRetryAfter() throws Exception {
        when(rateLimits.tryStartAnalysis("127.0.0.1"))
                .thenReturn(new io.archlens.application.port.in.RateLimitUseCase.Decision(false, 10, 42));

        mvc.perform(post("/api/analyses").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repoUrl\":\"https://github.com/acme/shop\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Retry-After", "42"))
                .andExpect(jsonPath("$.detail").value("At most 10 analyses per minute; retry in 42s"));
        org.mockito.Mockito.verifyNoInteractions(startAnalysis);
    }

    @Test
    void readsAreNotRateLimited() throws Exception {
        when(getAnalysis.find(any())).thenReturn(Optional.empty());
        mvc.perform(get("/api/analyses/{id}", AnalysisId.newId())).andExpect(status().isNotFound());
        org.mockito.Mockito.verify(rateLimits, org.mockito.Mockito.never()).tryStartAnalysis(any());
    }
}
