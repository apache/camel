/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.YamlLines;
import org.apache.camel.dsl.jbang.core.commands.ai.SourceValidator.BeanDeclarations;
import org.apache.camel.tooling.model.EipModel;

import static org.apache.camel.dsl.jbang.assist.YamlLines.countLeadingSpaces;
import static org.apache.camel.dsl.jbang.assist.YamlLines.unquote;

/**
 * The bean and resource reference checks of {@link SourceValidator}: every bean the YAML refers to is declared,
 * implements what the option needs, and names a method when it has several; every stylesheet or template file exists.
 */
final class BeanRefChecks {

    private BeanRefChecks() {
    }

    static final Pattern BEAN_NAME_PATTERN = Pattern.compile("^\\s*-?\\s*name:\\s*(\\S+)\\s*$");

    static final Pattern BEAN_TYPE_PATTERN = Pattern.compile("^\\s*type:\\s*[\"']?#class:([\\w.$]+)");

    /** The beans declared under {@code beans:} with a {@code #class:} type, name to fully qualified class name. */
    static Map<String, String> declaredBeanTypes(String content) {
        Map<String, String> types = new LinkedHashMap<>();
        if (content == null) {
            return types;
        }
        String last = null;
        for (String line : content.split("\n", -1)) {
            Matcher nm = BEAN_NAME_PATTERN.matcher(line);
            if (nm.find()) {
                last = unquote(nm.group(1));
                continue;
            }
            Matcher tm = BEAN_TYPE_PATTERN.matcher(line);
            if (tm.find() && last != null) {
                types.put(last, tm.group(1));
            }
        }
        return types;
    }

    private static final Map<CamelCatalog, Map<String, String>> REQUIRED_TYPES_BY_CATALOG
            = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final Map<CamelCatalog, Pattern> BEAN_REF_PATTERN_BY_CATALOG
            = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * The interface the bean of an option must implement, from the EIP models of the catalog: every object option whose
     * javaType is a Camel interface (aggregationStrategy needs org.apache.camel.AggregationStrategy,
     * idempotentRepository needs org.apache.camel.spi.IdempotentRepository, ...), the same metadata the visual editors
     * use to offer the built-in beans.
     */
    static String requiredType(CamelCatalog catalog, String option) {
        return requiredTypes(catalog).get(option);
    }

    private static Map<String, String> requiredTypes(CamelCatalog catalog) {
        return REQUIRED_TYPES_BY_CATALOG.computeIfAbsent(catalog, c -> {
            Map<String, String> answer = new java.util.HashMap<>();
            for (String name : c.findModelNames()) {
                EipModel model = c.eipModel(name);
                if (model == null) {
                    continue;
                }
                for (var o : model.getOptions()) {
                    String jt = o.getJavaType();
                    if ("object".equals(o.getType()) && jt != null && jt.startsWith("org.apache.camel.")
                            && !jt.contains(".model.") && !"ref".equals(o.getName())) {
                        answer.putIfAbsent(o.getName(), jt);
                    }
                }
            }
            return answer;
        });
    }

    /** The options whose value is a bean name whatever the catalog says: ref, bean and the *Ref options. */
    private static final List<String> REF_OPTIONS = List.of("ref", "aggregationStrategy", "loadBalancerRef",
            "executorServiceRef", "onPrepareRef", "onRedeliveryRef", "aggregationRepositoryRef", "comparatorRef", "bean");

    /**
     * The lines that reference a bean: option: name, for {@link #REF_OPTIONS} and every option the catalog's EIP models
     * type with a Camel interface.
     */
    static Pattern beanRefPattern(CamelCatalog catalog) {
        return BEAN_REF_PATTERN_BY_CATALOG.computeIfAbsent(catalog, c -> {
            Set<String> names = new TreeSet<>(requiredTypes(c).keySet());
            names.addAll(REF_OPTIONS);
            return Pattern.compile("^\\s*-?\\s*(" + String.join("|", names) + "):\\s*(\\S+)\\s*$");
        });
    }

    /** The bean names declared under {@code beans:} in the YAML content. */
    public static Set<String> declaredBeans(String content) {
        Set<String> names = new HashSet<>();
        if (content == null) {
            return names;
        }
        String[] lines = content.split("\n", -1);
        int blockIndent = -1;
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            String trimmed = line.trim();
            int indent = countLeadingSpaces(line);
            if (blockIndent >= 0 && indent <= blockIndent) {
                blockIndent = -1;
            }
            if (blockIndent < 0) {
                if (trimmed.equals("- beans:") || trimmed.equals("beans:")) {
                    blockIndent = indent;
                }
                continue;
            }
            Matcher m = BEAN_NAME_PATTERN.matcher(line);
            if (m.find()) {
                names.add(unquote(m.group(1)));
            }
        }
        return names;
    }

    /** A bean property line: key: value, under properties: of a bean. */
    private static final Pattern PROPERTY_LINE = Pattern.compile("^\\s*([A-Za-z_][\\w.-]*):\\s*(.+?)\\s*$");

    /**
     * properties: {start: ${order.first-number}} on a bean: a Simple expression, which a bean property is not; the
     * placeholder is {{order.first-number}}. The runtime fails to bind the property ("Error binding property
     * (start=${order.first-number})"), and camel validate said nothing (CAMEL-24857).
     */
    static List<String> validateBeanPropertyPlaceholders(String content) {
        List<String> msgs = new ArrayList<>();
        String[] lines = content.split("\n", -1);
        int blockIndent = -1;
        int propsIndent = -1;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank() || line.trim().startsWith("#")) {
                continue;
            }
            String trimmed = line.trim();
            int indent = countLeadingSpaces(line);
            if (blockIndent >= 0 && indent <= blockIndent) {
                blockIndent = -1;
                propsIndent = -1;
            }
            if (blockIndent < 0) {
                if (trimmed.equals("- beans:") || trimmed.equals("beans:")) {
                    blockIndent = indent;
                }
                continue;
            }
            if (propsIndent >= 0 && indent <= propsIndent) {
                propsIndent = -1;
            }
            if (trimmed.equals("properties:")) {
                propsIndent = indent;
                continue;
            }
            if (propsIndent < 0) {
                continue;
            }
            Matcher m = PROPERTY_LINE.matcher(line);
            if (m.find()) {
                String value = unquote(m.group(2));
                if (YamlLines.isPropertyKeyInSimpleSyntax(value)) {
                    String key = YamlLines.propertyKeyOf(value);
                    msgs.add("Line " + (i + 1) + ": " + m.group(1) + ": " + value + " is a Simple expression, which a bean"
                             + " property is not evaluated as: a property placeholder is written {{key}}, so "
                             + m.group(1) + ": \"{{" + key + "}}\"");
                }
            }
        }
        return msgs;
    }

    /**
     * Bean references in the YAML that nothing declares, each with how to declare it. A reference that is a
     * {@code #class:}, {@code #type:} or {@code #bean:} value, a property placeholder, or a class name is left alone.
     */
    static final Pattern SIMPLE_BEAN_FUNCTION = Pattern.compile("\\$\\{bean:([A-Za-z_][\\w-]*)");

    public static List<String> validateYamlBeanRefs(String content, BeanDeclarations external, CamelCatalog catalog) {
        List<String> msgs = new ArrayList<>();
        if (content == null) {
            return msgs;
        }
        msgs.addAll(validateBeanPropertyPlaceholders(content));
        Set<String> declared = new HashSet<>(declaredBeans(content));
        if (external != null) {
            declared.addAll(external.names());
        }
        String[] lines = content.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            // ${bean:name.method} in a simple expression is a reference too; the catalog cannot check it
            Matcher bm = SIMPLE_BEAN_FUNCTION.matcher(lines[i]);
            while (bm.find()) {
                String ref = bm.group(1);
                int after = bm.end();
                if (after < lines[i].length() && lines[i].charAt(after) == ':'
                        && !(after + 1 < lines[i].length() && lines[i].charAt(after + 1) == ':')) {
                    // ${bean:name:method}: the method is not separated by a colon
                    String method = lines[i].substring(after + 1).split("[^\\w]", 2)[0];
                    msgs.add("Line " + (i + 1) + ": ${bean:" + ref + ":" + method + "}: the method is written as ${bean:" + ref
                             + "." + method + "}, ${bean:" + ref + "?method=" + method + "} or ${bean:" + ref + "::" + method
                             + "}, not with a single colon (the whole '" + ref + ":" + method
                             + "' would be looked up as the bean name)");
                    continue;
                }
                if (!declared.contains(ref)) {
                    addUndeclared(msgs, i, "${bean:" + ref + "}", ref, external);
                }
            }
            Matcher tm = BEAN_TYPE_PATTERN.matcher(lines[i]);
            if (tm.find()) {
                String missing = classNotFound(tm.group(1), external);
                if (missing != null) {
                    msgs.add("Line " + (i + 1) + ": type: " + missing);
                }
                continue;
            }
            Matcher m = beanRefPattern(catalog).matcher(lines[i]);
            if (!m.find()) {
                continue;
            }
            String option = m.group(1);
            String ref = unquote(m.group(2));
            if (ref.isEmpty() || ref.contains("{{") || ref.contains("${") || ref.startsWith("&") || ref.startsWith("*")
                    || (ref.contains(":") && !ref.startsWith("#class:"))) {
                continue;
            }
            String required = requiredType(catalog, option);
            if (ref.startsWith("#class:")) {
                String missing = classNotFound(ref.substring("#class:".length()), external);
                if (missing != null) {
                    msgs.add("Line " + (i + 1) + ": " + option + ": " + missing
                             + (required != null ? builtInHint(catalog, required) : ""));
                }
            }
            if (required != null && external != null) {
                // a class is given or declared: does it implement what the option needs
                String fqcn
                        = ref.startsWith("#class:") ? ref.substring("#class:".length()) : declaredBeanTypes(content).get(ref);
                if (fqcn != null) {
                    String simple = fqcn.substring(fqcn.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                    String signature = external.javaSignatures().get(simple);
                    String requiredSimple = required.substring(required.lastIndexOf('.') + 1);
                    if (signature != null && !signature.contains(requiredSimple)) {
                        Integer methods = external.javaPublicMethods().get(simple);
                        if (option.equals("aggregationStrategy") && methods != null && methods == 1) {
                            // a POJO with one public method is adapted by the runtime
                            continue;
                        }
                        if (option.equals("aggregationStrategy") && methods != null && methods > 1) {
                            if (!content.contains("aggregationStrategyMethodName")) {
                                msgs.add("Line " + (i + 1) + ": " + option + ": " + fqcn + " does not implement "
                                         + required + " and has " + methods + " public methods: the runtime"
                                         + " cannot pick one, set aggregationStrategyMethodName: <method> or implement"
                                         + " the interface");
                            }
                            continue;
                        }
                        msgs.add("Line " + (i + 1) + ": " + option + ": " + fqcn + " must implement " + required
                                 + " (its declaration is: " + signature.replaceAll("\\s+", " ").trim() + ")"
                                 + (option.equals("aggregationStrategy")
                                         ? ", or be a POJO with one public method such as append(String a, String b)"
                                         : "")
                                 + builtInHint(catalog, required));
                    }
                }
            }
            if ((option.equals("ref") || option.equals("bean")) && external != null && !hasMethodNearby(lines, i)) {
                // - bean: {ref: x} on a class with several public methods: the runtime cannot pick one
                String fqcn
                        = ref.startsWith("#class:") ? ref.substring("#class:".length()) : declaredBeanTypes(content).get(ref);
                if (fqcn != null) {
                    String simple = fqcn.substring(fqcn.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                    List<String> methodNames = external.javaPublicMethodNames().get(simple);
                    if (methodNames != null && methodNames.size() > 1 && isBeanStep(lines, i)) {
                        msgs.add("Line " + (i + 1) + ": bean " + ref + " has " + methodNames.size() + " public methods ("
                                 + String.join(", ", methodNames) + ") and the step names none: add method: <name>"
                                 + " next to ref:, or annotate the one to call with @Handler");
                    }
                }
            }
            int dot = ref.lastIndexOf('.');
            if (dot > 0 && dot < ref.length() - 1 && Character.isUpperCase(ref.charAt(dot + 1))) {
                // a fully qualified class name
                continue;
            }
            if (ref.startsWith("#")) {
                continue;
            }
            if (declared.contains(ref)) {
                continue;
            }
            addUndeclared(msgs, i, option, ref, external);
        }
        return msgs;
    }

    /** "; the built-in ones are StringAggregationStrategy (org...), ..." from the catalog's bean metadata, or empty. */
    static String builtInHint(CamelCatalog catalog, String interfaceName) {
        List<String> beans = CatalogDocs.beansOfInterface(catalog, interfaceName);
        if (beans.isEmpty()) {
            return "";
        }
        List<String> shown = beans.size() > 6 ? beans.subList(0, 6) : beans;
        return "; the built-in ones are " + String.join(", ", shown)
               + (beans.size() > 6
                       ? " and " + (beans.size() - 6) + " more (camel_catalog_find with kind bean lists them)" : "");
    }

    /** Whether a method: line sits in the same block as the ref: line at index i (same indentation, adjacent). */
    static boolean hasMethodNearby(String[] lines, int i) {
        int indent = indentOf(lines[i]);
        for (int d = -1; d <= 1; d += 2) {
            for (int j = i + d; j >= 0 && j < lines.length; j += d) {
                if (lines[j].isBlank()) {
                    continue;
                }
                int ind = indentOf(lines[j]);
                if (ind < indent || lines[j].trim().startsWith("- ") && ind <= indent) {
                    break;
                }
                if (ind == indent && lines[j].trim().startsWith("method:")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the ref: line at index i belongs to a - bean: step (the line above is the bean: key). */
    static boolean isBeanStep(String[] lines, int i) {
        if (lines[i].trim().startsWith("bean:")) {
            return true;
        }
        for (int j = i - 1; j >= 0; j--) {
            if (lines[j].isBlank()) {
                continue;
            }
            if (indentOf(lines[j]) < indentOf(lines[i])) {
                return lines[j].trim().matches("-?\\s*bean:\\s*");
            }
            if (lines[j].trim().startsWith("- ")) {
                return lines[j].trim().matches("-\\s*bean:\\s*");
            }
        }
        return false;
    }

    static int indentOf(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') {
            n++;
        }
        return n;
    }

    /**
     * The classes camel run resolves to a Maven dependency and downloads on demand (camel-kamelet-main's
     * camel-main-known-dependencies.properties, camel-component-known-dependencies.properties and the generated
     * camel-thirdparty-known-dependencies.properties of CAMEL-24809), so a #class:org.postgresql.ds.PGSimpleDataSource
     * bean is fine without a dependency declared even though the class is not on the CLI classpath. Matched the way the
     * runtime matches: the class name, then each enclosing package.
     */
    /**
     * Lazily loaded without a lock, on purpose: two threads that both find it null both build the same immutable-in-use
     * map from the same resources and both publish it through the volatile write; the last one wins and every caller
     * sees a complete map. A benign race, cheaper than synchronising every lookup.
     */
    private static volatile Map<String, String> knownDependencies;

    static String knownDependency(String fqcn) {
        Map<String, String> known = knownDependencies;
        if (known == null) {
            known = loadKnownDependencies(BeanRefChecks.class.getClassLoader());
            knownDependencies = known;
        }
        return findKnown(known, fqcn);
    }

    /**
     * The lookup against the mapping files of one class loader, uncached; a loader without the files answers nothing.
     */
    static String knownDependency(String fqcn, ClassLoader loader) {
        return findKnown(loadKnownDependencies(loader), fqcn);
    }

    private static Map<String, String> loadKnownDependencies(ClassLoader loader) {
        Map<String, String> known = new HashMap<>();
        {
            for (String name : new String[] {
                    "camel-main-known-dependencies.properties", "camel-component-known-dependencies.properties",
                    "camel-thirdparty-known-dependencies.properties" }) {
                try {
                    Enumeration<URL> resources = loader.getResources(name);
                    while (resources.hasMoreElements()) {
                        try (InputStream is = resources.nextElement().openStream()) {
                            Properties prop = new Properties();
                            prop.load(is);
                            for (String key : prop.stringPropertyNames()) {
                                known.put(key, prop.getProperty(key));
                            }
                        }
                    }
                } catch (Exception e) {
                    // the mapping is an optimisation of the message, not a requirement
                }
            }
        }
        return known;
    }

    private static String findKnown(Map<String, String> known, String fqcn) {
        String prefix = fqcn;
        String gav = known.get(prefix);
        while (gav == null && prefix.lastIndexOf('.') != -1) {
            prefix = prefix.substring(0, prefix.lastIndexOf('.'));
            gav = known.get(prefix);
        }
        return gav;
    }

    /**
     * A class named with its package that is neither next to the route, nor on the CLI classpath, nor one camel run
     * downloads: the wrong package (org.apache.camel.support.StringAggregationStrategy) or a missing dependency. Null
     * when the class is fine.
     */
    static String classNotFound(String fqcn, BeanDeclarations external) {
        if (external == null || external == BeanDeclarations.NONE
                || fqcn == null || fqcn.contains("{{") || fqcn.contains("${")) {
            // without the directory the class may well be next to the route: do not judge
            return null;
        }
        if (fqcn.contains("$")) {
            // Outer$Inner: camel run compiles the files next to the route as top-level classes
            String outer = fqcn.substring(0, fqcn.indexOf('$'));
            String inner = fqcn.substring(fqcn.indexOf('$') + 1);
            return "class " + fqcn + " is an inner class of " + outer + ": a bean type must be a top-level class, move "
                   + inner + " to its own file " + inner + ".java next to the route and write #class:" + inner;
        }
        if (!fqcn.contains(".")) {
            return null;
        }
        String simple = fqcn.substring(fqcn.lastIndexOf('.') + 1);
        if (external != null && external.javaClasses().containsKey(simple.toLowerCase(Locale.ROOT))) {
            return null;
        }
        try {
            Class.forName(fqcn, false, SourceValidator.class.getClassLoader());
            return null;
        } catch (Throwable e) {
            // not on the classpath
        }
        if (knownDependency(fqcn) != null) {
            // camel run downloads the dependency for this class; the runtime and the validator must agree
            return null;
        }
        String hint = "";
        if (simple.endsWith("AggregationStrategy") && !fqcn.startsWith("org.apache.camel.processor.aggregate.")) {
            String candidate = "org.apache.camel.processor.aggregate." + simple;
            try {
                Class.forName(candidate, false, SourceValidator.class.getClassLoader());
                hint = " (did you mean " + candidate + "?)";
            } catch (Throwable e) {
                // not a built-in strategy
            }
        }
        if (hint.isEmpty()) {
            hint = " (check the package name; a class of your own goes in a .java file next to the route or under src/main/java; a class from"
                   + " another library needs its dependency declared, camel.jbang.dependencies=<groupId>:<artifactId>:<version>"
                   + " in application.properties or --dep on camel run)";
        }
        return "class " + fqcn + " was not found" + hint;
    }

    static void addUndeclared(List<String> msgs, int i, String option, String ref, BeanDeclarations external) {
        String fqcn = external != null ? external.javaClasses().get(ref.toLowerCase(Locale.ROOT)) : null;
        if (fqcn != null) {
            String simple = fqcn.substring(fqcn.lastIndexOf('.') + 1);
            msgs.add("Line " + (i + 1) + ": " + option + ": bean '" + ref + "' is not declared: " + simple
                     + ".java is in the directory, but a Java class is not a bean until it is declared; add\n"
                     + "- beans:\n  - name: " + ref + "\n    type: \"#class:" + fqcn + "\"\n"
                     + (option.startsWith("${bean:")
                             ? "" : "or reference the class directly: " + option + ": \"#class:" + fqcn + "\""));
        } else {
            msgs.add("Line " + (i + 1) + ": " + option + ": bean '" + ref + "' is not declared in this file or its"
                     + " directory: declare it under - beans: (name: " + ref
                     + ", type: \"#class:<fully qualified class>\")"
                     + (option.startsWith("${bean:")
                             ? "" : ", or reference the class directly with #class:<fully qualified class>"));
        }
    }

    /** The endpoint URIs of a YAML route (uri plus a parameters: map) checked against the catalog. */
    /** Components whose endpoint path is a file next to the route (a stylesheet, a template). */
    static final Set<String> RESOURCE_SCHEMES
            = Set.of("xslt", "xslt-saxon", "velocity", "freemarker", "mustache", "jslt", "thymeleaf", "string-template",
                    "chunk", "language");

    /**
     * An xslt:stylesheets/x.xsl (or velocity, freemarker...) whose file is not in the directory fails when the route
     * starts; with camel run the files next to the route are on the classpath root, so the endpoint names the file
     * without a folder. Says what is missing and, when a file of that name is in the directory, the endpoint to write.
     */
    public static List<String> validateResourceRefs(String content, Path directory) {
        List<String> errors = new ArrayList<>();
        if (content == null || directory == null || !Files.isDirectory(directory)) {
            return errors;
        }
        String[] lines = content.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            // the uri as YAML reads it, in single quotes too (CAMEL-28477)
            String uri = YamlLines.endpointUri(lines[i]);
            if (uri == null) {
                continue;
            }
            int colon = uri.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String scheme = uri.substring(0, colon);
            if (!RESOURCE_SCHEMES.contains(scheme)) {
                continue;
            }
            String path = uri.substring(colon + 1);
            if (path.startsWith("//")) {
                path = path.substring(2);
            }
            int q = path.indexOf('?');
            if (q >= 0) {
                path = path.substring(0, q);
            }
            if (scheme.equals("language")) {
                // language:xpath:resource:classpath:foo.xpath or language:xslt:file:foo.xsl
                int c = path.indexOf(':');
                if (c < 0) {
                    continue;
                }
                path = path.substring(c + 1);
                if (path.startsWith("resource:")) {
                    path = path.substring("resource:".length());
                } else {
                    continue;
                }
            }
            if (path.contains("${") || path.contains("$simple{") || path.contains("{{")) {
                continue; // a toD: xslt:${header.name}.xsl is resolved for each message, a {{placeholder}} at startup
            }
            if (path.startsWith("file:")) {
                path = path.substring("file:".length());
            } else if (path.startsWith("classpath:")) {
                path = path.substring("classpath:".length());
            } else if (path.contains(":") || path.startsWith("{{") || path.isBlank()) {
                continue; // http:, ref:, bean:, a placeholder
            }
            String base = path.substring(path.lastIndexOf('/') + 1);
            boolean exists;
            boolean baseExists;
            try {
                exists = Files.exists(directory.resolve(path));
                baseExists = !base.isEmpty() && Files.exists(directory.resolve(base));
            } catch (InvalidPathException e) {
                // a name with a character no file name can have (a NUL written as an escape in a uri in double
                // quotes): the check of the file is left out rather than the whole validation
                continue;
            }
            if (exists) {
                continue;
            }
            String hint;
            if (baseExists) {
                hint = " (the directory has " + base + ": the files next to the route are found by name, write "
                       + scheme + ":" + base + ")";
            } else {
                hint = " (add the file next to the route files and name it by file name alone: " + scheme + ":<name>)";
            }
            errors.add("Line " + (i + 1) + ": " + scheme + ": the file " + path + " does not exist in the directory"
                       + hint);
        }
        validateExpressionResourceRefs(lines, directory, errors);
        return errors;
    }

    /** The languages whose text is a script that returns a value (a returned 'resource:...' string stays text). */
    private static final Set<String> SCRIPT_LANGUAGES = Set.of("groovy", "jq", "js", "javascript", "python", "mvel",
            "java", "spel", "jactl", "quickjs", "datasonnet");
    /** A quoted resource:... literal inside a script: the script returns that text. */
    private static final Pattern QUOTED_RESOURCE_LITERAL
            = Pattern.compile("['\"](resource:(?:classpath:|file:|ref:|bean:)?[^'\"\\\\\\s]+)['\"]");
    /** The expression: entry of a flow mapping, groovy: {expression: "...", resolveResource: true}. */
    private static final Pattern FLOW_EXPRESSION
            = Pattern.compile("[{,]\\s*expression\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^']|'')*'|[^,}]*)");
    private static final Pattern FLOW_RESOLVE_RESOURCE = Pattern.compile("[{,]\\s*resolveResource\\s*:\\s*true\\b");

    /**
     * A script (groovy, jq, ...) that returns 'resource:file:x' returns that text: the resource: prefix is resolved on
     * the expression text, never on a returned value, so the next step gets 24 characters instead of the file
     * (CAMEL-24882). Says to add resolveResource: true (CAMEL-24884) and return the name without a scheme, or to use
     * constant/simple. With resolveResource: true, a returned name with a scheme fails (CAMEL-25982): says to drop it.
     * Only the script is read: the value of the language key, or of its expression: key. A resource: value under
     * another key, such as the wrong key resource:, is not a script that returns it: the schema check names that key
     * (CAMEL-27146).
     */
    static List<String> validateReturnedResourceLiterals(String content) {
        List<String> errors = new ArrayList<>();
        if (content == null) {
            return errors;
        }
        String[] lines = content.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.startsWith("#")) {
                continue;
            }
            int colon = trimmed.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = trimmed.substring(0, colon).replaceFirst("^- ", "");
            if (!SCRIPT_LANGUAGES.contains(key)) {
                continue;
            }
            int indent = YamlLines.countLeadingSpaces(lines[i]);
            String inline = trimmed.substring(colon + 1).trim();
            // the script: the inline value (a block scalar goes on in the lines under the key), a flow mapping's
            // expression: entry, or, when the key has no value, the expression: option under it
            StringBuilder block = new StringBuilder();
            boolean resolves = false;
            boolean options = inline.isEmpty() || inline.startsWith("#");
            if (inline.startsWith("{")) {
                Matcher e = FLOW_EXPRESSION.matcher(inline);
                if (e.find()) {
                    block.append(stripYamlQuotes(e.group(1).trim())).append('\n');
                }
                resolves = FLOW_RESOLVE_RESOURCE.matcher(inline).find();
            } else if (!options) {
                block.append(stripYamlQuotes(inline)).append('\n');
            }
            boolean inScript = !options && !inline.startsWith("{");
            int optionIndent = -1;
            int end = i;
            for (int j = i + 1; j < lines.length; j++) {
                if (lines[j].isBlank()) {
                    continue;
                }
                int lineIndent = YamlLines.countLeadingSpaces(lines[j]);
                if (lineIndent <= indent) {
                    break;
                }
                end = j;
                String t = lines[j].trim();
                if (options && (optionIndent < 0 || lineIndent <= optionIndent)) {
                    // an option of the language: only expression: holds the script, its block scalar goes on below
                    optionIndent = lineIndent;
                    if (t.startsWith("resolveResource:") && t.substring(16).trim().startsWith("true")) {
                        resolves = true;
                    }
                    inScript = t.startsWith("expression:");
                    if (inScript) {
                        block.append(stripYamlQuotes(t.substring(11).trim())).append('\n');
                    }
                } else if (inScript) {
                    block.append(t).append('\n');
                }
            }
            Matcher m = QUOTED_RESOURCE_LITERAL.matcher(block);
            if (resolves) {
                while (m.find()) {
                    String literal = m.group(1);
                    String plain = withoutScheme(literal);
                    if (!plain.equals(literal)) {
                        errors.add("Line " + (i + 1) + ": " + key + ": with resolveResource: true the script must return"
                                   + " the name without a scheme, '" + plain + "' instead of '" + literal + "': a name"
                                   + " with a scheme fails. It is loaded from the classpath, where camel run puts the"
                                   + " files given on the command line and export puts src/main/resources");
                        break;
                    }
                }
                i = end;
                continue;
            }
            if (m.find()) {
                String literal = m.group(1);
                errors.add("Line " + (i + 1) + ": " + key + ": the script returns the text '" + literal + "', not the"
                           + " file: the resource: prefix is resolved on an expression's text, never on a value it"
                           + " returns. Add resolveResource: true under " + key + ": and return the name without a"
                           + " scheme, '" + withoutScheme(literal) + "', to load the resource the result names from the"
                           + " classpath (camel run puts the files given on the command line there), or set the body"
                           + " with constant: \"" + literal + "\" (simple: \"resource:file:${...}\" for a name chosen"
                           + " per message)");
            }
            i = end;
        }
        return errors;
    }

    /** resource:file:order.json -> resource:order.json, the form resolveResource: true loads. */
    private static String withoutScheme(String literal) {
        String name = literal.substring(9);
        for (String scheme : new String[] { "classpath:", "file:", "ref:", "bean:" }) {
            if (name.startsWith(scheme)) {
                return "resource:" + name.substring(scheme.length());
            }
        }
        return literal;
    }

    private static String stripYamlQuotes(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            // a double-quoted YAML scalar: \" is a quote of the script
            return value.substring(1, value.length() - 1).replace("\\\"", "\"");
        }
        if (value.length() >= 2 && value.startsWith("'") && value.endsWith("'")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    /** resource:classpath:x or resource:file:x as the value of an expression (groovy, xslt, ...) or an option. */
    private static final Pattern RESOURCE_REF_PATTERN = Pattern.compile("resource:(classpath|file):([^\"'\\s?&,]+)");

    /**
     * A resource:classpath:x or resource:file:x in an expression whose file is not in the directory fails when the
     * route starts (camel run looks a resource up next to the route files, CAMEL-24852). Says what is missing and, when
     * a file of that name is elsewhere in the directory, the reference to write.
     */
    static void validateExpressionResourceRefs(String[] lines, Path directory, List<String> errors) {
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.trim().startsWith("#")) {
                continue;
            }
            Matcher m = RESOURCE_REF_PATTERN.matcher(line);
            while (m.find()) {
                String scheme = m.group(1);
                String path = m.group(2);
                if (path.startsWith("//")) {
                    path = path.substring(2);
                }
                if (path.startsWith("{{") || path.contains("${")) {
                    continue; // a placeholder
                }
                String base = path.substring(path.lastIndexOf('/') + 1);
                boolean exists = Files.exists(directory.resolve(path));
                if (!exists && !path.startsWith("/")) {
                    String hint = !base.isEmpty() && !base.equals(path) && Files.exists(directory.resolve(base))
                            ? " (the directory has " + base + ": write resource:" + scheme + ":" + base + ")"
                            : " (add the file next to the route files)";
                    errors.add("Line " + (i + 1) + ": resource:" + scheme + ":" + path
                               + ": the file does not exist in the directory" + hint);
                }
            }
        }
    }

}
