package io.archlens.application.port.out;

import io.archlens.domain.diff.DiffGraph;
import io.archlens.domain.model.C4View;
import io.archlens.domain.model.SourceLinks;

import java.util.List;
import java.util.Map;

/** Renders the visual diff (added green, removed red, changed amber) per view. */
public interface DiffDiagramPort {

    Map<String, String> render(DiffGraph diff, List<C4View> views, SourceLinks links);
}
