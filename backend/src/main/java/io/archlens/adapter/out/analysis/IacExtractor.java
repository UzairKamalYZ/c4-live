package io.archlens.adapter.out.analysis;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.Framework;
import io.archlens.domain.facts.FactSheet.InfraResource;
import io.archlens.domain.facts.FactSheet.InfraTool;
import io.archlens.domain.source.FileCategory;
import io.archlens.domain.source.FileSelector;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.domain.source.TreeEntry;

import java.util.List;
import java.util.regex.Pattern;

/** Terraform resources/modules and AWS CDK constructs. */
public class IacExtractor implements FactExtractor {

    private static final Pattern TF_RESOURCE = Pattern.compile("(?m)^\\s*resource\\s+\"([\\w-]+)\"\\s+\"([\\w-]+)\"");
    private static final Pattern TF_MODULE = Pattern.compile("(?m)^\\s*module\\s+\"([\\w-]+)\"");
    private static final Pattern CDK_CONSTRUCT = Pattern.compile("new\\s+([A-Za-z_][\\w.]*)\\s*\\(\\s*this\\s*,\\s*['\"]([^'\"]+)['\"]");

    @Override
    public String name() {
        return "iac";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        boolean cdk = snapshot.exists("cdk.json") || snapshot.paths().stream().anyMatch(p -> p.endsWith("/cdk.json"));
        snapshot.files().forEach((path, content) -> {
            if (path.endsWith(".tf")) {
                var r = TF_RESOURCE.matcher(content);
                while (r.find()) collector.addInfra(new InfraResource(InfraTool.TERRAFORM, r.group(1), r.group(2), List.of(path)));
                var m = TF_MODULE.matcher(content);
                while (m.find()) collector.addInfra(new InfraResource(InfraTool.TERRAFORM, "module", m.group(1), List.of(path)));
            } else if (path.equals("cdk.json") || path.endsWith("/cdk.json")) {
                collector.addFramework(new Framework("AWS CDK", null, List.of(collector.moduleOf(path)), List.of(path)));
            } else if (cdk && isCdkSource(path)) {
                var c = CDK_CONSTRUCT.matcher(content);
                while (c.find()) collector.addInfra(new InfraResource(InfraTool.CDK, c.group(1), c.group(2), List.of(path)));
            }
        });
    }

    private static boolean isCdkSource(String path) {
        return FileSelector.categorize(new TreeEntry(path, 0), true).map(c -> c == FileCategory.IAC).orElse(false)
                && (path.endsWith(".ts") || path.endsWith(".java"));
    }
}
