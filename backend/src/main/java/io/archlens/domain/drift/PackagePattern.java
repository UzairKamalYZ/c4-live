package io.archlens.domain.drift;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * ArchUnit-style package pattern: {@code ..} matches any number of segments, {@code *} any part
 * of one segment. Examples: {@code com.acme.order..}, {@code ..domain..}, {@code org.springframework..},
 * {@code com.*.web}. A bare {@code *} matches everything.
 */
public record PackagePattern(String pattern) {

    public PackagePattern {
        Objects.requireNonNull(pattern, "pattern");
        if (pattern.isBlank() || !pattern.matches("[A-Za-z0-9_.*$-]+")) {
            throw new IllegalArgumentException("Invalid package pattern: '" + pattern + "'");
        }
    }

    public boolean matches(String value) {
        if (value == null) return false;
        if (pattern.equals("*")) return true;
        return regex().matcher(value).matches();
    }

    private Pattern regex() {
        String p = pattern;
        boolean leading = p.startsWith("..");
        boolean trailing = p.endsWith("..") && p.length() > 2;
        if (leading) p = p.substring(2);
        if (trailing) p = p.substring(0, p.length() - 2);
        var sb = new StringBuilder("^");
        if (leading) sb.append("(?:[^.]+\\.)*");
        String[] parts = p.split("\\.\\.", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append("\\.(?:[^.]+\\.)*");
            sb.append(segment(parts[i]));
        }
        if (trailing) sb.append("(?:\\.[^.]+)*");
        return Pattern.compile(sb.append('$').toString());
    }

    private static String segment(String s) {
        var sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '.' -> sb.append("\\.");
                case '*' -> sb.append("[^.]*");
                case '$' -> sb.append("\\$");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
