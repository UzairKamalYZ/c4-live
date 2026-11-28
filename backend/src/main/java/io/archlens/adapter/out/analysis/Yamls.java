package io.archlens.adapter.out.analysis;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Safe YAML loading (no arbitrary types, alias and size limits) and helpers for untyped trees. */
final class Yamls {

    private Yamls() {
    }

    static Yaml newYaml() {
        var options = new LoaderOptions();
        options.setMaxAliasesForCollections(50);
        options.setCodePointLimit(3 * 1024 * 1024);
        options.setAllowDuplicateKeys(true);
        return new Yaml(new SafeConstructor(options));
    }

    /** All documents in the file that are maps; non-map documents are skipped. */
    static List<Map<String, Object>> loadMaps(String content) {
        var out = new ArrayList<Map<String, Object>>();
        for (Object doc : newYaml().loadAll(content)) {
            Map<String, Object> map = asMap(doc);
            if (!map.isEmpty()) out.add(map);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object o) {
        if (o instanceof Map<?, ?> m) {
            var out = new LinkedHashMap<String, Object>();
            ((Map<Object, Object>) m).forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        }
        return Map.of();
    }

    static List<Object> asList(Object o) {
        return o instanceof List<?> l ? new ArrayList<>(l) : List.of();
    }

    static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /** Navigates nested maps/lists: {@code at(doc, "spec", "template", "spec", "containers", 0)}. */
    static Object at(Object root, Object... keys) {
        Object current = root;
        for (Object key : keys) {
            if (key instanceof Integer i) {
                var list = asList(current);
                if (i >= list.size()) return null;
                current = list.get(i);
            } else {
                current = asMap(current).get(String.valueOf(key));
            }
            if (current == null) return null;
        }
        return current;
    }

    /** Flattens to Spring-style keys ({@code a.b[0].c}). */
    static Map<String, String> flatten(Map<String, Object> map) {
        var out = new LinkedHashMap<String, String>();
        flatten("", map, out);
        return out;
    }

    private static void flatten(String prefix, Object value, Map<String, String> out) {
        if (value instanceof Map<?, ?>) {
            asMap(value).forEach((k, v) -> flatten(prefix.isEmpty() ? k : prefix + "." + k, v, out));
        } else if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) flatten(prefix + "[" + i + "]", list.get(i), out);
        } else if (value != null) {
            out.put(prefix, String.valueOf(value));
        }
    }
}
