package io.archlens.adapter.out.compiler;

import io.archlens.application.port.out.ModelCompiler;

import java.util.List;

/** All built-in output formats. */
public final class DefaultCompilers {

    private DefaultCompilers() {
    }

    public static List<ModelCompiler> all() {
        return List.of(new MermaidC4Compiler(), new StructurizrDslCompiler(), new PlantUmlC4Compiler(),
                new MarkdownReportCompiler());
    }
}
