package io.archlens.adapter.out.analysis;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.DataStore;
import io.archlens.domain.facts.FactSheet.Deployable;
import io.archlens.domain.facts.FactSheet.DeployableKind;
import io.archlens.domain.facts.FactSheet.Direction;
import io.archlens.domain.facts.FactSheet.MessagingChannel;
import io.archlens.domain.facts.FactSheet.MessagingTechnology;
import io.archlens.domain.facts.ModuleResolver;
import io.archlens.domain.source.SourceSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Dockerfiles and docker-compose files → deployables, plus databases/brokers run as compose services. */
public class ContainerExtractor implements FactExtractor {

    private static final Pattern DOCKERFILE = Pattern.compile("(^|.*/)((.+\\.)?[Dd]ockerfile(\\..+)?|Containerfile)$");
    private static final Pattern COMPOSE = Pattern.compile("(^|.*/)(docker-)?compose([.-][^/]+)?\\.ya?ml$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FROM = Pattern.compile("(?im)^\\s*FROM\\s+(?:--platform=\\S+\\s+)?(\\S+)");
    private static final Pattern EXPOSE = Pattern.compile("(?im)^\\s*EXPOSE\\s+(.+)$");

    private static final Map<String, String> DATA_IMAGES = Map.ofEntries(
            Map.entry("postgres", "postgresql"), Map.entry("postgis/postgis", "postgresql"),
            Map.entry("mysql", "mysql"), Map.entry("mariadb", "mariadb"), Map.entry("mongo", "mongodb"),
            Map.entry("redis", "redis"), Map.entry("valkey/valkey", "redis"), Map.entry("cassandra", "cassandra"),
            Map.entry("elasticsearch", "elasticsearch"), Map.entry("opensearchproject/opensearch", "elasticsearch"),
            Map.entry("mcr.microsoft.com/mssql/server", "sqlserver"), Map.entry("amazon/dynamodb-local", "dynamodb"));
    private static final Map<String, MessagingTechnology> BROKER_IMAGES = Map.of(
            "confluentinc/cp-kafka", MessagingTechnology.KAFKA, "bitnami/kafka", MessagingTechnology.KAFKA,
            "apache/kafka", MessagingTechnology.KAFKA, "redpandadata/redpanda", MessagingTechnology.KAFKA,
            "rabbitmq", MessagingTechnology.RABBITMQ, "nats", MessagingTechnology.NATS,
            "apache/activemq-artemis", MessagingTechnology.JMS, "localstack/localstack", MessagingTechnology.SQS,
            "apachepulsar/pulsar", MessagingTechnology.PULSAR);
    private static final List<String> DB_NAME_VARS = List.of("POSTGRES_DB", "MYSQL_DATABASE", "MARIADB_DATABASE",
            "MONGO_INITDB_DATABASE");

    @Override
    public String name() {
        return "containers";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        snapshot.files().forEach((path, content) -> {
            if (DOCKERFILE.matcher(path).matches()) dockerfile(path, content, collector);
            else if (COMPOSE.matcher(path).matches()) {
                try {
                    compose(path, content, collector);
                } catch (Exception e) {
                    collector.warn("Could not parse " + path + ": " + e.getClass().getSimpleName());
                }
            }
        });
    }

    private void dockerfile(String path, String content, FactCollector collector) {
        String image = null;
        var from = FROM.matcher(content);
        while (from.find()) image = from.group(1); // final stage is what ships
        var ports = new ArrayList<String>();
        var expose = EXPOSE.matcher(content);
        while (expose.find()) ports.addAll(List.of(expose.group(1).trim().split("\\s+")));
        String module = collector.moduleOf(path);
        String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
        String name = dir.isEmpty() ? "root" : dir.substring(dir.lastIndexOf('/') + 1);
        collector.addDeployable(new Deployable(name, DeployableKind.DOCKERFILE, image, module, ports, List.of(), List.of(path)));
    }

    private void compose(String path, String content, FactCollector collector) {
        String composeDir = path.contains("/") ? path.substring(0, path.lastIndexOf('/') + 1) : "";
        for (var doc : Yamls.loadMaps(content)) {
            Yamls.asMap(doc.get("services")).forEach((service, raw) -> {
                var spec = Yamls.asMap(raw);
                String image = Yamls.str(spec.get("image"));
                Object build = spec.get("build");
                String context = build instanceof String s ? s : Yamls.str(Yamls.asMap(build).get("context"));
                String module = context == null ? ModuleResolver.ROOT
                        : collector.moduleOf(normalize(composeDir + context) + "/_");
                var ports = Yamls.asList(spec.get("ports")).stream().map(String::valueOf).toList();
                Object deps = spec.get("depends_on");
                List<String> dependsOn = deps instanceof Map<?, ?> ? List.copyOf(Yamls.asMap(deps).keySet())
                        : Yamls.asList(deps).stream().map(String::valueOf).toList();
                collector.addDeployable(new Deployable(service, DeployableKind.COMPOSE_SERVICE,
                        image != null ? image : "build:" + normalize(composeDir + (context == null ? "." : context)),
                        module, ports, dependsOn, List.of(path)));
                if (image != null) infrastructureService(service, image, environment(spec.get("environment")), path, collector);
            });
        }
    }

    private void infrastructureService(String service, String image, Map<String, String> env, String path,
                                       FactCollector collector) {
        String repo = image.split("[:@]")[0].toLowerCase(Locale.ROOT).replaceFirst("^docker\\.io/", "")
                .replaceFirst("^library/", "");
        String tech = DATA_IMAGES.get(repo);
        if (tech == null && repo.startsWith("docker.elastic.co/elasticsearch/")) tech = "elasticsearch";
        if (tech != null) {
            String db = DB_NAME_VARS.stream().map(env::get).filter(v -> v != null && !v.isBlank()).findFirst().orElse(null);
            collector.addDataStore(new DataStore(tech, service, db, List.of(), List.of(path)));
            return;
        }
        MessagingTechnology broker = BROKER_IMAGES.get(repo);
        if (broker != null) {
            collector.addMessaging(new MessagingChannel(broker, service, Direction.BROKER, ModuleResolver.ROOT, List.of(path)));
        }
    }

    private static Map<String, String> environment(Object env) {
        var out = new java.util.HashMap<String, String>();
        if (env instanceof Map<?, ?>) {
            Yamls.asMap(env).forEach((k, v) -> out.put(k, Yamls.str(v)));
        } else {
            for (Object item : Yamls.asList(env)) {
                String[] kv = String.valueOf(item).split("=", 2);
                out.put(kv[0], kv.length > 1 ? kv[1] : null);
            }
        }
        return out;
    }

    /** Collapses "./" and "a/../" segments of a compose-relative path. */
    static String normalize(String path) {
        var parts = new ArrayList<String>();
        for (String p : path.split("/")) {
            if (p.isEmpty() || p.equals(".")) continue;
            if (p.equals("..")) {
                if (!parts.isEmpty()) parts.removeLast();
            } else {
                parts.add(p);
            }
        }
        return String.join("/", parts);
    }
}
