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

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.networknt.schema.Error;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.assist.Diagnostic;
import org.apache.camel.dsl.jbang.assist.EndpointChecks;
import org.apache.camel.dsl.jbang.assist.HeaderPropertyMixups;
import org.apache.camel.dsl.jbang.assist.ProjectRoutes;
import org.apache.camel.dsl.jbang.assist.SimpleChecks;
import org.apache.camel.dsl.jbang.assist.YamlLines;
import org.apache.camel.dsl.jbang.run.common.CatalogLoader;
import org.apache.camel.dsl.yaml.validator.ProjectFacts;
import org.apache.camel.dsl.yaml.validator.YamlPointerLines;
import org.apache.camel.dsl.yaml.validator.YamlValidator;
import org.snakeyaml.engine.v2.nodes.Node;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.events.Event;

import static org.apache.camel.dsl.jbang.core.commands.ai.JavaChecks.JAVA_CLASS_PATTERN;
import static org.apache.camel.dsl.jbang.core.commands.ai.JavaChecks.JAVA_PACKAGE_PATTERN;
import static org.apache.camel.dsl.jbang.core.commands.ai.JavaChecks.publicMethodNames;
import static org.apache.camel.dsl.jbang.core.commands.ai.JavaChecks.withSiblingClassHints;

/**
 * Validates integration source files the way the Camel TUI's editor does on save, before an AI agent writes them: Camel
 * YAML DSL against the YAML DSL schema (unknown or misspelled options, wrong structure), then the endpoint URIs and
 * simple expressions in it against the catalog; a .properties file line by line against the catalog of {@code camel.*}
 * options. Every message names the line so the agent can fix the file.
 */
public final class SourceValidator {

    /** The code of the diagnostics of the source validator. */
    public static final String CODE = "source";

    private static final String BUILTIN_VERSION = new DefaultCamelCatalog().getCatalogVersion();
    private static volatile YamlValidator yamlValidator;
    /** The schema validators of other Camel versions, by version (CAMEL-24711). */
    private static final Map<String, YamlValidator> VERSION_VALIDATORS = new ConcurrentHashMap<>();

    private SourceValidator() {
    }

    /** Whether the file has a validator: YAML routes and .properties files do, other files have none. */
    public static boolean isValidatableFile(String fileName) {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        return name.endsWith(".yaml") || name.endsWith(".yml") || name.endsWith(".properties")
                || name.endsWith(".java") || name.endsWith(".xsl") || name.endsWith(".xslt") || name.endsWith(".xml");
    }

    /** The names Citrus runs as a YAML test: name.citrus.yaml, name.citrus.it.yaml, name.citrus-test.yaml... */
    private static final Pattern CITRUS_TEST = Pattern.compile(".+\\.citrus(?:[.-][^/\\\\]+)?\\.ya?ml");

    /**
     * Whether the file is a Citrus test, such as test/orders.citrus.it.yaml: camel test run runs it, and no integration
     * loads it. It is YAML of its own, not a Camel route, so it is checked against the test schema of Citrus
     * ({@link CitrusTestChecks}).
     */
    public static boolean isCitrusTest(String fileName) {
        return fileName != null && CITRUS_TEST.matcher(fileName.toLowerCase(Locale.ROOT)).matches();
    }

    /**
     * Validates source by file type: Camel YAML DSL for .yaml/.yml files (a Citrus test against the test schema of
     * Citrus), Camel options for .properties files. Other file types have no validation and yield no messages.
     *
     * @param  fileName          the file name; its extension picks the checks
     * @param  content           the source
     * @param  catalog           the catalog of the Camel version the source is for (required: every check that is not
     *                           the schema reads it)
     * @param  extraPropertyLine an extra check for a properties line the catalog does not know (Spring Boot
     *                           properties), returning the message or null; may be null
     * @return                   the messages, empty when the source is valid
     */
    public static List<String> validate(
            String fileName, String content, CamelCatalog catalog, Function<String, String> extraPropertyLine) {
        return validate(fileName, content, catalog, extraPropertyLine, null);
    }

    /**
     * The messages of {@link #validate(String, String, CamelCatalog, Function)} as diagnostics: errors of code
     * {@code source}, each with the range of its line it is about (the option, endpoint or expression the message
     * names, else the line), for an editor to underline.
     */
    public static List<Diagnostic> diagnostics(
            String fileName, String content, CamelCatalog catalog, Function<String, String> extraPropertyLine) {
        List<Diagnostic> answer = new ArrayList<>();
        for (String msg : validate(fileName, content, catalog, extraPropertyLine)) {
            answer.add(Diagnostic.parse(msg, Diagnostic.Severity.ERROR, CODE));
        }
        return Diagnostic.locate(answer, content);
    }

    /**
     * As {@link #validate(String, String, CamelCatalog, Function)}, and when the directory is given also checks that
     * every bean the YAML refers to is declared: in the file, in a sibling YAML file, or by a Java class in the
     * directory annotated with {@code @BindToRegistry} (CAMEL-24698).
     */
    public static List<String> validate(
            String fileName, String content, CamelCatalog catalog, Function<String, String> extraPropertyLine,
            Path directory) {
        return validate(fileName, content, catalog, extraPropertyLine, directory, null);
    }

    /**
     * As {@link #validate(String, String, CamelCatalog, Function, Path)}, with the YAML DSL schema validator to use:
     * one built for the schema of another Camel version, or null for the schema of the catalog's version.
     */
    public static List<String> validate(
            String fileName, String content, CamelCatalog catalog, Function<String, String> extraPropertyLine,
            Path directory, YamlValidator schemaValidator) {
        return validate(fileName, content, catalog, extraPropertyLine, directory, schemaValidator, true);
    }

    /**
     * As {@link #validate(String, String, CamelCatalog, Function, Path, YamlValidator)}, telling whether to check that
     * the direct: and seda: endpoints the YAML sends to are consumed. A write leaves it out: the consuming route is
     * often a file not written yet, and two files that call each other could never be written (CAMEL-24955).
     */
    public static List<String> validate(
            String fileName, String content, CamelCatalog catalog, Function<String, String> extraPropertyLine,
            Path directory, YamlValidator schemaValidator, boolean checkConsumers) {
        return validate(fileName, content, catalog, extraPropertyLine, directory, schemaValidator, checkConsumers, false);
    }

    /**
     * As {@link #validate(String, String, CamelCatalog, Function, Path, YamlValidator, boolean)}, telling whether the
     * project runs on Spring Boot: an option its starters add to a camel.* group is then not a problem of a .properties
     * file.
     */
    public static List<String> validate(
            String fileName, String content, CamelCatalog catalog, Function<String, String> extraPropertyLine,
            Path directory, YamlValidator schemaValidator, boolean checkConsumers, boolean springBoot) {
        Objects.requireNonNull(catalog, "catalog");
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (isCitrusTest(name)) {
            // a Citrus test is not a route: checked as one, a new test was refused ("a Camel YAML file is a list of
            // entries"), and a local model then wrote a route in its place (test-citrus-orders of the benchmark).
            // Checked for its YAML syntax only, a test with actions Citrus does not have was written, and camel test
            // run then failed on it: so the test schema of Citrus checks it too
            List<String> syntax = validateYamlSyntax(content);
            return syntax.isEmpty() ? CitrusTestChecks.validate(content, directory, fileName) : syntax;
        }
        if (name.endsWith(".yaml") || name.endsWith(".yml")) {
            // a rest binding to an OpenAPI specification hides the verb, and the specification is a file beside the
            // route: read it, so that a GET operation is known to carry no body (CAMEL-24844), and with the REST binding
            // mode of the properties, whether a Map sent or returned over REST is written for the route (CAMEL-25762);
            // and what a running integration of the file saw at the endpoints of its routes (CAMEL-25750)
            ProjectFacts facts = ValidatorFacts.read(fileName, content, directory);
            List<String> msgs = validateCamelYaml(content, catalog, schemaValidator, facts);
            if (name.endsWith(".kamelet.yaml") || name.endsWith(".kamelet.yml")) {
                // the shape of a Kamelet file, which the schema of a route file does not know
                List<String> shape = KameletChecks.validateKameletFile(content);
                if (!shape.isEmpty()) {
                    msgs = new ArrayList<>(msgs);
                    msgs.addAll(shape);
                }
            }
            if (msgs.isEmpty()) {
                // the kamelet: endpoints against the Kamelet catalog and the project's own Kamelets
                msgs = new ArrayList<>(KameletChecks.validateYaml(content, directory, checkConsumers));
            }
            if (directory != null && msgs.isEmpty()) {
                msgs = new ArrayList<>(msgs);
                BeanDeclarations declarations = BeanDeclarations.scan(directory, fileName);
                msgs.addAll(validateYamlBeanRefs(content, declarations, catalog));
                msgs.addAll(validateResourceRefs(content, directory));
                msgs.addAll(GroovyImportChecks.validateYamlGroovyImports(content, null, declarations.javaClasses()));
                // a rest-openapi call with no header for a path parameter of its operation (CAMEL-24992)
                msgs.addAll(OpenApiPathParams.validate(content, directory));
                // an insert-or-update in the dialect of another database than the datasource (CAMEL-25557)
                msgs.addAll(SqlDialectChecks.validate(content, directory));
                // a route id that a route in another file of the project has: Camel does not start
                msgs.addAll(duplicateRouteIds(fileName, content, catalog, directory));
                if (checkConsumers) {
                    // a direct: or seda: endpoint no route of the application consumes (CAMEL-24955)
                    msgs.addAll(EndpointConsumerChecks.validateYamlConsumers(content, directory, fileName, catalog));
                }
            }
            if (msgs.isEmpty()) {
                // a header read where the route keeps the name in an exchange property, or the reverse (CAMEL-25516),
                // and a header copied to itself that nothing sets
                msgs = new ArrayList<>(HeaderPropertyMixups.validate(content, facts));
                // an sftp or ftp endpoint without a login, next to one of the same server with one
                msgs.addAll(RemoteFileLogins.validate(content, catalog, directory, fileName));
            }
            // an option at the column of its EIP: the lines to write, which a model copies (the words it does not,
            // CAMEL-25556)
            msgs = IndentLines.withLines(msgs, content);
            // a constant with ${...}: the lines with simple: in its place, which the write tool can also apply when the
            // same content comes a third time (CAMEL-26825)
            msgs = ConstantLines.withLines(msgs, content);
            // a variable of a Citrus test, which Camel does not resolve (CAMEL-28417)
            msgs = withCitrusVariables(msgs, fileName, content, directory);
            return KameletChecks.withTemplateHints(name, content, msgs);
        }
        if (name.endsWith(".properties")) {
            // a variable of a Citrus test is a note there, not an error (CitrusVariableChecks#notes)
            return PropertiesChecks.validateProperties(content, catalog, extraPropertyLine, springBoot);
        }
        if (name.endsWith(".java")) {
            List<String> msgs = JavaChecks.validateJava(fileName, content, directory);
            if (directory != null && !msgs.isEmpty()) {
                msgs = withSiblingClassHints(msgs, BeanDeclarations.scan(directory, fileName));
            }
            // what the compiler cannot see: the endpoint uris and simple expressions inside the strings (CAMEL-25208)
            return withCitrusVariables(withRouteChecks(msgs, fileName, content, catalog, directory, checkConsumers),
                    fileName, content, directory);
        }
        if (name.endsWith(".xsl") || name.endsWith(".xslt")) {
            return validateXslt(content);
        }
        if (name.endsWith(".xml")) {
            List<String> msgs = validateXml(content);
            // a well formed file of the XML DSL: its routes against the XML DSL and the catalog (CAMEL-25208)
            return msgs.isEmpty()
                    ? withCitrusVariables(withRouteChecks(msgs, fileName, content, catalog, directory, checkConsumers),
                            fileName, content, directory)
                    : msgs;
        }
        return List.of();
    }

    /**
     * Adds the errors of the Camel checks of a Java or XML DSL source ({@link RouteAssist}) to the messages, leaving
     * out one on a line that already has a message.
     */
    private static List<String> withRouteChecks(
            List<String> msgs, String fileName, String content, CamelCatalog catalog, Path directory,
            boolean checkConsumers) {
        if (!RouteAssist.supports(fileName, content)) {
            return msgs;
        }
        List<String> answer = new ArrayList<>(msgs);
        Set<String> linesWithMessages = new HashSet<>();
        for (String m : msgs) {
            Matcher lm = MESSAGE_LINE.matcher(m);
            if (lm.find()) {
                linesWithMessages.add(lm.group(1));
            }
        }
        for (Diagnostic d : RouteAssist.diagnostics(fileName, content, catalog, directory,
                RouteAssist.javaSources(directory), checkConsumers && directory != null)) {
            if (d.severity() == Diagnostic.Severity.ERROR && !linesWithMessages.contains(Integer.toString(d.line()))) {
                answer.add(d.format());
            }
        }
        return answer;
    }

    private static final Pattern MESSAGE_LINE = Pattern.compile("^Line (\\d+)\\b");

    /**
     * Adds the variables of a Citrus test that Camel does not resolve ({@link CitrusVariableChecks}) to the messages.
     */
    private static List<String> withCitrusVariables(
            List<String> msgs, String fileName, String content, Path directory) {
        List<String> citrus = CitrusVariableChecks.validate(fileName, content, directory);
        if (citrus.isEmpty()) {
            return msgs;
        }
        List<String> answer = new ArrayList<>(msgs);
        answer.addAll(citrus);
        return answer;
    }

    /**
     * Validates Camel YAML DSL source: the YAML DSL schema first, then endpoint URIs and simple expressions against the
     * catalog. The schema is the one of the catalog's Camel version: the CLI's own, or for a catalog of another version
     * the schema read from the {@code camel-yaml-dsl} jar of that version. Returns the messages, empty when the source
     * is valid.
     */
    public static List<String> validateCamelYaml(String content, CamelCatalog catalog) {
        return validateCamelYaml(content, catalog, null);
    }

    /**
     * As {@link #validateCamelYaml(String, CamelCatalog)} with the schema validator to use, null for the one of the
     * catalog's version.
     */
    public static List<String> validateCamelYaml(String content, CamelCatalog catalog, YamlValidator schemaValidator) {
        return validateCamelYaml(content, catalog, schemaValidator, Set.of());
    }

    /**
     * As {@link #validateCamelYaml(String, CamelCatalog, YamlValidator)} with the endpoints known to deliver no body,
     * such as the {@code direct:} endpoint of a GET operation of an OpenAPI specification the file binds to.
     */
    public static List<String> validateCamelYaml(
            String content, CamelCatalog catalog, YamlValidator schemaValidator, Set<String> bodylessEndpoints) {
        return validateCamelYaml(content, catalog, schemaValidator, new ProjectFacts(bodylessEndpoints, Map.of(), null));
    }

    /**
     * As {@link #validateCamelYaml(String, CamelCatalog, YamlValidator)} with what the files beside the route say: the
     * OpenAPI operations the file uses and the REST binding mode of the project (CAMEL-25762).
     */
    public static List<String> validateCamelYaml(
            String content, CamelCatalog catalog, YamlValidator schemaValidator, ProjectFacts facts) {
        List<String> msgs = new ArrayList<>();
        if (content == null || content.isBlank()) {
            return msgs;
        }
        if (validateYamlSchema(content, catalog, schemaValidator, facts, msgs)) {
            msgs.addAll(validateYamlCatalog(content, catalog));
        }
        return msgs;
    }

    /**
     * The schema half of {@link #validateCamelYaml(String, CamelCatalog)}: the YAML DSL schema of the catalog's Camel
     * version, without the catalog checks. For a sample that is right for its version but uses what the catalog cannot
     * know (a custom step, a header a component sets at runtime).
     */
    public static List<String> validateYamlSchema(String content, CamelCatalog catalog) {
        Objects.requireNonNull(catalog, "catalog");
        List<String> msgs = new ArrayList<>();
        if (content != null && !content.isBlank()) {
            validateYamlSchema(content, catalog, null, msgs);
        }
        return msgs;
    }

    /** Adds the schema errors to msgs; false when the YAML could not be checked at all (no schema, not YAML). */
    private static boolean validateYamlSchema(
            String content, CamelCatalog catalog, YamlValidator schemaValidator, List<String> msgs) {
        return validateYamlSchema(content, catalog, schemaValidator, ProjectFacts.NONE, msgs);
    }

    private static boolean validateYamlSchema(
            String content, CamelCatalog catalog, YamlValidator schemaValidator, ProjectFacts facts,
            List<String> msgs) {
        YamlValidator validator;
        try {
            validator = schemaValidator != null ? schemaValidator : yamlValidator(catalog);
        } catch (Exception e) {
            msgs.add("Cannot validate against the YAML DSL schema of Camel " + catalog.getCatalogVersion() + ": "
                     + e.getMessage());
            return false;
        }
        try {
            msgs.addAll(formatSchemaErrors(validator.validate(content, facts), content));
            return true;
        } catch (Exception e) {
            msgs.add("Invalid YAML: " + e.getMessage());
            return false;
        }
    }

    /**
     * The schema validator of the catalog's Camel version: the CLI's own when the catalog is the built-in one, else one
     * for the schema of the version the catalog was loaded for (CAMEL-24711), built once per version.
     */
    static YamlValidator yamlValidator(CamelCatalog catalog) throws Exception {
        String version = catalog.getCatalogVersion();
        if (version == null || version.equals(BUILTIN_VERSION)) {
            return yamlValidator();
        }
        YamlValidator v = VERSION_VALIDATORS.get(version);
        if (v == null) {
            synchronized (VERSION_VALIDATORS) {
                v = VERSION_VALIDATORS.get(version);
                if (v == null) {
                    String schema = CatalogLoader.loadYamlDslSchema(null, version, false, true);
                    if (schema == null) {
                        return yamlValidator();
                    }
                    v = new YamlValidator(false, schema, catalog);
                    v.init();
                    VERSION_VALIDATORS.put(version, v);
                }
            }
        }
        return v;
    }

    /**
     * The catalog checks of a YAML route without the schema: endpoint URIs and Simple expressions. For a caller that
     * has already validated the schema (the CLI, the schema tool).
     */
    public static List<String> validateYamlCatalog(String content, CamelCatalog catalog) {
        List<String> msgs = new ArrayList<>();
        if (content == null || content.isBlank()) {
            return msgs;
        }
        msgs.addAll(StructureChecks.validateTopLevelOrder(content));
        msgs.addAll(validateYamlEndpoints(content, catalog));
        msgs.addAll(validateYamlSimple(content, catalog));
        msgs.addAll(BeanRefChecks.validateReturnedResourceLiterals(content));
        msgs.addAll(JsonPathChecks.validateYamlJsonPath(content, catalog));
        msgs.addAll(GroupedExchangeChecks.validateYaml(content));
        msgs.addAll(validateKnownHeaders(content, catalog));
        msgs.addAll(validateBeanTypes(content));
        return msgs;
    }

    static YamlValidator yamlValidator() throws Exception {
        YamlValidator v = yamlValidator;
        if (v == null) {
            synchronized (SourceValidator.class) {
                v = yamlValidator;
                if (v == null) {
                    v = new YamlValidator();
                    v.init();
                    yamlValidator = v;
                }
            }
        }
        return v;
    }

    private static final Pattern BIND_TO_REGISTRY_PATTERN
            = Pattern.compile("@BindToRegistry(?:\\s*\\(\\s*(?:value\\s*=\\s*)?\"([^\"]+)\"\\s*\\))?");

    /**
     * What the directory declares: bean names from sibling YAML files and Java classes annotated with
     * {@code @BindToRegistry}, plus the Java classes present (simple name to fully qualified name), so that a reference
     * to an unregistered class can name the fix.
     */
    public record BeanDeclarations(Set<String> names, Map<String, String> javaClasses, Map<String, String> javaSignatures,
            Map<String, Integer> javaPublicMethods, Map<String, List<String>> javaPublicMethodNames) {

        public BeanDeclarations(Set<String> names, Map<String, String> javaClasses, Map<String, String> javaSignatures) {
            this(names, javaClasses, javaSignatures, Map.of(), Map.of());
        }

        public BeanDeclarations(Set<String> names, Map<String, String> javaClasses, Map<String, String> javaSignatures,
                                Map<String, Integer> javaPublicMethods) {
            this(names, javaClasses, javaSignatures, javaPublicMethods, Map.of());
        }

        public static final BeanDeclarations NONE = new BeanDeclarations(Set.of(), Map.of(), Map.of());

        public BeanDeclarations(Set<String> names, Map<String, String> javaClasses) {
            this(names, javaClasses, Map.of());
        }

        /** Scans the directory, leaving out the file being validated (its own declarations come from the content). */
        public static BeanDeclarations scan(Path directory, String excludeFile) {
            Set<String> names = new HashSet<>();
            Map<String, String> classes = new LinkedHashMap<>();
            Map<String, String> signatures = new LinkedHashMap<>();
            Map<String, Integer> publicMethods = new LinkedHashMap<>();
            Map<String, List<String>> publicMethodNamesByClass = new LinkedHashMap<>();
            if (directory == null || !Files.isDirectory(directory)) {
                return NONE;
            }
            Path excluded = excludeFile != null ? directory.resolve(excludeFile).normalize() : null;
            try (var stream = Files.list(directory)) {
                List<Path> files = new ArrayList<>(stream.filter(Files::isRegularFile).toList());
                // a class of the project may also sit in the Maven layout, src/main/java/<package>/<Class>.java, which
                // camel run --source-dir compiles too: without it a bean of that class was refused as not found
                addMavenFiles(directory.resolve("src/main/java"), ".java", files);
                // and the YAML in src/main/resources, which camel run --source-dir loads as well (it loads the whole
                // directory): a model that put the class in src/main/java wrote beans.yaml there, 6 times out of 8 in
                // a benchmark night, and each reference to the bean was then refused as not declared
                addMavenFiles(directory.resolve("src/main/resources"), ".yaml", files);
                addMavenFiles(directory.resolve("src/main/resources"), ".yml", files);
                for (Path p : files) {
                    String fn = p.getFileName().toString();
                    if (p.normalize().equals(excluded)) {
                        continue;
                    }
                    String lower = fn.toLowerCase(Locale.ROOT);
                    try {
                        if (lower.endsWith(".yaml") || lower.endsWith(".yml")) {
                            names.addAll(declaredBeans(Files.readString(p)));
                        } else if (lower.endsWith(".java")) {
                            String src = Files.readString(p);
                            Matcher cm = JAVA_CLASS_PATTERN.matcher(src);
                            Matcher pm = JAVA_PACKAGE_PATTERN.matcher(src);
                            String pkg = pm.find() ? pm.group(1) + "." : "";
                            if (cm.find()) {
                                String simple = cm.group(1);
                                classes.put(simple.toLowerCase(Locale.ROOT), pkg + simple);
                                // the class declaration up to its body: what it extends and implements
                                int brace = src.indexOf('{', cm.start());
                                signatures.put(simple.toLowerCase(Locale.ROOT),
                                        brace > 0 ? src.substring(cm.start(), brace) : src.substring(cm.start()));
                                List<String> methodNames = publicMethodNames(src, simple);
                                publicMethods.put(simple.toLowerCase(Locale.ROOT), methodNames.size());
                                publicMethodNamesByClass.put(simple.toLowerCase(Locale.ROOT), methodNames);
                                Matcher bm = BIND_TO_REGISTRY_PATTERN.matcher(src);
                                while (bm.find()) {
                                    String n = bm.group(1);
                                    names.add(n != null ? n : Character.toLowerCase(simple.charAt(0)) + simple.substring(1));
                                }
                            }
                        }
                    } catch (IOException e) {
                        // unreadable sibling: nothing to learn from it
                    }
                }
            } catch (IOException e) {
                return NONE;
            }
            return new BeanDeclarations(names, classes, signatures, publicMethods, publicMethodNamesByClass);
        }

        /** Adds the files with the suffix in a directory of the Maven layout, subdirectories included, if it exists. */
        private static void addMavenFiles(Path dir, String suffix, List<Path> files) throws IOException {
            if (Files.isDirectory(dir)) {
                try (var walk = Files.walk(dir)) {
                    walk.filter(Files::isRegularFile).filter(q -> q.getFileName().toString().endsWith(suffix))
                            .forEach(files::add);
                }
            }
        }
    }

    /**
     * The routes of the content whose id a route in another YAML or XML file of the project has. camel run --source-dir
     * loads every file of the directory, and Camel does not start with two routes of one id ("Duplicate route ids
     * detected"). A model asked to declare a bean in beans.yaml copied the route there too: the write went ahead, the
     * restart failed, and the model ran camel_run again until its calls ran out.
     */
    static List<String> duplicateRouteIds(String fileName, String content, CamelCatalog catalog, Path directory) {
        // the id of each route of the content, with its line
        Map<String, Integer> ids = new LinkedHashMap<>();
        try {
            for (ProjectRoutes.Route r : ProjectRoutes.parse(fileName, content, catalog)) {
                if ("route".equals(r.kind()) && r.id() != null && !r.id().isBlank()) {
                    ids.putIfAbsent(r.id(), r.line());
                }
            }
        } catch (RuntimeException e) {
            return List.of();
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        Path self = directory.resolve(fileName).normalize();
        List<String> msgs = new ArrayList<>();
        for (Path p : AuthoringTools.projectFiles(directory)) {
            String rel = AuthoringTools.relativePath(directory, p);
            String type = AuthoringTools.fileType(rel);
            if (p.normalize().equals(self) || !("yaml".equals(type) || "xml".equals(type))
                    || !"route".equals(AuthoringTools.fileKind(p, rel, type))) {
                continue;
            }
            try {
                for (ProjectRoutes.Route r : ProjectRoutes.parse(rel, Files.readString(p), catalog)) {
                    Integer line = "route".equals(r.kind()) && r.id() != null ? ids.remove(r.id()) : null;
                    if (line != null) {
                        msgs.add("Line " + line + ": route id '" + r.id() + "' is already the id of a route in " + rel
                                 + ", and Camel does not start with two routes of one id (camel run loads every file of"
                                 + " the directory): change the route in " + rel + " rather than adding a copy here, or"
                                 + " give this route another id");
                    }
                }
            } catch (IOException | RuntimeException e) {
                // an unreadable or unparsable file has no route to compare
            }
        }
        return msgs;
    }

    /**
     * Whether the expression whose language key is on the given line of a YAML route is evaluated as a predicate by the
     * EIP it belongs to (the expression of a filter or a when, the completionPredicate of an aggregate).
     *
     * @param catalog the catalog, for the EIP options that are predicates
     * @param lines   the lines of the YAML route
     * @param lineIdx the index of the line of the language key (simple:)
     */
    public static boolean isYamlPredicate(CamelCatalog catalog, String[] lines, int lineIdx) {
        if (lineIdx < 0 || lineIdx >= lines.length) {
            return false;
        }
        return SimpleChecks.isPredicate(catalog, lines, lineIdx, YamlLines.countLeadingSpaces(lines[lineIdx]));
    }

    /** The YAML DSL schema errors in words: the node they are about and the message without parser noise. */
    public static List<String> formatSchemaErrors(List<Error> errors) {
        return formatSchemaErrors(errors, null);
    }

    /**
     * The schema errors of a YAML source as messages; with the content, each one the line of the YAML it points at can
     * be found for starts with "Line N: ", as the other checks report, so an editor marks it on its line.
     */
    public static List<String> formatSchemaErrors(List<Error> errors, String content) {
        List<String> msgs = new ArrayList<>();
        if (errors == null) {
            return msgs;
        }
        Node root = content != null && !errors.isEmpty()
                ? YamlPointerLines.root(content) : null;
        for (Error error : errors) {
            String msg = error.getMessage();
            if (msg == null) {
                continue;
            }
            String loc = error.getInstanceLocation() != null ? error.getInstanceLocation().toString() : null;
            String node = extractNodeName(loc);
            String clean = cleanValidationMessage(msg);
            String text = node != null ? node + ": " + clean : clean;
            int line = YamlPointerLines.line(root, loc, clean);
            msgs.add(line > 0 && !text.startsWith("Line ") ? "Line " + line + ": " + text : text);
        }
        return msgs;
    }

    public static String cleanValidationMessage(String msg) {
        // strip FQCN prefix like "tools.jackson...JacksonYAMLParseException: "
        int colonSpace = msg.indexOf(": ");
        if (colonSpace > 0) {
            String prefix = msg.substring(0, colonSpace);
            if (prefix.contains(".") && !prefix.contains(" ")) {
                msg = msg.substring(colonSpace + 2);
            }
        }
        // strip "at [Source: (StringReader); line: N, column: N]"
        int atSource = msg.indexOf("at [Source:");
        if (atSource > 0) {
            msg = msg.substring(0, atSource).stripTrailing();
        }
        // strip the "in reader, " marker of snakeyaml-engine messages
        msg = msg.replace("in reader, ", "");
        return msg;
    }

    public static String extractNodeName(String instanceLocation) {
        if (instanceLocation == null || instanceLocation.isEmpty()) {
            return null;
        }
        int slash = instanceLocation.lastIndexOf('/');
        String last = slash >= 0 ? instanceLocation.substring(slash + 1) : instanceLocation;
        if (last.isEmpty()) {
            return null;
        }
        // skip pure numeric segments (array indices)
        try {
            Integer.parseInt(last);
            return null;
        } catch (NumberFormatException e) {
            return last;
        }
    }

    /**
     * Compiles the Java source in memory with the JDK compiler against the classpath of the running CLI, so a bean or
     * processor that would fail when {@code camel run} compiles it is reported first, one message per diagnostic with
     * its line. Returns nothing when no compiler is available (a JRE).
     */
    public static List<String> validateJava(String fileName, String content) {
        return JavaChecks.validateJava(fileName, content);
    }

    /**
     * Compiles the stylesheet the way the xslt components do: with Saxon when it is on the classpath (preferred, XSLT
     * 3.0), otherwise with the JDK processor (XSLT 1.0). A stylesheet that declares version 2.0 or 3.0 when only the
     * JDK processor is available is checked for well-formed XML only, since it is meant for the xslt-saxon component.
     */
    public static List<String> validateXslt(String content) {
        return XmlChecks.validateXslt(content);
    }

    /**
     * What a stylesheet does that works but is not what was meant, which does not refuse a write: a {expression} in
     * element content, written out as text (CAMEL-25514).
     */
    public static List<String> xsltNotes(String content) {
        return XmlChecks.literalBraceNotes(content);
    }

    /** Checks that the XML is well formed (an input file, a Camel XML DSL file or any other XML). */
    public static List<String> validateXml(String content) {
        return XmlChecks.validateXml(content);
    }

    /**
     * The YAML syntax error of a YAML file that is not a route, such as a Citrus test, with its line: the parser stops
     * at the first one. Empty when the content parses.
     */
    static List<String> validateYamlSyntax(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        try {
            Iterator<Event> events = new Yaml(new SafeConstructor(new LoaderOptions())).parse(new StringReader(content))
                    .iterator();
            while (events.hasNext()) {
                events.next();
            }
            return List.of();
        } catch (MarkedYAMLException e) {
            Mark at = e.getProblemMark();
            Mark from = e.getContextMark();
            // where the parser was reading from, such as the line that opened a quote that never closes
            String context = e.getContext() != null && from != null
                    ? " (" + e.getContext() + " that starts at line " + (from.getLine() + 1) + ")" : "";
            return List.of(at != null
                    ? "Line " + (at.getLine() + 1) + ": the YAML does not parse at column " + (at.getColumn() + 1) + ": "
                      + e.getProblem() + context
                    : "The YAML does not parse: " + e.getProblem() + context);
        } catch (YAMLException e) {
            return List.of("The YAML does not parse: " + e.getMessage());
        }
    }

    /**
     * A Camel* header that no component used in the file defines (CamelTimerIndex; the timer sets CamelTimerCounter):
     * the value is null at runtime. Checked against the header metadata of every component the file names, with the
     * closest real name.
     */
    public static List<String> validateKnownHeaders(String content, CamelCatalog catalog) {
        return HeaderChecks.validateKnownHeaders(content, catalog);
    }

    /**
     * How each bean under {@code beans:} is created, for the classes the validator can load: the properties of a class
     * created through its builder are checked against what the builder accepts, and a class with no public no-arg
     * constructor and no builder is reported with the ways it can be created (CAMEL-24820).
     */
    public static List<String> validateBeanTypes(String content) {
        return BeanTypeChecks.validateBeanTypes(content);
    }

    /** The bean names declared under {@code beans:} in the YAML content. */
    public static Set<String> declaredBeans(String content) {
        return BeanRefChecks.declaredBeans(content);
    }

    /**
     * Bean references in the YAML that nothing declares, each with how to declare it; a bean whose option needs a Camel
     * interface (an aggregationStrategy, an onPrepare processor...) must implement it.
     */
    public static List<String> validateYamlBeanRefs(String content, BeanDeclarations external, CamelCatalog catalog) {
        return BeanRefChecks.validateYamlBeanRefs(content, external, catalog);
    }

    /**
     * Validates a properties file line by line: {@code camel.*} keys against the catalog, the rest with the extra
     * check.
     */
    public static List<String> validateProperties(
            String content, CamelCatalog catalog, Function<String, String> extraPropertyLine) {
        return PropertiesChecks.validateProperties(content, catalog, extraPropertyLine);
    }

    public static String validatePropertyLine(String line, CamelCatalog catalog, Function<String, String> extra) {
        return PropertiesChecks.validatePropertyLine(line, catalog, extra);
    }

    public static String validatePropertyLine(
            String line, CamelCatalog catalog, Function<String, String> extra, boolean springBoot) {
        return PropertiesChecks.validatePropertyLine(line, catalog, extra, springBoot);
    }

    /**
     * The problems of a properties file, the same as {@link #validate} gives for it, and what the check covered, from
     * one pass over the lines.
     */
    public record PropertiesReport(
            List<String> problems, List<String> notes, List<String> notChecked, int total, int valid, int errors, int warnings,
            int unchecked) {
    }

    public static PropertiesReport propertiesReport(
            String content, CamelCatalog catalog, Function<String, String> extra, boolean springBoot) {
        return PropertiesChecks.report(content, catalog, extra, springBoot);
    }

    /** Runs a line validator over the key=value lines of a properties file, prefixing each message with its line. */
    public static List<String> validatePropertiesLines(String content, Function<String, String> lineValidator) {
        return PropertiesChecks.validatePropertiesLines(content, lineValidator);
    }

    /** The simple expressions of a YAML route checked against the catalog, as predicate where the EIP expects one. */
    public static List<String> validateYamlSimple(String content, CamelCatalog catalog) {
        return SimpleChecks.validateYamlSimple(content, catalog);
    }

    /**
     * An xslt:stylesheets/x.xsl (or velocity, freemarker...) whose file is not in the directory fails when the route
     * starts; with camel run the files next to the route are on the classpath root, so the endpoint names the file
     * without a folder. Says what is missing and, when a file of that name is in the directory, the endpoint to write.
     */
    public static List<String> validateResourceRefs(String content, Path directory) {
        return BeanRefChecks.validateResourceRefs(content, directory);
    }

    public static List<String> validateYamlEndpoints(String content, CamelCatalog catalog) {
        return EndpointChecks.validateYamlEndpoints(content, catalog);
    }

}
