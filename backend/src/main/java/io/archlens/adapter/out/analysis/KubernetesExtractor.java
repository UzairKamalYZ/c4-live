package io.archlens.adapter.out.analysis;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.Deployable;
import io.archlens.domain.facts.FactSheet.DeployableKind;
import io.archlens.domain.source.SourceSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Kubernetes manifests (workloads + services) and Helm charts. Helm templates are not rendered. */
public class KubernetesExtractor implements FactExtractor {

    private static final Set<String> WORKLOADS = Set.of("Deployment", "StatefulSet", "DaemonSet", "Job", "CronJob");

    @Override
    public String name() {
        return "kubernetes";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        snapshot.files().forEach((path, content) -> {
            String lower = path.toLowerCase();
            if (!(lower.endsWith(".yaml") || lower.endsWith(".yml"))) return;
            String module = collector.moduleOf(path);
            if (lower.endsWith("/chart.yaml") || lower.equals("chart.yaml")) {
                chart(path, content, module, collector);
                return;
            }
            if (!content.contains("apiVersion") || !content.contains("kind") || content.contains("{{")) return;
            try {
                for (var doc : Yamls.loadMaps(content)) manifest(doc, path, module, collector);
            } catch (Exception e) {
                collector.warn("Could not parse " + path + ": " + e.getClass().getSimpleName());
            }
        });
    }

    private void chart(String path, String content, String module, FactCollector collector) {
        try {
            for (var doc : Yamls.loadMaps(content)) {
                String name = Yamls.str(doc.get("name"));
                if (name != null) {
                    collector.addDeployable(new Deployable(name, DeployableKind.HELM_CHART,
                            Yamls.str(doc.get("appVersion")), module, List.of(), dependencies(doc), List.of(path)));
                }
            }
        } catch (Exception e) {
            collector.warn("Could not parse " + path + ": " + e.getClass().getSimpleName());
        }
    }

    private static List<String> dependencies(Map<String, Object> chart) {
        return Yamls.asList(chart.get("dependencies")).stream()
                .map(d -> Yamls.str(Yamls.asMap(d).get("name"))).filter(n -> n != null).toList();
    }

    private void manifest(Map<String, Object> doc, String path, String module, FactCollector collector) {
        String kind = Yamls.str(doc.get("kind"));
        String name = Yamls.str(Yamls.at(doc, "metadata", "name"));
        if (kind == null || name == null) return;
        if (WORKLOADS.contains(kind)) {
            Object podSpec = "CronJob".equals(kind)
                    ? Yamls.at(doc, "spec", "jobTemplate", "spec", "template", "spec")
                    : Yamls.at(doc, "spec", "template", "spec");
            var containers = Yamls.asList(Yamls.at(podSpec, "containers"));
            String image = containers.isEmpty() ? null : Yamls.str(Yamls.asMap(containers.getFirst()).get("image"));
            var ports = new ArrayList<String>();
            for (Object c : containers) {
                for (Object p : Yamls.asList(Yamls.asMap(c).get("ports"))) {
                    String port = Yamls.str(Yamls.asMap(p).get("containerPort"));
                    if (port != null) ports.add(port);
                }
            }
            collector.addDeployable(new Deployable(name, DeployableKind.K8S_WORKLOAD, image, module, ports, List.of(),
                    List.of(path)));
        } else if ("Service".equals(kind)) {
            var ports = Yamls.asList(Yamls.at(doc, "spec", "ports")).stream()
                    .map(p -> Yamls.str(Yamls.asMap(p).get("port"))).filter(p -> p != null).toList();
            var selector = Yamls.asMap(Yamls.at(doc, "spec", "selector"));
            collector.addDeployable(new Deployable(name, DeployableKind.K8S_SERVICE, null, module, ports,
                    selector.values().stream().map(String::valueOf).toList(), List.of(path)));
        }
    }
}
