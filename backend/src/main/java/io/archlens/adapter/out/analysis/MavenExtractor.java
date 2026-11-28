package io.archlens.adapter.out.analysis;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.BuildModule;
import io.archlens.domain.facts.FactSheet.BuildTool;
import io.archlens.domain.facts.FactSheet.Dependency;
import io.archlens.domain.source.SourceSnapshot;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** pom.xml → modules, dependencies (with resolved ${property} versions where possible). */
public class MavenExtractor implements FactExtractor {

    private static final Pattern PROPERTY = Pattern.compile("\\$\\{([^}]+)}");

    @Override
    public String name() {
        return "maven";
    }

    @Override
    public void extract(SourceSnapshot snapshot, FactCollector collector) {
        for (var file : snapshot.filesNamed("pom.xml")) {
            try {
                collector.addModule(parse(file.getKey(), file.getValue(), collector));
            } catch (Exception e) {
                collector.warn("Could not parse " + file.getKey() + ": " + e.getClass().getSimpleName());
            }
        }
    }

    private BuildModule parse(String path, String xml, FactCollector collector) throws Exception {
        Element project = parseXml(xml).getDocumentElement();
        Element parent = child(project, "parent");
        String parentVersion = parent == null ? null : childText(parent, "version");

        Map<String, String> props = new HashMap<>();
        Element properties = child(project, "properties");
        if (properties != null) {
            for (Element p : children(properties)) props.put(p.getTagName(), p.getTextContent().trim());
        }
        String version = childText(project, "version");
        props.put("project.version", version != null ? version : parentVersion);
        if (parentVersion != null) props.put("project.parent.version", parentVersion);

        var deps = new ArrayList<Dependency>();
        if (parent != null && "org.springframework.boot".equals(childText(parent, "groupId"))) {
            deps.add(new Dependency("org.springframework.boot:" + childText(parent, "artifactId"), parentVersion));
        }
        collectDependencies(child(project, "dependencies"), props, deps);
        Element mgmt = child(project, "dependencyManagement");
        if (mgmt != null) collectDependencies(child(mgmt, "dependencies"), props, deps);

        var submodules = new ArrayList<String>();
        Element modules = child(project, "modules");
        if (modules != null) {
            for (Element m : children(modules)) submodules.add(m.getTextContent().trim());
        }
        String packaging = childText(project, "packaging");
        String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
        return new BuildModule(
                io.archlens.domain.facts.ModuleResolver.idOfDirectory(dir),
                childText(project, "artifactId"),
                BuildTool.MAVEN,
                packaging == null ? "jar" : packaging,
                submodules,
                deps,
                List.of(path));
    }

    private static void collectDependencies(Element dependencies, Map<String, String> props, List<Dependency> out) {
        if (dependencies == null) return;
        for (Element dep : children(dependencies)) {
            if (!"dependency".equals(dep.getTagName())) continue;
            String scope = childText(dep, "scope");
            if ("test".equals(scope)) continue;
            out.add(new Dependency(childText(dep, "groupId") + ":" + childText(dep, "artifactId"),
                    resolve(childText(dep, "version"), props)));
        }
    }

    static String resolve(String value, Map<String, String> props) {
        if (value == null) return null;
        Matcher m = PROPERTY.matcher(value);
        var sb = new StringBuilder();
        while (m.find()) {
            String replacement = props.get(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement != null ? replacement : m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** XXE-safe parser: no DTDs, no external entities. */
    static Document parseXml(String xml) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        var builder = factory.newDocumentBuilder();
        builder.setErrorHandler(null);
        return builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static List<Element> children(Element parent) {
        var out = new ArrayList<Element>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) out.add(e);
        }
        return out;
    }

    private static Element child(Element parent, String name) {
        for (Element e : children(parent)) {
            if (e.getTagName().equals(name)) return e;
        }
        return null;
    }

    private static String childText(Element parent, String name) {
        Element e = child(parent, name);
        return e == null ? null : e.getTextContent().trim();
    }
}
