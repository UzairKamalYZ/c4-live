package io.archlens.adapter.out.analysis;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Parses database connection strings into technology/host/database. Credentials in the
 * user-info part are discarded and never returned.
 */
final class ConnectionStrings {

    record Target(String technology, String host, String database) {
    }

    private static final Pattern URL = Pattern.compile(
            "^(?:jdbc:|r2dbc:)?([a-z0-9+]+):(?://)?(?:[^@/]*@)?([^/:;?,]+)?(?::\\d+)?(?:[/;]([^?;]*))?.*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern H2 = Pattern.compile("^jdbc:h2:(mem|file|tcp)?:?([^;]*).*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DEFAULTED_PLACEHOLDER = Pattern.compile("\\$\\{[^}:]+:([^}]*)}");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");

    private static final Map<String, String> TECHNOLOGIES = Map.ofEntries(
            Map.entry("postgresql", "postgresql"), Map.entry("postgres", "postgresql"),
            Map.entry("mysql", "mysql"), Map.entry("mariadb", "mariadb"),
            Map.entry("oracle", "oracle"), Map.entry("sqlserver", "sqlserver"),
            Map.entry("mongodb", "mongodb"), Map.entry("mongodb+srv", "mongodb"),
            Map.entry("redis", "redis"), Map.entry("rediss", "redis"),
            Map.entry("cassandra", "cassandra"), Map.entry("db2", "db2"));

    private ConnectionStrings() {
    }

    /** Replaces {@code ${VAR:default}} with its default; leaves bare {@code ${VAR}} as the variable name. */
    static String resolvePlaceholders(String value) {
        String withDefaults = DEFAULTED_PLACEHOLDER.matcher(value).replaceAll(m -> m.group(1).replace("$", "\\$"));
        return PLACEHOLDER.matcher(withDefaults).replaceAll(m -> "\\${" + m.group(1) + "}");
    }

    static Optional<Target> parse(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String value = resolvePlaceholders(raw.trim());
        var h2 = H2.matcher(value);
        if (h2.matches()) {
            String db = h2.group(2).isBlank() ? null : h2.group(2);
            return Optional.of(new Target("h2", "mem".equalsIgnoreCase(h2.group(1)) ? "in-memory" : "local", db));
        }
        var m = URL.matcher(value);
        if (!m.matches()) return Optional.empty();
        String tech = TECHNOLOGIES.get(m.group(1).toLowerCase(Locale.ROOT));
        if (tech == null) return Optional.empty();
        String db = m.group(3) == null || m.group(3).isBlank() ? null : m.group(3);
        if (db != null && db.contains("=")) db = null; // sqlserver ";databaseName=" style handled below
        if ("sqlserver".equals(tech)) {
            var dbName = Pattern.compile("databaseName=([^;]+)", Pattern.CASE_INSENSITIVE).matcher(value);
            if (dbName.find()) db = dbName.group(1);
        }
        return Optional.of(new Target(tech, m.group(2), db));
    }

    /** Removes user-info from URLs so credentials never reach the FactSheet. */
    static String stripCredentials(String url) {
        return url.replaceAll("(?i)^([a-z][a-z0-9+.-]*://)[^@/]+@", "$1");
    }
}
