package io.archlens.adapter.out.analysis;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.DataStore;
import io.archlens.domain.facts.FactSheet.Direction;
import io.archlens.domain.facts.FactSheet.MessagingChannel;
import io.archlens.domain.facts.FactSheet.MessagingTechnology;
import io.archlens.domain.facts.FactSheet.OutboundCall;
import io.archlens.domain.facts.FactSheet.OutboundKind;
import io.archlens.domain.source.SourceSnapshot;

import java.io.StringReader;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * application*.yml / *.properties → databases, caches, message brokers and outbound URLs.
 * Secret-looking keys are ignored entirely.
 */
public class SpringConfigExtractor implements FactExtractor {

    private static final Pattern CONFIG_FILE = Pattern.compile("(^|.*/)(application|bootstrap)([-.][\\w-]+)?\\.(ya?ml|properties)$");
    private static final Pattern SECRET_KEY = Pattern.compile(".*(password|secret|token|credential|apikey|api-key|private-key).*",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HTTP_URL = Pattern.compile("^https?://\\S+$");

    @Override
    public String name() {
        return "spring-config";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        snapshot.files().forEach((path, content) -> {
            if (!CONFIG_FILE.matcher(path).matches() || path.contains("src/test/")) return;
            Map<String, String> props;
            try {
                props = path.endsWith(".properties") ? properties(content) : yaml(content);
            } catch (Exception e) {
                collector.warn("Could not parse " + path + ": " + e.getClass().getSimpleName());
                return;
            }
            String module = collector.moduleOf(path);
            props.forEach((key, value) -> {
                if (!SECRET_KEY.matcher(key).matches()) inspect(key.toLowerCase(Locale.ROOT), value, module, path, collector);
            });
        });
    }

    private void inspect(String key, String value, String module, String path, FactCollector collector) {
        var evidence = List.of(path);
        String resolved = ConnectionStrings.resolvePlaceholders(value.trim());

        if (resolved.startsWith("jdbc:") || resolved.startsWith("r2dbc:") || resolved.startsWith("mongodb")
                || (key.endsWith(".url") || key.endsWith(".uri")) && resolved.matches("(?i)^rediss?://.*")) {
            ConnectionStrings.parse(resolved).ifPresent(t -> collector.addDataStore(
                    new DataStore(t.technology(), t.host(), t.database(), List.of(module), evidence)));
            return;
        }
        if (key.matches("spring\\.(data\\.)?redis\\.host")) {
            collector.addDataStore(new DataStore("redis", resolved, null, List.of(module), evidence));
            return;
        }
        if (key.matches("spring\\.(data\\.)?elasticsearch\\.(uris|rest\\.uris)(\\[\\d+])?")) {
            collector.addDataStore(new DataStore("elasticsearch", hostOf(resolved), null, List.of(module), evidence));
            return;
        }
        if (key.matches("spring\\.(data\\.)?cassandra\\.contact-points(\\[\\d+])?")) {
            collector.addDataStore(new DataStore("cassandra", resolved.split("[:,]")[0], null, List.of(module), evidence));
            return;
        }
        if (key.matches("spring\\.kafka\\.(bootstrap-servers|bootstrapservers)(\\[\\d+])?")) {
            collector.addMessaging(new MessagingChannel(MessagingTechnology.KAFKA, resolved, Direction.BROKER, module, evidence));
            return;
        }
        if (key.matches("spring\\.rabbitmq\\.(host|addresses)")) {
            collector.addMessaging(new MessagingChannel(MessagingTechnology.RABBITMQ, resolved, Direction.BROKER, module, evidence));
            return;
        }
        if (HTTP_URL.matcher(resolved).matches() && !key.startsWith("management.") && !key.startsWith("logging.")
                && !key.startsWith("springdoc.")) {
            collector.addOutboundCall(new OutboundCall(OutboundKind.CONFIGURED_URL,
                    key + "=" + ConnectionStrings.stripCredentials(resolved), module, evidence));
        }
    }

    private static String hostOf(String url) {
        return ConnectionStrings.stripCredentials(url).replaceAll("^[a-z]+://", "").split("[:/,]")[0];
    }

    private static Map<String, String> properties(String content) throws Exception {
        var p = new Properties();
        p.load(new StringReader(content));
        var out = new LinkedHashMap<String, String>();
        p.stringPropertyNames().stream().sorted().forEach(k -> out.put(k, p.getProperty(k)));
        return out;
    }

    private static Map<String, String> yaml(String content) {
        var out = new LinkedHashMap<String, String>();
        for (var doc : Yamls.loadMaps(content)) out.putAll(Yamls.flatten(doc));
        return out;
    }
}
