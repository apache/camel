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
package org.apache.camel.dsl.jbang.core.commands.validate;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.CamelContext;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.MavenResolverMixin;
import org.apache.camel.dsl.jbang.core.commands.Run;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.main.BaseMainSupport;
import org.apache.camel.main.KameletMain;
import org.apache.camel.main.MainListenerSupport;
import org.apache.camel.spi.DumpRoutesStrategy;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StopWatch;

@CommandDefinition(name = "normalize", description = "Normalize YAML routes to canonical (explicit) form", generateHelp = true,
                   sortOptions = true)
public class YamlNormalizeCommand extends CamelCommand {

    private static final String IGNORE_FILE = "application";
    // the top-level elements of a file that apply to the routes of that file only (errorHandler does too, but is written
    // on each route when the routes of the files do not have the same)
    private static final Set<String> SCOPED = Set.of("onException", "onCompletion", "intercept", "interceptFrom",
            "interceptSendToEndpoint");
    // the top-level blocks that the dump the output is written from does not have: they are copied from the input file as
    // they are. These are the blocks that a feature adds to the YAML DSL and that are not part of the route model
    // (CAMEL-28472), and those of the model that are not dumped (CAMEL-28974)
    private static final Set<String> KEPT = Set.of("semantic", "restConfiguration", "sslContextParameters",
            "templatedRoute", "transformers", "validators");
    // the kept blocks that the dump has too (the restConfiguration since CAMEL-28995): the copy from the input file is
    // written, with its comments, so they are removed from the dump (CAMEL-29012)
    private static final Set<String> DUMPED_KEPT = Set.of("restConfiguration");
    // the key of a top-level entry, as route in "- route:"
    private static final Pattern ENTRY_KEY = Pattern.compile("- ([\\w-]+):");

    @Mixin
    MavenResolverMixin mavenResolver;

    // the warnings go to stderr, so that stdout has only the normalized YAML
    PrintStream stderr = System.err;

    @Option(name = "output",
            description = "File or directory to write normalized output. If not specified, output is printed to console."
                          + " A directory (an existing one, or a name ending with /) gets one file per input file,"
                          + " with the name of the input file; input files with the same name are written as"
                          + " <parent directory>-<name> (or <name>-<n>, with the first number no other file uses,"
                          + " when that clashes too), and what was not loaded from an input file goes to"
                          + " normalized.yaml. A file gets the routes of all the input files merged."
                          + " The output must not overwrite one of the input files.")
    private String output;

    @Arguments(required = true, description = "The Camel YAML source files to normalize.", paramLabel = "files")
    List<String> files = new ArrayList<>();

    @Override
    public Integer doCall() throws Exception {
        List<String> matched = new ArrayList<>();
        for (String n : files) {
            if (matchFile(n)) {
                matched.add(n);
            }
        }
        if (matched.isEmpty()) {
            // before, exit code 0 with no output
            throw CliException.fileNotFound("No YAML files to normalize");
        }
        // a Kamelet loads as a route template: its template is normalized and put back into the Kamelet file
        Map<String, String> kamelets = new LinkedHashMap<>();
        for (String n : matched) {
            String content = readFile(n);
            if (content != null && KameletNormalizer.isKamelet(content)) {
                kamelets.put(n, content);
            }
        }

        // the output must not replace an input file
        if (output != null) {
            Path outPath = Path.of(output);
            List<Path> targets = new ArrayList<>();
            if (isDirectory(outPath)) {
                Map<Path, String> names = outputNames(matched);
                for (String name : names.values()) {
                    targets.add(outPath.resolve(name));
                }
                targets.add(outPath.resolve(unattributedName(names.values())));
            } else {
                targets.add(outPath);
            }
            for (Path t : targets) {
                String input = inputAt(t, matched);
                if (input != null) {
                    printer().printErr("--output would overwrite the input file " + input + " with " + t
                                       + ": write the normalized files to another file or directory");
                    return 1;
                }
            }
        }

        // a work directory of its own, outside the one of camel run (which run empties when it starts), so that two
        // normalizations at the same time do not mix their dumps
        Path workDir = Files.createTempDirectory("camel-normalize-");
        try {
            return normalize(matched, kamelets, workDir);
        } finally {
            FileUtil.removeDir(workDir.toFile());
        }
    }

    private Integer normalize(List<String> matched, Map<String, String> kamelets, Path workDir) throws Exception {
        // one file per input file (the top-level onException of a file applies to the routes of that file only),
        // and all the routes merged into one file
        Map<Path, String> names = outputNames(matched);
        String unattributed = unattributedName(names.values());
        Path perFileDir = workDir.resolve("files");
        Path target = workDir.resolve("normalized.yaml");
        NormalizeDumpRoutesStrategy strategy = new NormalizeDumpRoutesStrategy(perFileDir, target, names, unattributed);

        Run run = new Run() {
            @Override
            protected void doAddInitialProperty(KameletMain main) {
                main.addInitialProperty("camel.main.dumpRoutes", "yaml");
                main.addInitialProperty("camel.main.dumpRoutesInclude",
                        "routes,rests,routeConfigurations,routeTemplates,beans,dataFormats");
                main.addInitialProperty("camel.main.dumpRoutesLog", "false");
                main.addInitialProperty("camel.main.dumpRoutesResolvePlaceholders", "false");
                main.addInitialProperty("camel.main.dumpRoutesUriAsParameters", "true");
                main.addInitialProperty("camel.debug.enabled", "false");
                main.addInitialProperty(CamelJBangConstants.TRANSFORM, "true");
                main.addInitialProperty("camel.component.properties.ignoreMissingProperty", "true");
                main.addInitialProperty("camel.language.bean.validate", "false");
                main.addMainListener(new MainListenerSupport() {
                    @Override
                    public void beforeConfigure(BaseMainSupport main) {
                        CamelContext context = main.getCamelContext();
                        strategy.setCamelContext(context);
                        context.getCamelContextExtension().addContextPlugin(DumpRoutesStrategy.class, strategy);
                    }
                });
            }
        };
        run.setCamelMain(getMain());
        run.setWorkDir(workDir);
        run.mavenResolver = mavenResolver;
        run.files = matched;
        run.executionLimitOptions.maxSeconds = 1;
        Integer exit = run.runTransform(true);
        if (exit != null && exit != 0) {
            return exit;
        }

        // files that only have blocks the dump does not have give no dump
        String normalized = onlyKeptBlocks(matched) ? "" : waitForDumpFile(target);
        if (normalized == null) {
            printer().printErr("Error normalizing files: nothing was loaded from " + String.join(", ", matched)
                               + " (see the errors above)");
            return 1;
        }
        normalized = withoutBlocks(normalized, DUMPED_KEPT);

        // the dump has one item per routeTemplate, route, rest...: those of the Kamelets go back into their files
        Map<String, String> kameletOutput = new LinkedHashMap<>();
        Set<String> kameletIds = new HashSet<>();
        for (Map.Entry<String, String> e : kamelets.entrySet()) {
            String id = KameletNormalizer.kameletName(e.getValue(), e.getKey());
            List<String> lost = new ArrayList<>();
            String k = KameletNormalizer.normalize(e.getValue(), normalized, id, lost);
            if (!lost.isEmpty()) {
                printer().printWarn(e.getKey() + ": " + lost.size() + " comment line(s) of the template could"
                                    + " not be put back where they were, they are at the end of the template: "
                                    + String.join(" / ", lost));
            }
            if (k == null) {
                printer().printErr("Error normalizing the Kamelet " + e.getKey() + ": its template " + id
                                   + " did not load (see the errors above), or the file has no spec.template");
                return 1;
            }
            kameletIds.add(id);
            kameletOutput.put(e.getKey(), k);
        }
        String routes = KameletNormalizer.withoutTemplates(normalized, kameletIds);

        // what was dumped for each input file that is not a Kamelet, after the blocks of the file the dump does not have
        Map<String, String> perFile = new LinkedHashMap<>();
        StringBuilder allKept = new StringBuilder();
        for (String n : matched) {
            if (!kamelets.containsKey(n)) {
                String text = withoutBlocks(readFile(perFileDir.resolve(names.get(sourcePath(n))).toString()), DUMPED_KEPT);
                String content = readFile(n);
                String kept = content != null ? keptBlocks(content) : "";
                allKept.append(kept);
                if (text != null) {
                    perFile.put(n, kept + KameletNormalizer.withoutTemplates(text, kameletIds));
                } else if (!kept.isEmpty()) {
                    perFile.put(n, kept);
                }
            }
        }
        routes = allKept + routes;

        Path outPath = output != null ? Path.of(output) : null;
        if (outPath != null && isDirectory(outPath)) {
            Files.createDirectories(outPath);
            for (Map.Entry<String, String> e : perFile.entrySet()) {
                if (!e.getValue().isBlank()) {
                    Files.writeString(outPath.resolve(names.get(sourcePath(e.getKey()))), e.getValue());
                }
            }
            for (Map.Entry<String, String> e : kameletOutput.entrySet()) {
                Files.writeString(outPath.resolve(names.get(sourcePath(e.getKey()))), e.getValue());
            }
            // what was not loaded from one of the input files
            String other = withoutBlocks(readFile(perFileDir.resolve(unattributed).toString()), DUMPED_KEPT);
            if (other != null) {
                other = KameletNormalizer.withoutTemplates(other, kameletIds);
                if (!other.isBlank()) {
                    Files.writeString(outPath.resolve(unattributed), other);
                }
            }
            printer().println("Normalized " + matched.size() + " file(s) to " + output);
            return 0;
        }

        // the routes of all the files are written together: a top-level onException (and the like) of one file then
        // applies to the routes of the other files
        warnIfScopeWidens(perFile);
        List<String> documents = new ArrayList<>();
        if (!routes.isBlank()) {
            documents.add(routes);
        }
        documents.addAll(kameletOutput.values());
        if (outPath != null) {
            if (documents.size() > 1 && !kameletOutput.isEmpty()) {
                printer().printErr("--output must be a directory to normalize Kamelets with other files:"
                                   + " each Kamelet is written to a file of its own name");
                return 1;
            }
            Files.writeString(outPath, documents.get(0));
            printer().println("Normalized " + matched.size() + " file(s) to " + output);
        } else {
            // more than one document: one YAML stream, separated by ---
            printer().println(String.join("\n---\n", documents));
        }

        return 0;
    }

    /**
     * Whether the output is a directory: an existing one, or a name ending with /
     */
    private boolean isDirectory(Path outPath) {
        return Files.isDirectory(outPath) || output.endsWith("/") || output.endsWith(File.separator);
    }

    /**
     * Warns when the top-level onException, onCompletion or intercept of an input file ends up applying to the routes
     * of the other input files, as the routes of all the files are written together.
     */
    private void warnIfScopeWidens(Map<String, String> perFile) {
        Set<String> withRoutes = new LinkedHashSet<>();
        for (Map.Entry<String, String> e : perFile.entrySet()) {
            if (!topLevel(e.getValue(), Set.of("route")).isEmpty()) {
                withRoutes.add(e.getKey());
            }
        }
        for (Map.Entry<String, String> e : perFile.entrySet()) {
            Set<String> kinds = topLevel(e.getValue(), SCOPED);
            Set<String> others = new LinkedHashSet<>(withRoutes);
            others.remove(e.getKey());
            if (!kinds.isEmpty() && !others.isEmpty()) {
                // to stderr: without --output the normalized YAML is printed to stdout
                stderr.println("WARN: the top-level " + String.join(", ", kinds) + " of " + e.getKey()
                               + " applies to the routes of " + String.join(", ", others)
                               + " too, as the routes of all the files are written together:"
                               + " use --output with a directory to write one file per input file");
            }
        }
    }

    /**
     * The kinds of the top-level elements of a YAML dump, among those given
     */
    static Set<String> topLevel(String yaml, Set<String> kinds) {
        Set<String> answer = new LinkedHashSet<>();
        for (String line : yaml.split("\n")) {
            if (line.startsWith("- ") && line.endsWith(":")) {
                String kind = line.substring(2, line.length() - 1).trim();
                if (kinds.contains(kind)) {
                    answer.add(kind);
                }
            }
        }
        return answer;
    }

    /**
     * Whether the files have nothing but top-level blocks that are copied to the output as they are.
     */
    private static boolean onlyKeptBlocks(List<String> files) {
        boolean kept = false;
        for (String n : files) {
            String content = readFile(n);
            for (String line : content != null ? content.split("\n") : new String[0]) {
                // another line at the top level is a comment, or the start or end of a document
                if (!line.isBlank() && !line.startsWith(" ") && !line.startsWith("#") && !line.startsWith("---")
                        && !line.startsWith("...")) {
                    Matcher m = ENTRY_KEY.matcher(line);
                    if (!m.lookingAt() || !KEPT.contains(m.group(1))) {
                        return false;
                    }
                    kept = true;
                }
            }
        }
        return kept;
    }

    /**
     * The top-level blocks of a YAML DSL file that are copied to the output as they are ({@code - semantic:} and
     * {@code - restConfiguration:}), with the comment lines just above each of them, in the order of the file. The dump
     * does not have them.
     */
    static String keptBlocks(String yaml) {
        StringBuilder answer = new StringBuilder();
        List<String> block = null;
        // the blank lines and the top-level comment lines since the last line of a block
        List<String> pending = new ArrayList<>();
        for (String line : yaml.split("\n")) {
            line = line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
            if (line.isBlank() || line.startsWith("#")) {
                pending.add(line);
            } else if (line.startsWith("- ") || line.startsWith("---") || line.startsWith("...")) {
                appendBlock(answer, block);
                block = null;
                Matcher m = ENTRY_KEY.matcher(line);
                if (m.lookingAt() && KEPT.contains(m.group(1))) {
                    block = new ArrayList<>();
                    for (String p : pending) {
                        if (!p.isBlank()) {
                            block.add(p);
                        }
                    }
                    block.add(line);
                }
                pending.clear();
            } else {
                // a line of the current entry
                if (block != null) {
                    block.addAll(pending);
                    block.add(line);
                }
                pending.clear();
            }
        }
        appendBlock(answer, block);
        return answer.toString();
    }

    /**
     * A YAML dump without its top-level entries of the given kinds, as {@code - restConfiguration:}, or null when the
     * dump is null.
     */
    static String withoutBlocks(String yaml, Set<String> kinds) {
        if (yaml == null) {
            return null;
        }
        StringBuilder answer = new StringBuilder();
        boolean skip = false;
        for (String line : yaml.split("\n", -1)) {
            if (line.startsWith("- ") || line.startsWith("---") || line.startsWith("...")) {
                Matcher m = ENTRY_KEY.matcher(line);
                skip = m.lookingAt() && kinds.contains(m.group(1));
            }
            if (!skip) {
                answer.append(line).append('\n');
            }
        }
        // split with -1 gives an empty last item for the line end at the end of the dump
        answer.setLength(Math.max(0, answer.length() - 1));
        return answer.toString();
    }

    private static void appendBlock(StringBuilder answer, List<String> block) {
        if (block != null) {
            for (String line : block) {
                answer.append(line).append('\n');
            }
        }
    }

    /**
     * The file name of each input file in an output directory: its own name, or, when several input files have the same
     * name, the name of their parent directory, a dash and their name ({@code orders-routes.yaml}), or, when these
     * clash too, their name with a number before the extension ({@code routes-1.yaml}, {@code action-1.kamelet.yaml},
     * as Camel picks the loader of a file by all its extensions). Every name is allocated against the names of all the
     * input files and the names already allocated, so no two input files get the same name and no generated name is the
     * name of another input file.
     */
    static Map<Path, String> outputNames(List<String> files) {
        Map<String, List<Path>> byName = new LinkedHashMap<>();
        for (String f : files) {
            Path p = sourcePath(f);
            List<Path> same = byName.computeIfAbsent(p.getFileName().toString(), k -> new ArrayList<>());
            if (!same.contains(p)) {
                same.add(p);
            }
        }
        // the names of the input files are reserved: a generated name must not be one of them
        Set<String> taken = new HashSet<>(byName.keySet());
        Map<Path, String> answer = new LinkedHashMap<>();
        for (Map.Entry<String, List<Path>> e : byName.entrySet()) {
            if (e.getValue().size() == 1) {
                answer.put(e.getValue().get(0), e.getKey());
            }
        }
        for (Map.Entry<String, List<Path>> e : byName.entrySet()) {
            String name = e.getKey();
            List<Path> same = e.getValue();
            if (same.size() == 1) {
                continue;
            }
            Set<String> prefixed = new HashSet<>();
            for (Path p : same) {
                prefixed.add(withParent(p));
            }
            boolean unique = prefixed.size() == same.size() && prefixed.stream().noneMatch(taken::contains);
            int n = 1;
            for (Path p : same) {
                String answerName;
                if (unique) {
                    answerName = withParent(p);
                } else {
                    do {
                        answerName = FileUtil.onlyName(name, false) + "-" + n++ + "." + FileUtil.onlyExt(name, false);
                    } while (taken.contains(answerName));
                }
                taken.add(answerName);
                answer.put(p, answerName);
            }
        }
        return answer;
    }

    private static String withParent(Path p) {
        Path parent = p.getParent() != null ? p.getParent().getFileName() : null;
        return parent != null ? parent + "-" + p.getFileName() : p.getFileName().toString();
    }

    /**
     * The file name in an output directory for what was not loaded from one of the input files
     */
    static String unattributedName(Collection<String> names) {
        String answer = "normalized.yaml";
        for (int i = 1; names.contains(answer); i++) {
            answer = "normalized-" + i + ".yaml";
        }
        return answer;
    }

    /**
     * The input file that a path of the output is, or null when it is none of them
     */
    private static String inputAt(Path target, List<String> inputs) {
        if (!Files.exists(target)) {
            return null;
        }
        for (String n : inputs) {
            Path input = sourcePath(n);
            try {
                if (Files.exists(input) && Files.isSameFile(target, input)) {
                    return n;
                }
            } catch (IOException e) {
                // not the same file
            }
        }
        return null;
    }

    private static Path sourcePath(String name) {
        String n = name.startsWith("file:") ? name.substring(5) : name;
        return Path.of(n).toAbsolutePath().normalize();
    }

    private static String readFile(String name) {
        try {
            String n = name.startsWith("file:") ? name.substring(5) : name;
            Path p = Path.of(n);
            return Files.isRegularFile(p) ? Files.readString(p) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String waitForDumpFile(Path dumpFile) {
        StopWatch watch = new StopWatch();
        while (watch.taken() < 5000) {
            try {
                Thread.sleep(100);

                if (Files.exists(dumpFile)) {
                    try (InputStream is = Files.newInputStream(dumpFile)) {
                        return IOHelper.loadText(is);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                // ignore
            }
        }
        return null;
    }

    private static boolean matchFile(String name) {
        String no = FileUtil.onlyName(name, true).toLowerCase(Locale.ROOT);
        if (IGNORE_FILE.equals(no)) {
            return false;
        }
        String ext = FileUtil.onlyExt(name, true);
        if (ext == null) {
            return false;
        }
        ext = ext.toLowerCase(Locale.ROOT);
        return "yml".equals(ext) || "yaml".equals(ext);
    }
}
