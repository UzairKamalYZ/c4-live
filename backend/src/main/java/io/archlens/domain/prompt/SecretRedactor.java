package io.archlens.domain.prompt;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Removes likely secrets from source excerpts before they leave the process (LLM prompts).
 * Errs on the side of redacting; it is a safety net, not a secret scanner.
 */
public final class SecretRedactor {

    public static final String MASK = "<redacted>";

    private static final Pattern PRIVATE_KEY_BLOCK = Pattern.compile(
            "-----BEGIN [A-Z ]*PRIVATE KEY-----.*?-----END [A-Z ]*PRIVATE KEY-----", Pattern.DOTALL);

    /** key = value / key: value where the key looks secret (yaml, properties, env, json, code). */
    private static final Pattern SECRET_ASSIGNMENT = Pattern.compile(
            "(?im)^(\\s*[\"']?[\\w.\\-]*(?:password|passwd|pwd|secret|token|api[-_.]?key|credential|private[-_.]?key|access[-_.]?key)[\\w.\\-]*[\"']?\\s*[:=]\\s*)(?!\\s*$)(.+)$");

    /** Quoted value assigned to a secret-looking name anywhere in a line (code constants, JSON, env files). */
    private static final Pattern QUOTED_SECRET = Pattern.compile(
            "(?i)(\\b[\\w.\\-]*(?:password|passwd|pwd|secret|token|api[-_.]?key|credential|private[-_.]?key|access[-_.]?key)[\\w.\\-]*[\"']?\\s*[:=]\\s*)(\"[^\"\\n]+\"|'[^'\\n]+')");

    private static final Pattern URL_USERINFO = Pattern.compile("(?i)\\b([a-z][a-z0-9+.-]*://)[^\\s/@:]+:[^\\s/@]+@");

    private static final List<Pattern> TOKEN_FORMATS = List.of(
            Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{30,}\\b"),
            Pattern.compile("\\bgithub_pat_[A-Za-z0-9_]{40,}\\b"),
            Pattern.compile("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b"),
            Pattern.compile("\\bsk-[A-Za-z0-9_\\-]{20,}\\b"),
            Pattern.compile("\\bxox[baprs]-[A-Za-z0-9\\-]{10,}\\b"),
            Pattern.compile("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b"));

    private SecretRedactor() {
    }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) return text;
        String out = PRIVATE_KEY_BLOCK.matcher(text).replaceAll(MASK);
        out = QUOTED_SECRET.matcher(out).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(m.group(1) + "\"" + MASK + "\""));
        out = SECRET_ASSIGNMENT.matcher(out).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(m.group(1) + MASK));
        out = URL_USERINFO.matcher(out).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(m.group(1) + MASK + "@"));
        for (Pattern p : TOKEN_FORMATS) out = p.matcher(out).replaceAll(MASK);
        return out;
    }
}
