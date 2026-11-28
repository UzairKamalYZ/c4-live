package io.archlens.adapter.out.compiler;

import java.util.regex.Pattern;

/**
 * Sanitises LLM-authored text before it is embedded in diagram source. Labels are untrusted:
 * a quote, newline or angle bracket could break out of a string literal and inject directives
 * (e.g. Mermaid {@code %%{init}%%} or PlantUML {@code !include}) or HTML.
 */
final class Labels {

    static final int MAX_LENGTH = 160;
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}\\u2028\\u2029]+");
    private static final Pattern SPACES = Pattern.compile("\\s{2,}");
    /** PlantUML's preprocessor expands macros like {@code Rel(} even inside strings: break "name(" apart. */
    private static final Pattern CALL = Pattern.compile("([\\w])\\(");

    private Labels() {
    }

    /** For Mermaid and C4-PlantUML macro string arguments ("..."). */
    static String macro(String text) {
        if (text == null) return "";
        String s = CONTROL.matcher(text).replaceAll(" ")
                .replace('"', '\'')
                .replace("`", "'")
                .replace("<", "‹").replace(">", "›")
                .replace(";", ",")
                .replace("%", "")   // Mermaid %% directives, PlantUML %builtin() functions (e.g. %getenv)
                .replace("$", "")
                .replace("\\", "/")
                .replace("!", "");
        s = CALL.matcher(s).replaceAll("$1 (");
        return truncate(SPACES.matcher(s).replaceAll(" ").strip());
    }

    /** For Structurizr DSL double-quoted strings. */
    static String dsl(String text) {
        if (text == null) return "";
        String s = CONTROL.matcher(text).replaceAll(" ").replace("\\", "/").replace("\"", "'");
        return truncate(SPACES.matcher(s).replaceAll(" ").strip());
    }

    /** For Markdown table cells and inline text. */
    static String md(String text) {
        if (text == null) return "";
        String s = CONTROL.matcher(text).replaceAll(" ")
                .replace("|", "\\|").replace("<", "&lt;").replace(">", "&gt;")
                .replace("[", "\\[").replace("]", "\\]").replace("`", "'");
        return SPACES.matcher(s).replaceAll(" ").strip();
    }

    /** Node ids are [a-z0-9-] (schema); diagram aliases may not contain '-'. Injective. */
    static String alias(String id) {
        return id.replace('-', '_');
    }

    private static String truncate(String s) {
        return s.length() <= MAX_LENGTH ? s : s.substring(0, MAX_LENGTH - 1) + "…";
    }
}
