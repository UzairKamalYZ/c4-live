package io.archlens.adapter.in.web;

import io.archlens.application.port.in.ExportAnalysisQuery;
import io.archlens.application.port.in.GetAnalysisQuery;
import io.archlens.application.port.in.StartAnalysisUseCase;
import io.archlens.application.port.in.StartAnalysisUseCase.StartAnalysisCommand;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.repo.AccessToken;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Thin translation layer: HTTP ⇄ use-case ports. No business logic here. */
@RestController
@RequestMapping("/api/analyses")
class AnalysisController {

    private final StartAnalysisUseCase startAnalysis;
    private final GetAnalysisQuery getAnalysis;
    private final ExportAnalysisQuery exportAnalysis;

    AnalysisController(StartAnalysisUseCase startAnalysis, GetAnalysisQuery getAnalysis, ExportAnalysisQuery exportAnalysis) {
        this.startAnalysis = startAnalysis;
        this.getAnalysis = getAnalysis;
        this.exportAnalysis = exportAnalysis;
    }

    @PostMapping
    ResponseEntity<AnalysisDtos.StartAnalysisResponse> start(@Valid @RequestBody AnalysisDtos.StartAnalysisRequest request) {
        var id = startAnalysis.start(new StartAnalysisCommand(request.repoUrl(), AccessToken.of(request.token()),
                Boolean.TRUE.equals(request.force())));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(new AnalysisDtos.StartAnalysisResponse(id.toString()));
    }

    @GetMapping("/{id}")
    ResponseEntity<AnalysisDtos.AnalysisResponse> get(@PathVariable String id) {
        return getAnalysis.find(AnalysisId.parse(id))
                .map(AnalysisDtos.AnalysisResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}/export")
    ResponseEntity<String> export(@PathVariable String id, @RequestParam String format,
                                  @RequestParam(required = false) String view) {
        return exportAnalysis.export(AnalysisId.parse(id), format, view)
                .map(e -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(e.mediaType() + ";charset=UTF-8"))
                        .header(HttpHeaders.CONTENT_DISPOSITION,
                                ContentDisposition.inline().filename(e.filename()).build().toString())
                        .header("X-Content-Type-Options", "nosniff")
                        .body(e.content()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
