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
package org.apache.camel.dsl.jbang.core.commands.verify;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.ai.RouteAssist;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.jbang.verify.Bounds;
import org.apache.camel.dsl.jbang.verify.Property;
import org.apache.camel.dsl.jbang.verify.RegistryBeans;
import org.apache.camel.dsl.jbang.verify.Report;
import org.apache.camel.dsl.jbang.verify.Result.Verdict;
import org.apache.camel.dsl.jbang.verify.VerifyMessage;

/**
 * Checks the routes of an integration against crashes, graceful stops, restarts and failed calls, without running them:
 * {@code design/verify.adoc} (CAMEL-28215). The Java and XML DSL sources are read as {@code camel validate} reads them,
 * into the models of the verify module, and each route that reads messages from outside is checked with the routes it
 * reaches, within the bounds given. The exit code is 1 when a property fails, and with {@code --strict} also when one
 * is not checked or has no verdict.
 */
@CommandDefinition(name = "verify",
                   description = "Check routes against crashes, graceful stops and failed calls, without running them"
                                 + " (Preview)",
                   generateHelp = true, sortOptions = true)
public class VerifyCommand extends CamelCommand {

    /** The configuration file of a runtime: application.yaml, application-dev.yml. */
    private static final Pattern APPLICATION_YAML = Pattern.compile("application([-.][\\w.-]*)?\\.ya?ml");
    /** A key of Camel in a YAML file: camel: as a key, or a dotted camel.component.http... key. */
    private static final Pattern CAMEL_KEY = Pattern.compile("(?m)^\\s*[\"']?camel(\\.|[\"']?\\s*:)");
    /**
     * What a Java class that is not a route builder names when it may change the routes: the CamelContext, its registry
     * and components, the beans of a runtime, or the route builder.
     */
    private static final Pattern CONTEXT_CODE = Pattern.compile(
            "CamelContext|getContext\\s*\\(|CamelConfiguration|BindToRegistry|@Configuration|@Bean\\b|@Produces"
                                                                + "|@Named|@Component|@Singleton|@ApplicationScoped|RouteBuilder"
                                                                + "|RoutesBuilder|RouteConfiguration|\\bComponent\\b"
                                                                + "|Registry|PropertiesComponent|ErrorHandler");
    /** The code of a Java class without comments, strings and text blocks, which name nothing that runs. */
    private static final Pattern NOT_CODE = Pattern.compile(
            "//[^\\n]*|/\\*.*?\\*/|\"\"\"(\\\\.|[^\\\\])*?\"\"\"|\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\\\n])*'",
            Pattern.DOTALL);
    /** A class with only a main method that runs Camel Main with route builders: its statements, as group 1. */
    private static final Pattern MAIN_CLASS = Pattern.compile(
            "(?:package\\s+[\\w.]+\\s*;)?\\s*(?:import\\s+[\\w.]+(?:\\.\\*)?\\s*;\\s*)*(?:public\\s+)?(?:final\\s+)?class\\s+\\w+\\s*\\{"
                                                              + "\\s*public\\s+static\\s+void\\s+main\\s*\\(\\s*(?:final\\s+)?String\\s*"
                                                              + "(?:\\[\\s*]|\\.\\.\\.)\\s*\\w+\\s*\\)\\s*(?:throws\\s+[\\w.,\\s]+)?\\{"
                                                              + "([^{}]*)}\\s*}\\s*",
            Pattern.DOTALL);
    /** {@code Main main = new Main();}: a Camel Main of no class, which scans no package. */
    private static final Pattern NEW_MAIN = Pattern.compile(
            "(?:final\\s+)?(?:var|Main|org\\.apache\\.camel\\.main\\.Main)\\s+(\\w+)\\s*=\\s*new\\s+"
                                                            + "(?:org\\.apache\\.camel\\.main\\.)?Main\\s*\\(\\s*\\)");
    /** {@code main.configure().addRoutesBuilder(R.class)} or {@code new R()}: group 1 the variable, 2 the class. */
    private static final Pattern ADD_BUILDER = Pattern.compile(
            "(\\w+)\\s*(?:\\.\\s*configure\\s*\\(\\s*\\))?\\s*\\.\\s*addRoutesBuilder\\s*\\(\\s*(?:new\\s+)?"
                                                               + "([\\w.]+?)\\s*(?:\\.\\s*class|\\(\\s*\\))\\s*\\)");
    /** The package of a Java source. */
    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;");
    /** An import of the classes of a package: the package as group 1. */
    private static final Pattern WILDCARD_IMPORT = Pattern.compile("import\\s+([\\w.]+)\\.\\*\\s*;");
    /** An import of a class: the class as group 1, its simple name as group 3. */
    private static final Pattern IMPORT = Pattern.compile("import\\s+(([\\w.]+\\.)?(\\w+))\\s*;");
    /** {@code main.run(args)}. */
    private static final Pattern RUN = Pattern.compile("(\\w+)\\s*\\.\\s*run\\s*\\(\\s*\\w*\\s*\\)");
    /** What an XML file that is not an XML DSL source has when it may hold Camel routes or beans. */
    private static final Pattern CAMEL_XML = Pattern.compile("camel\\.apache\\.org/schema|class=[\"']org\\.apache\\.camel\\.");

    @Arguments(required = true, description = "The Java and XML DSL route files, or directories with them",
               paramLabel = "files")
    List<String> files = new ArrayList<>();

    @Option(name = "messages",
            description = "The messages the input reads, 3 by default (the first two have the same body)")
    Integer messages;

    @Option(name = "bodies",
            description = "The bodies of the messages the input reads, separated by commas, in place of --messages")
    String bodies;

    @Option(name = "records", defaultValue = "1", description = "The records a split makes of each message")
    int records = 1;

    @Option(name = "crashes", defaultValue = "1", description = "The crashes of the JVM, at most")
    int crashes = 1;

    @Option(name = "stops", defaultValue = "0", description = "The graceful stops of the application, at most")
    int stops;

    @Option(name = "failed-calls", defaultValue = "1", description = "The failed remote calls, at most")
    int failedCalls = 1;

    @Option(name = "state-limit", defaultValue = "100000",
            description = "The states the search visits at most; past it a property has no verdict")
    int stateLimit = Bounds.DEFAULT_STATE_LIMIT;

    @Option(name = "check",
            description = "The properties to check, separated by commas: NoLoss, NoDuplicateEffect, NoDeadlock,"
                          + " GroupCompletes (all by default)")
    String check;

    @Option(name = "properties",
            description = "Comma separated list of properties files for the property placeholders, as for camel run"
                          + " (application.properties next to the first file is read too; environment variables"
                          + " and placeholder functions such as env: are not)")
    String propertiesFiles;

    @OptionList(name = "prop", aliases = { "property" }, valueSeparator = OptionList.NO_SEPARATOR,
                description = "Additional properties for the property placeholders (override existing)")
    String[] property;

    @Option(name = "strict", hasValue = false,
            description = "Exit with 1 also when a property is not checked or has no verdict, or a route is not"
                          + " checked")
    boolean strict;

    @Option(name = "json", hasValue = false,
            description = "Output in JSON format: per route that reads messages, the verdicts, the bounds, the"
                          + " assumptions and the steps of each run")
    boolean jsonOutput;

    @Override
    public Integer doCall() throws Exception {
        // the options first, so a bad one is a usage error whatever the files
        Set<Property> properties = properties(check);
        checkOptions();
        // the files of the directories given that the walk cannot read, by their name
        Map<String, String> unreadable = new LinkedHashMap<>();
        List<Input> sources = inputs(files, unreadable);
        Values values = values(sources, unreadable);
        RouteReader reader = new RouteReader(values.values(), new DefaultCamelCatalog());
        int read = 0;
        int yaml = 0;
        // the classes of the route builders read, which a main class may add
        Set<String> builders = new HashSet<>();
        // the files that are not route files, by the path printed for them
        Map<Input, String> others = new LinkedHashMap<>();
        // the Java sources of each directory, for the constants of other classes, walked once
        Map<Path, Map<String, Supplier<String>>> javaSources = new HashMap<>();
        for (Input source : sources) {
            Path dir = source.path().getParent();
            try {
                String content = null;
                String why;
                try {
                    content = Files.readString(source.path());
                    why = utf16(content) ? NOT_UTF_8 : null;
                } catch (IOException e) {
                    why = e instanceof CharacterCodingException ? NOT_UTF_8 : CANNOT_READ;
                }
                if (why != null) {
                    if (givenByName(source.path())) {
                        throw CliException.failure("Cannot read " + source.name() + ": " + why);
                    }
                    // a file of a directory given that cannot be read (no access, or not UTF-8)
                    reader.notRead(source.name(), why);
                    continue;
                }
                if (reader.add(source.name(), content, javaSources.computeIfAbsent(dir, RouteAssist::javaSources))) {
                    read++;
                    String leaf = source.path().getFileName().toString();
                    if (leaf.endsWith(".java")) {
                        builders.add(qualified(NOT_CODE.matcher(content).replaceAll(" "),
                                leaf.substring(0, leaf.length() - ".java".length())));
                    }
                } else {
                    others.put(source, content);
                }
            } catch (IllegalArgumentException e) {
                throw CliException.failure("Cannot read " + e.getMessage());
            }
        }
        for (Map.Entry<Input, String> other : others.entrySet()) {
            String leaf = other.getKey().path().getFileName().toString();
            String why = notRead(leaf, other.getValue(), builders);
            if (why != null) {
                yaml += yaml(leaf) && !APPLICATION_YAML.matcher(leaf.toLowerCase(Locale.ROOT)).matches() ? 1 : 0;
                reader.notRead(other.getKey().name(), why);
            } else if (leaf.endsWith(".java")) {
                // a class of a bean, such as MyBean of return new MyBean(), is a class of the files given
                reader.addJavaClasses(other.getKey().name(), other.getValue());
            }
        }
        unreadable.forEach(reader::notRead);
        for (Input unread : unreadProperties(files, values.loaded())) {
            reader.notRead(unread.name(), "a properties file in the directories given that is not read (give it with"
                                          + " --properties), so its settings are not in the models");
        }
        if (read == 0) {
            throw CliException.fileNotFound("No Java or XML DSL route files to verify in: " + String.join(", ", files)
                                            + (yaml > 0 ? " (YAML routes are not read by verify yet)" : ""));
        }
        RouteReader.Read routes = reader.read();
        if (routes.groups().isEmpty()) {
            throw CliException.fileNotFound("No route that reads messages from outside in: " + String.join(", ", files));
        }
        boolean failed = false;
        boolean open = !routes.skipped().isEmpty();
        List<Object> json = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        for (RouteReader.Group group : routes.groups()) {
            Report report = Report.check(group.integration(), bounds(group.prefix()), properties);
            for (Property p : report.result().properties()) {
                if (properties.contains(p)) {
                    Verdict verdict = report.result().verdict(p);
                    failed |= verdict == Verdict.FAILED;
                    open |= verdict == Verdict.NOT_CHECKED || verdict == Verdict.UNKNOWN;
                }
            }
            if (jsonOutput) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("input", group.input());
                one.putAll(report.json(properties));
                json.add(one);
            } else {
                if (!text.isEmpty()) {
                    text.append('\n');
                }
                text.append(report.text(properties));
            }
        }
        if (jsonOutput) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("reports", json);
            out.put("notChecked", routes.skipped());
            if (!values.ignored().isEmpty()) {
                out.put("notRead", values.ignored());
            }
            JsonOutput.print(printer(), out);
        } else {
            // the reports end with a new line, which println adds
            printer().println(text.toString().stripTrailing());
            if (!routes.skipped().isEmpty()) {
                printer().println("");
                printer().println("Not checked:");
                routes.skipped().forEach(s -> printer().println("  " + s));
            }
            if (!values.ignored().isEmpty()) {
                printer().println("");
                values.ignored().forEach(s -> printer().println("Not read: " + s));
            }
        }
        return failed || strict && open ? 1 : 0;
    }

    private static Set<Property> properties(String check) {
        if (check == null || check.isBlank()) {
            return EnumSet.allOf(Property.class);
        }
        Set<Property> set = EnumSet.noneOf(Property.class);
        for (String name : check.split(",")) {
            String n = name.strip();
            Property p = Stream.of(Property.values()).filter(v -> v.title().equalsIgnoreCase(n)).findFirst()
                    .orElseThrow(() -> CliException.usage("Unknown property: " + n + " (use NoLoss, NoDuplicateEffect,"
                                                          + " NoDeadlock or GroupCompletes)"));
            set.add(p);
        }
        return set;
    }

    /**
     * The bounds of the options, with the names of the messages of the input: f1 for a file, r1 for a request, m1 for
     * another message.
     */
    Bounds bounds(String prefix) {
        checkOptions();
        List<String> list = new ArrayList<>();
        if (bodies != null) {
            for (String body : bodies.split(",")) {
                list.add(body.strip());
            }
        } else {
            int count = messages != null ? messages : DEFAULT_MESSAGES;
            for (int i = 0; i < count; i++) {
                // the first two have the same body, so an idempotent consumer on the body sees a duplicate
                list.add(String.valueOf((char) ('A' + Math.max(0, i - 1))));
            }
        }
        List<VerifyMessage> read = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            read.add(new VerifyMessage(prefix + (i + 1), list.get(i)).withParts(records));
        }
        return new Bounds(read, crashes, stops, failedCalls, stateLimit);
    }

    /** The messages the input reads when neither --messages nor --bodies is given. */
    private static final int DEFAULT_MESSAGES = 3;

    /** Checks the bounds of the options: a usage error (exit 2) when one is out of range or two exclude each other. */
    private void checkOptions() {
        if (bodies != null && messages != null) {
            throw CliException.usage("--bodies and --messages cannot be used together: --bodies gives the messages");
        }
        if (messages != null && (messages < 1 || messages > 26)) {
            throw CliException.usage("--messages must be from 1 to 26, got: " + messages);
        }
        if (records < 1 || crashes < 0 || stops < 0 || failedCalls < 0 || stateLimit < 1) {
            throw CliException.usage("--records and --state-limit must be at least 1, and --crashes, --stops and"
                                     + " --failed-calls at least 0");
        }
    }

    /**
     * Why a file that is not a Java or XML DSL source is not read, when it may change the routes; null for a file known
     * not to:
     * <ul>
     * <li>every YAML file, which may hold routes, a route configuration or a Camel K resource, except the
     * application.yaml of a runtime without Camel keys;</li>
     * <li>a Java class that extends or implements a type that Camel may apply to every route as a bean, such as an
     * {@code InterceptStrategy}, or another type of Camel that verify does not know to leave the messages alone
     * ({@link RegistryBeans}), as a runtime may bind it as a bean;</li>
     * <li>a Java class whose code gets the CamelContext, as {@link RegistryBeans#fileContext(String)} reads it for the
     * beans of a route file, but for a main class as below;</li>
     * <li>a Java class that names the CamelContext, its registry, components or beans, or the route builder in its code
     * (not in its comments and strings), as it may configure them, but for a main class that only runs Camel Main with
     * route builders that are read; any other class is a bean of the routes, which the models take as they say;</li>
     * <li>an XML file with the namespace of Camel or a class of Camel, such as Spring XML with a camelContext;</li>
     * <li>any other file given by its name, such as a properties file (which {@code --properties} reads).</li>
     * </ul>
     */
    static String notRead(String name, String content, Set<String> builders) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (yaml(lower)) {
            if (!APPLICATION_YAML.matcher(lower).matches()) {
                return "YAML files are not read by verify yet, and one may hold routes or a route configuration";
            }
            return CAMEL_KEY.matcher(content).find()
                    ? "Camel settings in YAML are not read by verify (give them in a properties file with --properties)"
                    : null;
        }
        if (lower.endsWith(".java")) {
            RegistryBeans classes = new RegistryBeans(new ClassPathLookup());
            classes.add(content);
            List<String> registry = classes.classes(content, true);
            if (!registry.isEmpty()) {
                // a runtime may bind it as a bean, by an annotation, a bean of the XML DSL or a scan of its package
                return "a Java class that is not a route builder: " + registry.get(0);
            }
            String code = NOT_CODE.matcher(content).replaceAll(" ");
            String context = RegistryBeans.fileContext(content);
            if (context == null) {
                context = classes.injected(content);
            }
            if (context != null && !runsMain(code, builders)) {
                // as for a route file, whose beans are then limits: a runtime may bind a class of it as a bean, by an
                // annotation such as @Service, and inject the CamelContext into it
                return "a Java class that is not a route builder, whose code gets the CamelContext (" + context
                       + "), and which a runtime may bind as a bean";
            }
            return CONTEXT_CODE.matcher(code).find() && !runsMain(code, builders)
                    ? "a Java class that is not a route builder, and may configure the CamelContext, its components or"
                      + " beans, or the routes, which verify does not read"
                    : null;
        }
        if (lower.endsWith(".xml")) {
            return CAMEL_XML.matcher(content).find()
                    ? "an XML file with Camel content that is not an XML DSL source (such as Spring XML), which verify"
                      + " does not read"
                    : null;
        }
        // a file given by its name that is none of these: a properties file, or routes in another language
        return lower.endsWith(".properties")
                ? "a properties file given as a route file, which is not read (give it with --properties)"
                : "not a Java, XML or YAML file, which verify does not read";
    }

    /**
     * Whether the code of a class is only a main method that runs Camel Main ({@code new Main()}, without a class whose
     * package it would scan) with route builders of the files read (the same class, by its package and name), and
     * nothing else: it adds no route and no setting that verify does not read (the application.properties it reads is
     * read by verify too).
     */
    static boolean runsMain(String code, Set<String> builders) {
        Matcher m = MAIN_CLASS.matcher(code);
        if (!m.matches() || !code.contains("org.apache.camel.main.Main")) {
            return false;
        }
        String main = null;
        boolean added = false;
        for (String statement : m.group(1).split(";")) {
            String s = statement.strip();
            Matcher created = NEW_MAIN.matcher(s);
            Matcher add = ADD_BUILDER.matcher(s);
            Matcher run = RUN.matcher(s);
            if (s.isEmpty()) {
                continue;
            }
            if (main == null && created.matches()) {
                main = created.group(1);
            } else if (main != null && add.matches() && add.group(1).equals(main)
                    && builders.contains(builderClass(code, add.group(2), builders))) {
                added = true;
            } else if (main == null || !run.matches() || !run.group(1).equals(main)) {
                return false;
            }
        }
        return added;
    }

    /** The class of a name in a source: as imported, or of the package of the source; a qualified name as it is. */
    static String builderClass(String code, String name, Set<String> builders) {
        if (name.contains(".")) {
            return name;
        }
        Matcher imports = IMPORT.matcher(code);
        while (imports.find()) {
            if (imports.group(3).equals(name)) {
                return imports.group(1);
            }
        }
        String own = qualified(code, name);
        if (builders.contains(own)) {
            return own;
        }
        // import com.acme.*: a class of that package, which one of its own package hides
        Matcher wildcards = WILDCARD_IMPORT.matcher(code);
        while (wildcards.find()) {
            if (builders.contains(wildcards.group(1) + "." + name)) {
                return wildcards.group(1) + "." + name;
            }
        }
        return own;
    }

    /** A class of the package of a source. */
    private static String qualified(String code, String name) {
        Matcher pkg = PACKAGE.matcher(code);
        return pkg.find() ? pkg.group(1) + "." + name : name;
    }

    /**
     * The properties files in the directories given that are not read: their settings may change the routes, as a
     * runtime reads them. Logging configuration ({@code log4j2.properties}) is left out.
     */
    private static List<Input> unreadProperties(List<String> files, List<Path> loaded) throws IOException {
        Set<Path> read = new HashSet<>();
        for (Path p : loaded) {
            read.add(p.toAbsolutePath().normalize());
        }
        List<Input> unread = new ArrayList<>();
        for (Input in : walked(files, new HashMap<>())) {
            String name = in.path().getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.endsWith(".properties") && !read.contains(in.path())) {
                unread.add(in);
            }
        }
        return unread;
    }

    private static boolean yaml(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".yaml") || lower.endsWith(".yml");
    }

    /**
     * A file to read, by its normalized absolute path, and the name printed for it: its path relative to the directory
     * given, or its file name when given as a file, or the path as given when two files would have the same name.
     */
    record Input(Path path, String name) {
    }

    /**
     * The files given, with the Java, XML and YAML files of the directories given ({@link #walk}); what the walk cannot
     * read goes to unreadable.
     */
    static List<Input> inputs(List<String> files, Map<String, String> unreadable) throws IOException {
        Map<Path, String[]> found = new LinkedHashMap<>();
        // a file given twice, or by a link and by its target, is read once
        Set<Path> seen = new HashSet<>();
        for (String f : files) {
            Path p = Path.of(f);
            if (Files.isDirectory(p)) {
                for (Path x : walk(p, unreadable)) {
                    String name = x.getFileName().toString().toLowerCase(Locale.ROOT);
                    if ((name.endsWith(".java") || name.endsWith(".xml") || yaml(name)) && seen.add(real(x))) {
                        found.putIfAbsent(x.toAbsolutePath().normalize(),
                                new String[] { slashed(p.relativize(x)), slashed(x) });
                    }
                }
            } else if (Files.isRegularFile(p)) {
                if (!Files.isReadable(p)) {
                    throw CliException.failure("Cannot read " + f);
                }
                if (seen.add(real(p))) {
                    found.putIfAbsent(p.toAbsolutePath().normalize(),
                            new String[] { p.getFileName().toString(), slashed(p) });
                }
            } else {
                throw CliException.fileNotFound("File not found: " + f);
            }
        }
        return named(found);
    }

    /** The files of the directories given ({@link #walk}), named as {@link #inputs} names them. */
    private static List<Input> walked(List<String> files, Map<String, String> unreadable) throws IOException {
        Map<Path, String[]> found = new LinkedHashMap<>();
        for (String f : files) {
            Path p = Path.of(f);
            if (Files.isDirectory(p)) {
                for (Path x : walk(p, unreadable)) {
                    found.putIfAbsent(x.toAbsolutePath().normalize(),
                            new String[] { slashed(p.relativize(x)), slashed(x) });
                }
            }
        }
        return named(found);
    }

    /**
     * Names each file by its path relative to the directory given; when two have the same name, by the path as given;
     * when two still have the same name, by the path relative to the working directory, which is unique.
     */
    static List<Input> named(Map<Path, String[]> found) {
        Map<Path, String> names = new LinkedHashMap<>();
        found.forEach((path, n) -> names.put(path, n[0]));
        rename(names, path -> found.get(path)[1]);
        Path cwd = Path.of("").toAbsolutePath();
        rename(names, path -> slashed(path.startsWith(cwd) ? cwd.relativize(path) : path));
        List<Input> inputs = new ArrayList<>();
        names.forEach((path, name) -> inputs.add(new Input(path, name)));
        return inputs;
    }

    /** Gives the files whose name another file has too the other name. */
    private static void rename(Map<Path, String> names, Function<Path, String> other) {
        Map<String, Integer> count = new HashMap<>();
        names.values().forEach(n -> count.merge(n, 1, Integer::sum));
        names.replaceAll((path, name) -> count.get(name) > 1 ? other.apply(path) : name);
    }

    private static String slashed(Path p) {
        return p.toString().replace('\\', '/');
    }

    /**
     * The build output and tooling directories, which a runtime does not run: skipped only as such, next to the build
     * of a project (a pom.xml or a Gradle build), and never in the sources ({@code src}), where they may be packages
     * ({@code com/acme/out}). In a folder without a build (a JBang folder) they are read.
     */
    private static final Set<String> BUILD_DIRS = Set.of("target", "build", "out", "node_modules", "bin");
    private static final List<String> BUILD_FILES = List.of("pom.xml", "build.gradle", "build.gradle.kts");
    private static final String CANNOT_READ = "a file or directory that cannot be read";
    /** The encoding of the properties component, which camel run reads its properties files in. */
    static final String ENCODING = "camel.component.properties.encoding";
    private static final String NOT_UTF_8 = "a file that is not UTF-8, which verify does not read";
    private static final String LOOP = "a link to a directory that holds it (a loop), which verify does not follow";
    /** The configuration files of the logging frameworks, by their exact names, which do not change the routes. */
    private static final Set<String> LOGGING_CONFIG = Set.of(
            "log4j2.properties", "log4j2.xml", "log4j2.yaml", "log4j2.yml", "log4j2.json", "log4j2-test.properties",
            "log4j2-test.xml", "log4j2-test.yaml", "log4j2-test.yml", "log4j2-test.json", "log4j.properties", "log4j.xml",
            "logback.xml", "logback-test.xml", "logback-spring.xml", "logging.properties");

    /**
     * The regular files under a directory given, sorted, without the build output ({@code target}, {@code build} of the
     * project, see {@link #BUILD_DIRS}), hidden directories and files, {@code src/test}, and the configuration of the
     * logging frameworks: what the runtime of the project runs. Links are followed, as the runtime reads through them,
     * and a file reached by two paths is read once. What cannot be read (a loop of links, a link to nothing, a file or
     * directory without access) goes to unreadable, by its path relative to the directory given, when it may hold
     * routes or settings: a directory, or a Java, XML, YAML or properties file.
     */
    static List<Path> walk(Path dir, Map<String, String> unreadable) throws IOException {
        List<Path> files = new ArrayList<>();
        Path root = real(dir);
        Files.walkFileTree(dir, EnumSet.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
                if (d.equals(dir)) {
                    return FileVisitResult.CONTINUE;
                }
                if (skipped(dir, d)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                // a link to the directory given or to a directory that holds it (up -> .., a link to the home
                // directory) would walk the projects next to it: a loop, as the walk below it already sees
                if (Files.isSymbolicLink(d) && root.startsWith(real(d))) {
                    unreadable(d, LOOP);
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes attrs) {
                String name = f.getFileName().toString();
                if (attrs.isRegularFile() && !name.startsWith(".") && !loggingConfig(name)) {
                    if (Files.isReadable(f)) {
                        files.add(f);
                    } else {
                        unreadable(f, CANNOT_READ);
                    }
                } else if (attrs.isSymbolicLink()) {
                    // a link followed that leads to nothing
                    unreadable(f, "a link to a file or directory that does not exist, which verify does not read");
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path f, IOException e) throws IOException {
                if (f.equals(dir)) {
                    throw e;
                }
                unreadable(f, e instanceof FileSystemLoopException ? LOOP : CANNOT_READ);
                return FileVisitResult.CONTINUE;
            }

            private void unreadable(Path f, String why) {
                String name = f.getFileName().toString().toLowerCase(Locale.ROOT);
                boolean source = name.endsWith(".java") || name.endsWith(".xml") || yaml(name)
                        || name.endsWith(".properties") && !loggingConfig(name);
                if (!skipped(dir, f) && (source || Files.isDirectory(f))) {
                    unreadable.putIfAbsent(slashed(dir.relativize(f)), why);
                }
            }
        });
        files.sort(null);
        // a file reached by two paths (a link to a file of the tree) is read once, by the first path
        Set<Path> seen = new HashSet<>();
        files.removeIf(f -> !seen.add(real(f)));
        return files;
    }

    /** Whether the walk leaves out a directory or file below the one given (see {@link #walk}). */
    private static boolean skipped(Path dir, Path d) {
        String name = d.getFileName().toString();
        Path parent = d.getParent();
        boolean test = name.equals("test") && parent != null && parent.getFileName() != null
                && parent.getFileName().toString().equals("src");
        boolean build = BUILD_DIRS.contains(name) && !inSources(dir, d) && parent != null
                && BUILD_FILES.stream().anyMatch(f -> Files.isRegularFile(parent.resolve(f)));
        return build || name.startsWith(".") || test;
    }

    private static Path real(Path f) {
        try {
            return f.toRealPath();
        } catch (IOException e) {
            return f.toAbsolutePath().normalize();
        }
    }

    static boolean loggingConfig(String fileName) {
        return LOGGING_CONFIG.contains(fileName.toLowerCase(Locale.ROOT));
    }

    /**
     * Whether a directory below the one given is in the sources of a project: a {@code src} between them, or a
     * directory given in a {@code src/main} or {@code src/test} tree.
     */
    private static boolean inSources(Path given, Path d) {
        for (Path element : given.relativize(d)) {
            if (element.toString().equals("src")) {
                return true;
            }
        }
        Path previous = null;
        for (Path element : given.toAbsolutePath().normalize()) {
            if (previous != null && previous.toString().equals("src")
                    && (element.toString().equals("main") || element.toString().equals("test"))) {
                return true;
            }
            previous = element;
        }
        return false;
    }

    /**
     * The values of the property placeholders: the application.properties next to the first file and of a project given
     * as a directory, the files of --properties, then --prop.
     */
    private Values values(List<Input> sources, Map<String, String> unreadable) throws IOException {
        Map<String, String> values = new LinkedHashMap<>();
        List<Path> files = new ArrayList<>();
        // the files of --properties, which must be read
        Set<Path> given = new HashSet<>();
        List<String> ignored = new ArrayList<>();
        if (!sources.isEmpty()) {
            Path dir = sources.get(0).path().getParent();
            Path app = dir != null ? dir.resolve("application.properties") : null;
            if (app != null && Files.isRegularFile(app)) {
                files.add(app.toAbsolutePath().normalize());
            }
        }
        // the application.properties of the project of the files given (a project, src or src/main directory, or a
        // file below src/main), as a runtime reads it from the classpath
        for (String f : this.files) {
            Path d = Path.of(f).toAbsolutePath().normalize();
            List<Path> dirs = new ArrayList<>(
                    List.of(d.resolve("src/main/resources"), d.resolve("main/resources"),
                            d.resolve("resources"), d));
            for (Path up = d; up != null; up = up.getParent()) {
                dirs.add(up.resolve("resources"));
            }
            for (Path r : dirs) {
                Path app = r.normalize().resolve("application.properties");
                if (r.normalize().endsWith(Path.of("src", "main", "resources")) && Files.isRegularFile(app)
                        && !files.contains(app)) {
                    files.add(app);
                }
            }
        }
        if (propertiesFiles != null) {
            for (String f : propertiesFiles.split(",")) {
                Path p = Path.of(f.strip());
                if (!Files.isRegularFile(p)) {
                    throw CliException.fileNotFound("Properties file not found: " + f.strip());
                }
                if (loggingConfig(p.getFileName().toString())) {
                    // the configuration of a logging framework (logger.camel.name=org.apache.camel), not of Camel
                    ignored.add(slashed(p) + ": the configuration of a logging framework, which --properties does not"
                                + " read");
                    continue;
                }
                files.add(p);
                given.add(p);
            }
        }
        // in ISO-8859-1, as Properties.load(InputStream) of the runtime reads them
        List<Path> loaded = load(files, given, StandardCharsets.ISO_8859_1, values, unreadable);
        putProps(values);
        String encoding = values.get(ENCODING);
        if (encoding != null && encoding.isBlank()) {
            // Camel Main refuses an empty value before it reads any properties file
            throw CliException.failure(ENCODING + " is empty, and camel run does not start with it");
        }
        if (encoding != null && !loaded.isEmpty() && !placeholder(encoding)) {
            // camel run sets the encoding of the properties component, which reads its properties files again in it
            // (with none, nothing is read in it). The runtime trims the trailing spaces of a value in a file, and not
            // of one given by --prop
            Charset charset = charset(prop(ENCODING) ? encoding : trailingSpacesTrimmed(encoding));
            values.clear();
            loaded = load(loaded, given, charset, values, unreadable);
            putProps(values);
        }
        return new Values(values, loaded, ignored);
    }

    /**
     * Whether a value holds a property placeholder, which the runtime resolves and verify does not: the encoding is
     * then not followed, and is a setting that verify does not read.
     */
    static boolean placeholder(String value) {
        return value.contains("{{");
    }

    /** Whether --prop gives a key. */
    private boolean prop(String key) {
        if (property != null) {
            for (String p : property) {
                int eq = p.indexOf('=');
                if (eq > 0 && p.substring(0, eq).strip().equals(key)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Reads properties files in a charset into values, the last file winning, and decodes them as a runtime does: a
     * byte that is not of the charset is read as the replacement character. A file of --properties that cannot be read
     * fails; an application.properties found for the files given is a limit, as its settings are not known.
     *
     * @return the files read
     */
    private List<Path> load(
            List<Path> files, Set<Path> given, Charset charset, Map<String, String> values, Map<String, String> unreadable)
            throws IOException {
        List<Path> loaded = new ArrayList<>();
        for (Path f : files) {
            Properties props = new Properties();
            try (Reader r = new InputStreamReader(Files.newInputStream(f), charset)) {
                props.load(r);
            } catch (IOException e) {
                if (given.contains(f)) {
                    throw CliException.failure("Cannot read " + f);
                }
                unreadable.putIfAbsent(name(f), CANNOT_READ);
                continue;
            }
            loaded.add(f);
            props.stringPropertyNames().forEach(k -> values.put(k, props.getProperty(k)));
        }
        return loaded;
    }

    /** The properties of --prop, which override those of the files. */
    private void putProps(Map<String, String> values) {
        if (property != null) {
            for (String p : property) {
                int eq = p.indexOf('=');
                if (eq <= 0) {
                    throw CliException.usage("--prop must be key=value, got: " + p);
                }
                values.put(p.substring(0, eq).strip(), p.substring(eq + 1));
            }
        }
    }

    /** A value without its trailing spaces (not tabs), as the runtime trims a value of a properties file. */
    static String trailingSpacesTrimmed(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == ' ') {
            end--;
        }
        return value.substring(0, end);
    }

    /**
     * The charset of {@code camel.component.properties.encoding}. An unknown one fails, as camel run cannot read its
     * properties files in it either.
     */
    static Charset charset(String encoding) {
        try {
            return Charset.forName(encoding);
        } catch (IllegalArgumentException e) {
            throw CliException.failure(ENCODING + "=" + encoding + " is not a charset of this JVM, and camel run cannot"
                                       + " read its properties files in it");
        }
    }

    /**
     * Whether text read as UTF-8 is UTF-16 or UTF-32 without a byte order mark, which decodes as UTF-8 with NULs next
     * to each ASCII character, and would not be read as routes, silently: its first or second character is a NUL, or
     * both are, which no Java, XML or YAML file starts with. A NUL further on, as Java allows in a comment or a
     * literal, is kept.
     */
    static boolean utf16(String content) {
        return content.length() >= 2 && (content.charAt(0) == '\0' || content.charAt(1) == '\0');
    }

    /** Whether a file is one of the files given by name, not found in a directory given. */
    private boolean givenByName(Path file) {
        for (String f : files) {
            Path p = Path.of(f);
            if (Files.isRegularFile(p) && p.toAbsolutePath().normalize().equals(file)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The name of a file found for the files given: by its path relative to a directory given, as the walk names it.
     */
    private String name(Path f) {
        Path file = f.toAbsolutePath().normalize();
        for (String given : files) {
            Path d = Path.of(given);
            if (Files.isDirectory(d) && file.startsWith(d.toAbsolutePath().normalize())) {
                return slashed(d.toAbsolutePath().normalize().relativize(file));
            }
        }
        return slashed(f);
    }

    /**
     * The values of the property placeholders, the properties files they were read from, and the files of --properties
     * that are not read (the configuration of a logging framework), with why.
     */
    private record Values(Map<String, String> values, List<Path> loaded, List<String> ignored) {
    }
}
