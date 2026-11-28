package io.archlens.adapter.out.analysis;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.CodeComponent;
import io.archlens.domain.facts.FactSheet.Direction;
import io.archlens.domain.facts.FactSheet.Endpoint;
import io.archlens.domain.facts.FactSheet.MessagingChannel;
import io.archlens.domain.facts.FactSheet.MessagingTechnology;
import io.archlens.domain.facts.FactSheet.OutboundCall;
import io.archlens.domain.facts.FactSheet.OutboundKind;
import io.archlens.domain.facts.FactSheet.Stereotype;
import io.archlens.domain.source.SourceSnapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Syntax-only analysis of Java sources (no symbol solving, so it works on partial trees):
 * package/import graph, Spring stereotypes, REST endpoints (Spring MVC + JAX-RS),
 * outbound HTTP clients, and messaging producers/consumers.
 */
public class JavaSourceExtractor implements FactExtractor {

    private static final Map<String, Stereotype> TYPE_STEREOTYPES = Map.ofEntries(
            Map.entry("SpringBootApplication", Stereotype.APPLICATION),
            Map.entry("RestController", Stereotype.CONTROLLER),
            Map.entry("Controller", Stereotype.CONTROLLER),
            Map.entry("Path", Stereotype.CONTROLLER),
            Map.entry("Service", Stereotype.SERVICE),
            Map.entry("Repository", Stereotype.REPOSITORY),
            Map.entry("Component", Stereotype.COMPONENT),
            Map.entry("Configuration", Stereotype.CONFIGURATION),
            Map.entry("Entity", Stereotype.ENTITY),
            Map.entry("FeignClient", Stereotype.CLIENT),
            Map.entry("HttpExchange", Stereotype.CLIENT));

    private static final Set<String> REPOSITORY_SUPERTYPES = Set.of(
            "JpaRepository", "CrudRepository", "PagingAndSortingRepository", "ListCrudRepository",
            "MongoRepository", "ReactiveCrudRepository", "R2dbcRepository", "ElasticsearchRepository");

    private static final Map<String, String> HTTP_MAPPINGS = Map.of(
            "GetMapping", "GET", "PostMapping", "POST", "PutMapping", "PUT",
            "DeleteMapping", "DELETE", "PatchMapping", "PATCH",
            "GetExchange", "GET", "PostExchange", "POST", "PutExchange", "PUT", "DeleteExchange", "DELETE");

    private static final Set<String> JAXRS_METHODS = Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");

    private record Listener(MessagingTechnology tech, String... attributes) {
    }

    private static final Map<String, Listener> LISTENERS = Map.of(
            "KafkaListener", new Listener(MessagingTechnology.KAFKA, "topics", "value", "topicPattern"),
            "RabbitListener", new Listener(MessagingTechnology.RABBITMQ, "queues", "value"),
            "JmsListener", new Listener(MessagingTechnology.JMS, "destination"),
            "SqsListener", new Listener(MessagingTechnology.SQS, "value", "queueNames"));

    private static final Map<String, MessagingTechnology> TEMPLATES = Map.of(
            "KafkaTemplate", MessagingTechnology.KAFKA,
            "RabbitTemplate", MessagingTechnology.RABBITMQ,
            "AmqpTemplate", MessagingTechnology.RABBITMQ,
            "JmsTemplate", MessagingTechnology.JMS,
            "SqsTemplate", MessagingTechnology.SQS,
            "SnsTemplate", MessagingTechnology.SNS);

    private static final Set<String> SEND_METHODS = Set.of("send", "convertAndSend", "sendDefault", "sendNotification");

    private static final Map<String, OutboundKind> HTTP_CLIENTS = Map.of(
            "RestTemplate", OutboundKind.REST_TEMPLATE,
            "WebClient", OutboundKind.WEB_CLIENT,
            "RestClient", OutboundKind.REST_CLIENT);

    private static final Pattern URL_LITERAL = Pattern.compile("https?://[^\\s\"']+");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}:]+)(?::[^}]*)?}");

    private final ParserConfiguration config = new ParserConfiguration()
            .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21)
            .setAttributeComments(false);

    @Override
    public String name() {
        return "java";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        var parser = new JavaParser(config);
        snapshot.files().forEach((path, source) -> {
            if (!path.endsWith(".java")) return;
            var result = parser.parse(source);
            Optional<CompilationUnit> cu = result.getResult();
            if (!result.isSuccessful() || cu.isEmpty()) {
                collector.warn("Could not parse " + path);
                return;
            }
            analyze(path, cu.get(), collector);
        });
    }

    private void analyze(String path, CompilationUnit cu, FactCollector collector) {
        String pkg = cu.getPackageDeclaration().map(p -> p.getNameAsString()).orElse("");
        String module = collector.moduleOf(path);
        collector.declarePackage(pkg, path);
        for (ImportDeclaration imp : cu.getImports()) {
            packageOf(imp).ifPresent(target -> collector.addImport(pkg, target, path));
        }
        for (TypeDeclaration<?> type : cu.getTypes()) {
            new TypeVisitor(path, pkg, module, type, collector).visit();
        }
    }

    /** Package part of an import: leading lower-case segments (works for static and nested imports). */
    static Optional<String> packageOf(ImportDeclaration imp) {
        String[] segments = imp.getNameAsString().split("\\.");
        var pkg = new ArrayList<String>();
        for (String s : segments) {
            if (s.isEmpty() || Character.isUpperCase(s.charAt(0))) break;
            pkg.add(s);
        }
        if (pkg.isEmpty()) return Optional.empty();
        return Optional.of(String.join(".", pkg));
    }

    private static final class TypeVisitor {
        private final String path;
        private final String pkg;
        private final String module;
        private final TypeDeclaration<?> type;
        private final FactCollector collector;
        private final String typeName;
        private final Map<String, String> fieldTypes = new HashMap<>();
        private final Map<String, String> constants = new HashMap<>();

        TypeVisitor(String path, String pkg, String module, TypeDeclaration<?> type, FactCollector collector) {
            this.path = path;
            this.pkg = pkg;
            this.module = module;
            this.type = type;
            this.collector = collector;
            this.typeName = type.getNameAsString();
        }

        void visit() {
            indexFields();
            var stereotypes = new LinkedHashSet<Stereotype>();
            for (AnnotationExpr a : type.getAnnotations()) {
                Stereotype s = TYPE_STEREOTYPES.get(a.getNameAsString());
                if (s != null) stereotypes.add(s);
            }
            if (type instanceof ClassOrInterfaceDeclaration c && c.isInterface()
                    && c.getExtendedTypes().stream().anyMatch(t -> REPOSITORY_SUPERTYPES.contains(t.getNameAsString()))) {
                stereotypes.add(Stereotype.REPOSITORY);
            }
            boolean listens = listeners();
            if (listens) stereotypes.add(Stereotype.LISTENER);

            String fqcn = pkg.isEmpty() ? typeName : pkg + "." + typeName;
            for (Stereotype s : stereotypes) {
                collector.addComponent(new CodeComponent(typeName, fqcn, s, module, List.of(path)));
            }
            if (stereotypes.contains(Stereotype.CONTROLLER)) endpoints();
            clients();
            producers();
        }

        private void indexFields() {
            for (FieldDeclaration field : type.getFields()) {
                for (VariableDeclarator v : field.getVariables()) {
                    fieldTypes.put(v.getNameAsString(), v.getType().asString().replaceAll("<.*", ""));
                    v.getInitializer().filter(Expression::isStringLiteralExpr)
                            .ifPresent(init -> constants.put(v.getNameAsString(), init.asStringLiteralExpr().asString()));
                }
            }
        }

        private void endpoints() {
            List<String> bases = annotation(type, "RequestMapping").map(a -> strings(a, "value", "path"))
                    .or(() -> annotation(type, "Path").map(a -> strings(a, "value")))
                    .filter(l -> !l.isEmpty()).orElse(List.of(""));
            for (MethodDeclaration m : type.getMethods()) {
                for (AnnotationExpr a : m.getAnnotations()) {
                    String name = a.getNameAsString();
                    List<String> httpMethods;
                    List<String> paths;
                    if (HTTP_MAPPINGS.containsKey(name) && !name.endsWith("Exchange")) {
                        httpMethods = List.of(HTTP_MAPPINGS.get(name));
                        paths = strings(a, "value", "path");
                    } else if (name.equals("RequestMapping")) {
                        httpMethods = strings(a, "method").stream()
                                .map(s -> s.substring(s.lastIndexOf('.') + 1)).toList();
                        if (httpMethods.isEmpty()) httpMethods = List.of("ANY");
                        paths = strings(a, "value", "path");
                    } else if (JAXRS_METHODS.contains(name)) {
                        httpMethods = List.of(name);
                        paths = annotation(m, "Path").map(p -> strings(p, "value")).orElse(List.of());
                    } else {
                        continue;
                    }
                    if (paths.isEmpty()) paths = List.of("");
                    for (String base : bases) {
                        for (String p : paths) {
                            for (String verb : httpMethods) {
                                collector.addEndpoint(new Endpoint(verb, joinPath(base, p),
                                        typeName + "#" + m.getNameAsString(), module, List.of(path)));
                            }
                        }
                    }
                }
            }
        }

        private void clients() {
            annotation(type, "FeignClient").ifPresent(a -> {
                var url = strings(a, "url");
                var name = strings(a, "name", "value");
                String target = !name.isEmpty() ? name.getFirst() : typeName;
                if (!url.isEmpty()) target += " (" + url.getFirst() + ")";
                collector.addOutboundCall(new OutboundCall(OutboundKind.FEIGN, target, module, List.of(path)));
            });
            annotation(type, "HttpExchange").ifPresent(a -> {
                var url = strings(a, "url", "value");
                collector.addOutboundCall(new OutboundCall(OutboundKind.HTTP_INTERFACE,
                        url.isEmpty() ? typeName : url.getFirst(), module, List.of(path)));
            });

            var kinds = new LinkedHashSet<OutboundKind>();
            fieldTypes.values().forEach(t -> Optional.ofNullable(HTTP_CLIENTS.get(t)).ifPresent(kinds::add));
            for (ObjectCreationExpr n : type.findAll(ObjectCreationExpr.class)) {
                Optional.ofNullable(HTTP_CLIENTS.get(n.getType().getNameAsString())).ifPresent(kinds::add);
            }
            for (MethodCallExpr call : type.findAll(MethodCallExpr.class)) {
                call.getScope().filter(Expression::isNameExpr).map(s -> s.asNameExpr().getNameAsString())
                        .map(HTTP_CLIENTS::get).ifPresent(kinds::add); // RestClient.builder(), WebClient.create()
            }
            if (kinds.isEmpty()) return;
            String target = httpTarget();
            for (OutboundKind kind : kinds) {
                collector.addOutboundCall(new OutboundCall(kind, target, module, List.of(path)));
            }
        }

        /** Best-effort target: a literal URL, else a ${property} injected into this class. */
        private String httpTarget() {
            for (StringLiteralExpr s : type.findAll(StringLiteralExpr.class)) {
                var url = URL_LITERAL.matcher(s.asString());
                if (url.find()) return url.group();
            }
            for (StringLiteralExpr s : type.findAll(StringLiteralExpr.class)) {
                var placeholder = PLACEHOLDER.matcher(s.asString());
                if (placeholder.find() && isInsideValueAnnotation(s)) return "${" + placeholder.group(1) + "}";
            }
            return "unknown";
        }

        private static boolean isInsideValueAnnotation(Node node) {
            for (Node n = node; n != null; n = n.getParentNode().orElse(null)) {
                if (n instanceof AnnotationExpr a) return a.getNameAsString().equals("Value");
            }
            return false;
        }

        private boolean listeners() {
            boolean any = false;
            for (MethodDeclaration m : type.getMethods()) {
                for (AnnotationExpr a : m.getAnnotations()) {
                    Listener l = LISTENERS.get(a.getNameAsString());
                    if (l == null) continue;
                    any = true;
                    var destinations = strings(a, l.attributes());
                    if (destinations.isEmpty()) destinations = List.of("<unspecified>");
                    for (String d : destinations) {
                        collector.addMessaging(new MessagingChannel(l.tech(), d, Direction.CONSUME, module, List.of(path)));
                    }
                }
            }
            return any;
        }

        private void producers() {
            for (MethodCallExpr call : type.findAll(MethodCallExpr.class)) {
                if (!SEND_METHODS.contains(call.getNameAsString()) || call.getArguments().isEmpty()) continue;
                Optional<MessagingTechnology> tech = call.getScope().flatMap(this::templateTechnology);
                if (tech.isEmpty()) continue;
                String destination = resolveString(call.getArgument(0)).orElse("<dynamic>");
                collector.addMessaging(new MessagingChannel(tech.get(), destination, Direction.PRODUCE, module, List.of(path)));
            }
        }

        private Optional<MessagingTechnology> templateTechnology(Expression scope) {
            String name = scope instanceof NameExpr n ? n.getNameAsString()
                    : scope instanceof FieldAccessExpr f ? f.getNameAsString() : null;
            if (name == null) return Optional.empty();
            return Optional.ofNullable(fieldTypes.get(name)).map(TEMPLATES::get);
        }

        private Optional<String> resolveString(Expression e) {
            if (e.isStringLiteralExpr()) return Optional.of(e.asStringLiteralExpr().asString());
            if (e.isNameExpr()) return Optional.ofNullable(constants.get(e.asNameExpr().getNameAsString()));
            return Optional.empty();
        }

        /** String values of the given annotation attributes (single-member value counts as "value"). */
        private List<String> strings(AnnotationExpr a, String... attributes) {
            var out = new ArrayList<String>();
            if (a instanceof SingleMemberAnnotationExpr s && List.of(attributes).contains("value")) {
                flatten(s.getMemberValue(), out);
            } else if (a instanceof NormalAnnotationExpr n) {
                for (var pair : n.getPairs()) {
                    if (List.of(attributes).contains(pair.getNameAsString())) flatten(pair.getValue(), out);
                }
            }
            return out;
        }

        private void flatten(Expression e, List<String> out) {
            if (e instanceof ArrayInitializerExpr arr) {
                arr.getValues().forEach(v -> flatten(v, out));
            } else {
                resolveString(e).ifPresentOrElse(out::add, () -> out.add(e.toString()));
            }
        }

        private static Optional<AnnotationExpr> annotation(NodeWithAnnotations<?> node, String name) {
            return node.getAnnotationByName(name);
        }

        private static String joinPath(String base, String path) {
            String joined = ("/" + base + "/" + path).replaceAll("/+", "/");
            return joined.length() > 1 && joined.endsWith("/") ? joined.substring(0, joined.length() - 1) : joined;
        }
    }
}
