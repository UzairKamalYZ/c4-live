package io.archlens.adapter.in.web;

import io.archlens.application.port.in.RepositoryHistoryQuery;
import io.archlens.application.port.in.RepositoryHistoryQuery.DiffResult;
import io.archlens.domain.history.SnapshotSummary;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** History timeline and architecture diff per repository. */
@RestController
@RequestMapping("/api/repos/{owner}/{repo}")
class RepositoryController {

    private final RepositoryHistoryQuery history;

    RepositoryController(RepositoryHistoryQuery history) {
        this.history = history;
    }

    @GetMapping("/history")
    List<SnapshotSummary> history(@PathVariable String owner, @PathVariable String repo) {
        return history.history(owner, repo);
    }

    @GetMapping("/diff")
    ResponseEntity<DiffResult> diff(@PathVariable String owner, @PathVariable String repo,
                                    @RequestParam String from, @RequestParam String to) {
        return history.diff(owner, repo, from, to).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
