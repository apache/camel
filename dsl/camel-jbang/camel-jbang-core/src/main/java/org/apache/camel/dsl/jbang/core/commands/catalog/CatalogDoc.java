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
package org.apache.camel.dsl.jbang.core.commands.catalog;

import java.awt.*;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import com.github.freva.asciitable.AsciiTable;
import com.github.freva.asciitable.Column;
import com.github.freva.asciitable.HorizontalAlign;
import com.github.freva.asciitable.OverflowBehaviour;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.assist.KameletDefinitions;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.MavenResolverMixin;
import org.apache.camel.dsl.jbang.core.commands.QuarkusPlatformMixin;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogDocs;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogSamples;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.jbang.core.common.RuntimeCompletionCandidates;
import org.apache.camel.dsl.jbang.core.common.RuntimeTypeConverter;
import org.apache.camel.dsl.jbang.core.common.TerminalWidthHelper;
import org.apache.camel.dsl.jbang.run.catalog.KameletCatalogHelper;
import org.apache.camel.dsl.jbang.run.catalog.KameletModel;
import org.apache.camel.dsl.jbang.run.catalog.KameletOptionModel;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.main.util.SuggestSimilarHelper;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.BaseOptionModel;
import org.apache.camel.tooling.model.BodyTypeModel;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.DataFormatModel;
import org.apache.camel.tooling.model.DstWorldModel;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.tooling.model.JsonMapper;
import org.apache.camel.tooling.model.LanguageModel;
import org.apache.camel.tooling.model.MainModel;
import org.apache.camel.tooling.model.OtherModel;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

import static org.apache.camel.dsl.jbang.core.commands.catalog.CatalogBaseCommand.findComponentNames;

@CommandDefinition(name = "doc", description = "Shows documentation for kamelet, component, EIP, and other Camel resources",
                   generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel doc kafka",
                           "  camel doc timer",
                           "  camel doc aws-s3-source",
                           "  camel doc jsonpath",
                           "  camel doc split",
                           "  camel doc kafka --example",
                           "  camel doc split --example",
                           "  camel doc jsonpath --example --json" })
public class CatalogDoc extends CamelCommand {

    @Argument(paramLabel = "name", required = true,
              description = "Name of kamelet, component, dataformat, language, EIP, or other Camel resource"
                            + " (prefix with eip: for an EIP with the name of a component, such as eip:log)")
    String name;

    @Option(name = "camel-version", description = "To use a different Camel version than the default version")
    String camelVersion;

    @Option(name = "runtime", description = "Runtime (${COMPLETION-CANDIDATES})", completer = RuntimeCompletionCandidates.class,
            converter = RuntimeTypeConverter.class)
    RuntimeType runtime;

    @Mixin
    MavenResolverMixin mavenResolver;

    @Mixin
    QuarkusPlatformMixin quarkusPlatform;

    @Option(name = "url", hasValue = false, description = "Prints the link to the online documentation on the Camel website",
            defaultValue = "false")
    boolean url;

    @Option(name = "open-url", hasValue = false,
            description = "Opens the online documentation form the Camel website in the web browser", defaultValue = "false")
    boolean openUrl;

    @Option(name = "filter", description = "Filter option listed in tables by name, description, or group")
    String filter;

    @Option(name = "header", hasValue = false, description = "Whether to display component message headers",
            defaultValue = "false")
    boolean headers;

    @Option(name = "example", hasValue = false,
            description = "Prints validated YAML samples from the documentation of the EIP, component, data format or"
                          + " language (a component whose documentation has none gets a route generated from its"
                          + " endpoint syntax)",
            defaultValue = "false")
    boolean example;

    @Option(name = "kamelets-version", description = "Apache Camel Kamelets version (auto-detected from classpath if not set)")
    String kameletsVersion;

    @Option(name = "json", hasValue = false,
            description = "Output in JSON Format: the documentation the MCP tool camel_catalog_doc gives")
    boolean jsonOutput;

    /** The sides of the body types, as the documentation pages name them. */
    private static final Map<String, String> BODY_SIDES = Map.ofEntries(
            Map.entry(BodyTypeModel.CONSUMER_OUT, "Consumer"),
            Map.entry(BodyTypeModel.CONSUMER_REPLY, "Consumer reply"),
            Map.entry(BodyTypeModel.PRODUCER_IN, "Producer input"),
            Map.entry(BodyTypeModel.PRODUCER_OUT, "Producer output"),
            Map.entry(BodyTypeModel.MARSHAL_IN, "Marshal input"),
            Map.entry(BodyTypeModel.MARSHAL_OUT, "Marshal output"),
            Map.entry(BodyTypeModel.UNMARSHAL_IN, "Unmarshal input"),
            Map.entry(BodyTypeModel.UNMARSHAL_OUT, "Unmarshal output"),
            Map.entry(BodyTypeModel.EXPRESSION_IN, "Expression input"),
            Map.entry(BodyTypeModel.EXPRESSION_OUT, "Expression result"),
            Map.entry(BodyTypeModel.EIP_IN, "EIP input"),
            Map.entry(BodyTypeModel.EIP_OUT, "EIP output"),
            Map.entry(BodyTypeModel.EIP_STEPS, "Steps"));

    CamelCatalog catalog;

    CamelCatalog loadCatalog() throws Exception {
        return CatalogBaseCommand.loadCatalog(runtime, camelVersion, quarkusPlatform, mavenResolver);
    }

    @Override
    public Integer doCall() throws Exception {
        if (kameletsVersion == null) {
            kameletsVersion = VersionHelper.extractKameletsVersion();
        }
        this.catalog = loadCatalog();

        String prefix = StringHelper.before(name, ":");
        if (prefix != null) {
            name = StringHelper.after(name, ":");
        }

        if (example) {
            return printSamples(prefix);
        }

        if (jsonOutput) {
            JsonObject doc = docJson(prefix);
            if (doc != null) {
                JsonOutput.print(printer(), doc);
                return 0;
            }
            // not found: the same error as the text
        }

        // special for camel-main
        if ("main".equals(name)) {
            MainModel mm = catalog.mainModel();
            if (mm != null) {
                docMain(mm);
                return 0;
            }
        }

        if (prefix == null || "component".equals(prefix)) {
            ComponentModel cm = catalog.componentModel(name);
            if (cm != null) {
                docComponent(cm);
                return 0;
            }
        }
        if (prefix == null || "dataformat".equals(prefix)) {
            DataFormatModel dm = catalog.dataFormatModel(name);
            if (dm != null) {
                docDataFormat(dm);
                return 0;
            }
        }
        if (prefix == null || "language".equals(prefix)) {
            LanguageModel lm = catalog.languageModel(name);
            if (lm != null) {
                docLanguage(lm);
                return 0;
            }
        }
        if (prefix == null || "other".equals(prefix)) {
            OtherModel om = catalog.otherModel(name);
            if (om != null) {
                docOther(om);
                return 0;
            }
        }
        if (prefix == null || "eip".equals(prefix)) {
            EipModel em = catalog.eipModel(name);
            if (em != null) {
                docEip(em);
                return 0;
            }
        }
        // last, as the Kamelet catalog is downloaded (a component is documented also offline)
        if (prefix == null || "kamelet".equals(prefix)) {
            KameletModel km = KameletCatalogHelper.loadKameletModel(name, kameletsVersion, mavenResolver.repos());
            if (km != null) {
                docKamelet(km);
                return 0;
            }
        }

        throw notFound(prefix);
    }

    /**
     * The error of a name that is not found (of the kind of the prefix, when one is given), with the names it is
     * similar to.
     */
    private CliException notFound(String prefix) throws Exception {
        if (prefix == null) {
            // guess if a kamelet
            List<String> suggestions;
            boolean kamelet = name.endsWith("-sink") || name.endsWith("-source") || name.endsWith("-action");
            if (kamelet) {
                // kamelet names
                suggestions
                        = SuggestSimilarHelper.didYouMean(
                                KameletCatalogHelper.findKameletNames(kameletsVersion, mavenResolver.repos()), name);
            } else {
                // assume its a component
                suggestions = SuggestSimilarHelper.didYouMean(findComponentNames(catalog), name);
            }
            if (!suggestions.isEmpty()) {
                String type = kamelet ? "kamelet" : "component";
                return CliException.notFound(
                        "Camel %s: %s not found. Did you mean? %s".formatted(type, name, String.join(", ", suggestions)));
            } else {
                return CliException.notFound("Camel resource: " + name + " not found");
            }
        } else {
            List<String> suggestions = switch (prefix) {
                case "kamelet" ->
                    SuggestSimilarHelper
                            .didYouMean(KameletCatalogHelper.findKameletNames(kameletsVersion, mavenResolver.repos()), name);
                case "component" -> SuggestSimilarHelper.didYouMean(findComponentNames(catalog), name);
                case "dataformat" -> SuggestSimilarHelper.didYouMean(catalog.findDataFormatNames(), name);
                case "language" -> SuggestSimilarHelper.didYouMean(catalog.findLanguageNames(), name);
                case "other" -> SuggestSimilarHelper.didYouMean(catalog.findOtherNames(), name);
                case "eip" -> SuggestSimilarHelper.didYouMean(catalog.findModelNames(), name);
                default -> List.of();
            };
            if (!suggestions.isEmpty()) {
                return CliException.notFound(
                        "Camel %s: %s not found. Did you mean? %s".formatted(prefix, name, String.join(", ", suggestions)));
            } else {
                return CliException.notFound("Camel %s: %s not found.".formatted(prefix, name));
            }
        }
    }

    /**
     * The documentation in JSON mode, in the same order as the text: the documentation the MCP tool camel_catalog_doc
     * gives (all options), or <tt>null</tt> when there is none.
     */
    private JsonObject docJson(String prefix) throws Exception {
        if ("main".equals(name) && catalog.mainModel() != null) {
            return CatalogDocs.catalogDoc(catalog, name, null, null, filter, "all", false, false, null);
        }
        if (prefix == null || !"kamelet".equals(prefix) && !"other".equals(prefix)) {
            JsonObject doc = CatalogDocs.catalogDoc(catalog, name, null, prefix, filter, "all", headers, false, null);
            if (doc.get("error") == null) {
                return doc;
            }
        }
        if (prefix == null || "other".equals(prefix)) {
            OtherModel om = catalog.otherModel(name);
            if (om != null && JsonMapper.asJsonObject(om).get("other") instanceof JsonObject other) {
                JsonObject doc = new JsonObject();
                doc.put("kind", "other");
                doc.putAll(other);
                return doc;
            }
        }
        if (prefix == null || "kamelet".equals(prefix)) {
            // the Kamelets of the version and repositories asked for, not only the ones of the CLI
            KameletModel km = KameletCatalogHelper.loadKameletModel(name, kameletsVersion, mavenResolver.repos());
            if (km != null) {
                return CatalogDocs.kameletDoc(KameletDefinitions.of(km, "the Kamelet catalog " + kameletsVersion), catalog);
            }
        }
        return null;
    }

    /** The kinds of the samples of --example, as camel_catalog_sample names them. */
    private static final List<String> SAMPLE_KINDS = List.of("eip", "component", "dataformat", "language");

    /**
     * Prints the samples of --example: the YAML samples of the documentation, as the MCP tool camel_catalog_sample
     * gives them, for what camel doc documents with the name (a component before a data format, a language and an EIP,
     * as without --example). A component whose documentation has no YAML example gets a route generated from its
     * endpoint syntax.
     */
    private int printSamples(String prefix) throws Exception {
        String kind = prefix;
        if (prefix == null) {
            if (catalog.componentModel(name) != null) {
                kind = "component";
            } else if (catalog.dataFormatModel(name) != null) {
                kind = "dataformat";
            } else if (catalog.languageModel(name) != null) {
                kind = "language";
            } else if ("main".equals(name) || catalog.otherModel(name) != null || name.endsWith("-sink")
                    || name.endsWith("-source") || name.endsWith("-action")) {
                throw noSampleKind(name);
            } else {
                // an EIP, an entry of a route file (beans, routeConfiguration) or another name of an EIP (dedup)
                kind = "eip";
            }
        } else if ("kamelet".equals(prefix) || "other".equals(prefix)) {
            throw noSampleKind(prefix + ":" + name);
        } else if (!SAMPLE_KINDS.contains(prefix) || !"eip".equals(prefix) && !hasModel(prefix)) {
            throw notFound(prefix);
        }

        // the catalog of an older Camel version has no doc pages: the samples of the version of the CLI
        CamelCatalog samplesCatalog = catalog;
        String versionNote = null;
        if (catalog.asciiDoc("log-component") == null) {
            samplesCatalog = new DefaultCamelCatalog();
            versionNote = "The catalog of Camel " + catalog.getCatalogVersion() + " has no doc pages (the catalog has them"
                          + " since Camel 4.22), so these samples are for Camel " + samplesCatalog.getCatalogVersion()
                          + ", the version of the Camel CLI.";
        }

        JsonObject answer = CatalogSamples.sample(samplesCatalog, kind, name, CatalogSamples.DEFAULT_LIMIT);
        boolean found = answer.get("error") == null && answer.get("samples") instanceof JsonArray samples
                && !samples.isEmpty();
        if (!found) {
            if ("eip".equals(kind) && catalog.eipModel(name) == null) {
                throw notFound(prefix);
            }
            if (!"component".equals(kind)) {
                throw CliException.notFound("No sample for %s: the documentation of the %s %s has no YAML example;"
                        .formatted(name, name, kindLabel(kind))
                                            + " camel doc %s gives its options".formatted(docName(prefix)));
            }
            answer = generatedSample(catalog.componentModel(name), answer);
        }
        if (versionNote != null) {
            JsonObject first = new JsonObject();
            first.put("camelVersionNote", versionNote);
            first.putAll(answer);
            answer = first;
        }

        if (jsonOutput) {
            JsonOutput.print(printer(), answer);
        } else {
            printSamples(answer, found);
        }
        return 0;
    }

    private boolean hasModel(String kind) {
        return switch (kind) {
            case "component" -> catalog.componentModel(name) != null;
            case "dataformat" -> catalog.dataFormatModel(name) != null;
            case "language" -> catalog.languageModel(name) != null;
            default -> catalog.eipModel(name) != null;
        };
    }

    private String docName(String prefix) {
        return prefix != null ? prefix + ":" + name : name;
    }

    private static CliException noSampleKind(String name) {
        return CliException.notFound("No sample for %s: --example has samples of an EIP, component, data format or"
                .formatted(name)
                                     + " language; camel doc %s gives its documentation".formatted(name));
    }

    private static String kindLabel(String kind) {
        return switch (kind) {
            case "eip" -> "EIP";
            case "dataformat" -> "data format";
            default -> kind;
        };
    }

    /**
     * The answer for a component whose documentation has no YAML example: a route generated from the endpoint syntax,
     * as the one sample.
     */
    private JsonObject generatedSample(ComponentModel cm, JsonObject answer) {
        JsonObject result = new JsonObject();
        result.put("name", cm.getScheme());
        result.put("kind", "component");
        result.put("placement", answer.get("placement") != null
                ? answer.get("placement") : CatalogSamples.placement(catalog, "component", cm.getScheme()));
        JsonObject sample = new JsonObject();
        sample.put("source", "generated from the endpoint syntax (the documentation has no YAML route example)");
        sample.put("yaml", generatedRoute(cm));
        result.put("samples", new JsonArray(List.of(sample)));
        result.put("count", 1);
        return result;
    }

    private void printSamples(JsonObject answer, boolean fromDocs) {
        String kind = answer.getString("kind");
        String sampleName = answer.getString("name");
        if (answer.get("camelVersionNote") != null) {
            printer().println("# " + answer.getString("camelVersionNote"));
        }
        // an entry of a route file, such as beans, is not an EIP
        String label = "eip".equals(kind) && catalog.eipModel(sampleName) == null ? "entry" : kindLabel(kind);
        printer().println("# Samples of the " + sampleName + " " + label);
        printer().println("# Where: " + answer.getString("placement"));
        for (String key : List.of("note", "trigger")) {
            if (answer.get(key) instanceof String text) {
                // the notes name the MCP tool that gives the options of a name; here that is camel doc
                printer().println("# Note: " + text.replace("camel_catalog_doc ", "camel doc "));
            }
        }
        if (answer.get("recipeAvailable") instanceof JsonArray recipes) {
            for (Object id : recipes) {
                printer().println("# Recipe with the complete route: camel catalog recipe --id=" + id);
            }
        }
        JsonArray samples = (JsonArray) answer.get("samples");
        for (Object o : samples) {
            JsonObject sample = (JsonObject) o;
            String yaml = sample.getString("yaml");
            printer().println();
            printer().println("# Source: " + sample.getString("source"));
            printer().print(yaml.endsWith("\n") ? yaml : yaml + "\n");
        }
        if (fromDocs && answer.get("count") instanceof Number count && count.intValue() > samples.size()) {
            printer().println();
            printer().printf("# %d of the %d samples of the documentation%n", samples.size(), count.intValue());
        }
        if (!fromDocs) {
            printer().println();
            printer().println("# Save to a file and run with:");
            printer().println("#   camel run my-route.yaml");
        }
    }

    /** A minimal route with the component, generated from its endpoint syntax. */
    String generatedRoute(ComponentModel cm) {
        String uri = buildExampleUri(cm);
        StringBuilder sb = new StringBuilder();
        sb.append("- route:\n");
        sb.append("    from:\n");
        // the canonical YAML DSL, as the samples of the documentation: the steps under from
        if (cm.isProducerOnly()) {
            sb.append("      uri: \"timer:tick\"\n");
            sb.append("      parameters:\n");
            sb.append("        period: 1000\n");
            sb.append("      steps:\n");
            sb.append("        - to:\n");
            sb.append("            uri: \"").append(uri).append("\"\n");
        } else {
            sb.append("      uri: \"").append(uri).append("\"\n");
            sb.append("      steps:\n");
            sb.append("        - to:\n");
            sb.append("            uri: \"log:").append(cm.getScheme()).append("\"\n");
        }
        return sb.toString();
    }

    private String buildExampleUri(ComponentModel cm) {
        String scheme = cm.getScheme();
        List<ComponentModel.EndpointOptionModel> pathOptions = cm.getEndpointPathOptions();
        if (pathOptions.isEmpty()) {
            return scheme;
        }
        List<String> pathValues = new ArrayList<>();
        for (ComponentModel.EndpointOptionModel opt : pathOptions) {
            Object dv = opt.getDefaultValue();
            if (dv != null && !dv.toString().isEmpty()) {
                pathValues.add(dv.toString());
            } else if (opt.getEnums() != null && !opt.getEnums().isEmpty()) {
                pathValues.add(opt.getEnums().get(0));
            } else {
                pathValues.add("my" + capitalize(opt.getName()));
            }
        }
        String syntax = cm.getSyntax();
        if (syntax != null) {
            String result = syntax;
            for (ComponentModel.EndpointOptionModel opt : pathOptions) {
                Object dv = opt.getDefaultValue();
                String value;
                if (dv != null && !dv.toString().isEmpty()) {
                    value = dv.toString();
                } else if (opt.getEnums() != null && !opt.getEnums().isEmpty()) {
                    value = opt.getEnums().get(0);
                } else {
                    value = "my" + capitalize(opt.getName());
                }
                result = result.replace(opt.getName(), value);
            }
            return result;
        }
        return scheme + ":" + String.join("/", pathValues);
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private void docKamelet(KameletModel km) throws Exception {
        String link = websiteLink("kamelet", name, kameletsVersion);
        if (openUrl) {
            if (link != null) {
                Desktop.getDesktop().browse(new URI(link));
            }
            return;
        }
        if (url) {
            if (link != null) {
                printer().println(link);
            }
            return;
        }

        printer().printf("Kamelet Name: %s%n", km.name);
        printer().printf("Kamelet Type: %s%n", km.type);
        printer().println("Support Level: " + km.supportLevel);
        printer().println("");
        printer().printf("%s%n", km.description);
        printer().println("");
        if (km.dependencies != null && !km.dependencies.isEmpty()) {
            printer().println("");
            for (String dep : km.dependencies) {
                MavenGav gav = MavenGav.parseGav(dep);
                if ("camel-core".equals(gav.getArtifactId())) {
                    // camel-core is implied so skip
                    continue;
                }
                printer().println("    <dependency>");
                printer().println("        <groupId>" + gav.getGroupId() + "</groupId>");
                printer().println("        <artifactId>" + gav.getArtifactId() + "</artifactId>");
                String v = gav.getVersion();
                if (v == null && "org.apache.camel".equals(gav.getGroupId())) {
                    v = catalog.getCatalogVersion();
                }
                if (v != null) {
                    printer().println("        <version>" + v + "</version>");
                }
                if (gav.getScope() != null) {
                    printer().println("        <scope>" + gav.getScope() + "</scope>");
                }
                printer().println("    </dependency>");
            }
            printer().println("");
        }
        if (km.properties != null && !km.properties.isEmpty()) {
            var filtered = filterKameletOptions(filter, km.properties.values());
            int total1 = km.properties.size();
            var total2 = filtered.size();
            if (total1 == total2) {
                printer().printf("The %s kamelet supports (total: %s) options, which are listed below.%n%n", km.name, total1);
            } else {
                printer().printf("The %s kamelet supports (total: %s match-filter: %s) options, which are listed below.%n%n",
                        km.name, total1, total2);
            }
            int[] kw = docColumnWidths5(35, 80, 25, 25, 40);
            printer().println(AsciiTable.getTable(AsciiTable.FANCY_ASCII, filtered, Arrays.asList(
                    new Column().header("NAME").dataAlign(HorizontalAlign.LEFT)
                            .maxWidth(kw[0], OverflowBehaviour.NEWLINE)
                            .with(r -> r.name),
                    new Column().header("DESCRIPTION").dataAlign(HorizontalAlign.LEFT)
                            .maxWidth(kw[1], OverflowBehaviour.NEWLINE)
                            .with(this::getDescription),
                    new Column().header("DEFAULT").dataAlign(HorizontalAlign.LEFT)
                            .maxWidth(kw[2], OverflowBehaviour.NEWLINE)
                            .with(r -> r.defaultValue),
                    new Column().header("TYPE").dataAlign(HorizontalAlign.LEFT)
                            .maxWidth(kw[3], OverflowBehaviour.NEWLINE)
                            .with(r -> r.type),
                    new Column().header("EXAMPLE").dataAlign(HorizontalAlign.LEFT)
                            .maxWidth(kw[4], OverflowBehaviour.NEWLINE)
                            .with(r -> r.example))));
            printer().println("");
        }

        if (link != null) {
            printer().println(link);
            printer().println("");
        }
    }

    private void docMain(MainModel mm) throws Exception {
        String link = websiteLink("other", name, catalog.getCatalogVersion());
        if (openUrl) {
            if (link != null) {
                Desktop.getDesktop().browse(new URI(link));
            }
            return;
        }
        if (url) {
            if (link != null) {
                printer().println(link);
            }
            return;
        }

        printer().printf("Name: %s%n", "main");
        printer().printf("Since: %s%n", "3.0");
        printer().println("");
        printer().printf("%s%n",
                "This module is used for running Camel standalone via a main class extended from camel-main.");
        printer().println("");
        printer().println("    <dependency>");
        printer().println("        <groupId>" + "org.apache.camel" + "</groupId>");
        printer().println("        <artifactId>" + "camel-main" + "</artifactId>");
        printer().println("        <version>" + catalog.getCatalogVersion() + "</version>");
        printer().println("    </dependency>");
        printer().println("");

        printer().printf("%s%n%n%n",
                "When running Camel via camel-main you can configure Camel in the application.properties file");

        for (MainModel.MainGroupModel g : mm.getGroups()) {
            // the options of a nested group (such as camel.security.jasypt) are listed in a table of their own
            var go = filterMain(g.getName(), null, mm.getGroupOptions(g));
            var filtered = filter(filter, go);
            var total1 = go.size();
            var total2 = filtered.size();
            if (total2 > 0) {
                if (total1 == total2) {
                    printer().printf("%s (total: %s):%n", g.getDescription(), total1);
                } else {
                    printer().printf("%s options (total: %s match-filter: %s):%n", g.getDescription(), total1, total2);
                }
                int[] mw = docColumnWidths(40, 80, 25, 25);
                printer().println(AsciiTable.getTable(AsciiTable.FANCY_ASCII, filtered, Arrays.asList(
                        new Column().header("NAME").dataAlign(HorizontalAlign.LEFT)
                                .maxWidth(mw[0], OverflowBehaviour.NEWLINE)
                                .with(this::getName),
                        new Column().header("DESCRIPTION").dataAlign(HorizontalAlign.LEFT)
                                .maxWidth(mw[1], OverflowBehaviour.NEWLINE)
                                .with(this::getDescription),
                        new Column().header("DEFAULT").dataAlign(HorizontalAlign.LEFT)
                                .maxWidth(mw[2], OverflowBehaviour.NEWLINE)
                                .with(r -> r.getShortDefaultValue(mw[2])),
                        new Column().header("TYPE").dataAlign(HorizontalAlign.LEFT)
                                .maxWidth(mw[3], OverflowBehaviour.NEWLINE)
                                .with(BaseOptionModel::getShortJavaType))));
                printer().println("");
                printer().println("");
            }
        }

        if (link != null) {
            printer().println(link);
            printer().println("");
        }
    }

    private void docComponent(ComponentModel cm) throws Exception {
        String link = websiteLink("component", name, catalog.getCatalogVersion());
        if (openUrl) {
            if (link != null) {
                Desktop.getDesktop().browse(new URI(link));
            }
            return;
        }
        if (url) {
            if (link != null) {
                printer().println(link);
            }
            return;
        }

        if (cm.isDeprecated()) {
            printer().printf("Component Name: %s (deprecated)%n", cm.getName());
        } else {
            printer().printf("Component Name: %s%n", cm.getName());
        }
        printSince(fixQuarkusSince(cm.getFirstVersionShort()));
        printer().println("");
        if (cm.isProducerOnly()) {
            printer().println("Only producer is supported");
        } else if (cm.isConsumerOnly()) {
            printer().println("Only consumer is supported");
        } else {
            printer().println("Both producer and consumer are supported");
        }

        printer().println("");
        printer().printf("%s%n", cm.getDescription());
        printer().println("");
        printer().println("    <dependency>");
        printer().println("        <groupId>" + cm.getGroupId() + "</groupId>");
        printer().println("        <artifactId>" + cm.getArtifactId() + "</artifactId>");
        printer().println("        <version>" + cm.getVersion() + "</version>");
        printer().println("    </dependency>");
        printer().println("");
        printer().printf("The %s endpoint is configured using URI syntax:%n", cm.getName());
        printer().println("");
        printer().printf("    %s%n", cm.getSyntax());
        printer().println("");
        printer().println("with the following path and query parameters:");
        printer().println("");
        printer().printf("Path parameters (%s):%n", cm.getEndpointPathOptions().size());
        printer().println(optionTable(cm.getEndpointPathOptions()));
        printer().println("");
        var filtered = filter(filter, cm.getEndpointParameterOptions());
        var total1 = cm.getEndpointParameterOptions().size();
        var total2 = filtered.size();
        if (total1 == total2) {
            printer().printf("Query parameters (total: %s):%n", total1);
        } else {
            printer().printf("Query parameters (total: %s match-filter: %s):%n", total1, total2);
        }
        printer().println(optionTable(filtered));
        printer().println("");

        if (headers && !cm.getEndpointHeaders().isEmpty()) {
            filtered = filter(filter, cm.getEndpointHeaders());
            total1 = cm.getEndpointHeaders().size();
            total2 = filtered.size();
            if (total1 == total2) {
                printer().printf("Message headers (total: %s):%n", total1);
            } else {
                printer().printf("Message headers (total: %s match-filter: %s):%n", total1, total2);
            }
            printer().println(optionTable(filtered));
            printer().println("");
        }
        printBodyTypes(cm.getBodyTypes());
        printDstWorlds(cm.getDstWorlds());

        if (link != null) {
            printer().println(link);
            printer().println("");
        }
    }

    private void docDataFormat(DataFormatModel dm) throws Exception {
        String link = websiteLink("dataformat", name, catalog.getCatalogVersion());
        if (openUrl) {
            if (link != null) {
                Desktop.getDesktop().browse(new URI(link));
            }
            return;
        }
        if (url) {
            if (link != null) {
                printer().println(link);
            }
            return;
        }

        if (dm.isDeprecated()) {
            printer().printf("Dataformat Name: %s (deprecated)%n", dm.getName());
        } else {
            printer().printf("Dataformat Name: %s%n", dm.getName());
        }
        printSince(fixQuarkusSince(dm.getFirstVersionShort()));
        printer().println("");
        printer().printf("%s%n", dm.getDescription());
        printer().println("");
        printer().println("    <dependency>");
        printer().println("        <groupId>" + dm.getGroupId() + "</groupId>");
        printer().println("        <artifactId>" + dm.getArtifactId() + "</artifactId>");
        printer().println("        <version>" + dm.getVersion() + "</version>");
        printer().println("    </dependency>");
        printer().println("");
        var filtered = filter(filter, dm.getOptions());
        var total1 = dm.getOptions().size();
        var total2 = filtered.size();
        if (total1 == total2) {
            printer().printf("The %s dataformat supports (total: %s) options, which are listed below.%n%n", dm.getName(),
                    total1);
        } else {
            printer().printf("The %s dataformat supports (total: %s match-filter: %s) options, which are listed below.%n%n",
                    dm.getName(), total1, total2);
        }
        printer().println(optionTable(filtered));
        printer().println("");
        printBodyTypes(dm.getBodyTypes());

        if (link != null) {
            printer().println(link);
            printer().println("");
        }
    }

    private void docLanguage(LanguageModel lm) throws Exception {
        String link = websiteLink("language", name, catalog.getCatalogVersion());
        if (openUrl) {
            if (link != null) {
                Desktop.getDesktop().browse(new URI(link));
            }
            return;
        }
        if (url) {
            if (link != null) {
                printer().println(link);
            }
            return;
        }

        if (lm.isDeprecated()) {
            printer().printf("Language Name: %s (deprecated)%n", lm.getName());
        } else {
            printer().printf("Language Name: %s%n", lm.getName());
        }
        printSince(fixQuarkusSince(lm.getFirstVersionShort()));
        printer().println("");
        printer().printf("%s%n", lm.getDescription());
        printer().println("");
        printer().println("    <dependency>");
        printer().println("        <groupId>" + lm.getGroupId() + "</groupId>");
        printer().println("        <artifactId>" + lm.getArtifactId() + "</artifactId>");
        printer().println("        <version>" + lm.getVersion() + "</version>");
        printer().println("    </dependency>");
        printer().println("");
        var filtered = filter(filter, lm.getOptions());
        var total1 = lm.getOptions().size();
        var total2 = filtered.size();
        if (total1 == total2) {
            printer().printf("The %s language supports (total: %s) options, which are listed below.%n%n", lm.getName(),
                    total1);
        } else {
            printer().printf("The %s language supports (total: %s match-filter: %s) options, which are listed below.%n%n",
                    lm.getName(), total1, total2);
        }
        printer().println(optionTable(filtered));
        printer().println("");
        printBodyTypes(lm.getBodyTypes());

        if (link != null) {
            printer().println(link);
            printer().println("");
        }
    }

    private void docOther(OtherModel om) throws Exception {
        String link = websiteLink("other", name, catalog.getCatalogVersion());
        if (openUrl) {
            if (link != null) {
                Desktop.getDesktop().browse(new URI(link));
            }
            return;
        }
        if (url) {
            if (link != null) {
                printer().println(link);
            }
            return;
        }

        if (om.isDeprecated()) {
            printer().printf("Miscellaneous Name: %s (deprecated)%n", om.getName());
        } else {
            printer().printf("Miscellaneous Name: %s%n", om.getName());
        }
        printSince(fixQuarkusSince(om.getFirstVersionShort()));
        printer().println("");
        printer().printf("%s%n", om.getDescription());
        printer().println("");
        printer().println("    <dependency>");
        printer().println("        <groupId>" + om.getGroupId() + "</groupId>");
        printer().println("        <artifactId>" + om.getArtifactId() + "</artifactId>");
        printer().println("        <version>" + om.getVersion() + "</version>");
        printer().println("    </dependency>");
        printer().println("");

        if (link != null) {
            printer().println(link);
            printer().println("");
        }
    }

    private void docEip(EipModel em) throws Exception {
        String link = websiteLink("eip", em.getName(), catalog.getCatalogVersion());
        if (openUrl) {
            if (link != null) {
                Desktop.getDesktop().browse(new URI(link));
            }
            return;
        }
        if (url) {
            if (link != null) {
                printer().println(link);
            }
            return;
        }

        if (em.isDeprecated()) {
            printer().printf("EIP Name: %s (deprecated)%n", em.getName());
        } else {
            printer().printf("EIP Name: %s%n", em.getName());
        }
        printSince(fixQuarkusSince(em.getFirstVersionShort()));
        printer().println("");
        printer().printf("%s%n", em.getDescription());
        printer().println("");
        var filtered = filter(filter, em.getOptions());
        var total1 = em.getOptions().size();
        var total2 = filtered.size();
        if (total1 == total2) {
            printer().printf("The %s EIP supports (total: %s) options, which are listed below.%n%n", em.getName(), total1);
        } else {
            printer().printf("The %s EIP supports (total: %s match-filter: %s) options, which are listed below.%n%n",
                    em.getName(), total1, total2);
        }
        printer().println(optionTable(filtered));
        printer().println("");
        printBodyTypes(em.getBodyTypes());

        if (link != null) {
            printer().println(link);
            printer().println("");
        }
    }

    private int[] docColumnWidths(int nameMax, int descMax, int defaultMax, int typeMax) {
        int tw = terminalWidth();
        int borders = TerminalWidthHelper.fancyBorderOverhead(4);
        int totalPreferred = nameMax + descMax + defaultMax + typeMax;
        return new int[] {
                TerminalWidthHelper.scaleWidth(tw, borders, nameMax, 12, totalPreferred),
                TerminalWidthHelper.scaleWidth(tw, borders, descMax, 15, totalPreferred),
                TerminalWidthHelper.scaleWidth(tw, borders, defaultMax, 8, totalPreferred),
                TerminalWidthHelper.scaleWidth(tw, borders, typeMax, 8, totalPreferred)
        };
    }

    /**
     * The message body at each side, as the body types of the catalog say (CAMEL-24961) and the documentation page
     * shows it: one line per side, with the default options. Nothing when the catalog does not say.
     */
    private void printBodyTypes(Map<String, BodyTypeModel> bodyTypes) {
        if (bodyTypes.isEmpty()) {
            return;
        }
        JsonObject lines = CatalogDocs.bodyTypes(bodyTypes);
        // the side in one line (Expression result, with the padding of the cell), the body in the rest of the terminal
        int sideWidth = BODY_SIDES.values().stream().mapToInt(String::length).max().orElse(17) + 2;
        int bodyWidth = Math.max(15, Math.min(120, terminalWidth() - TerminalWidthHelper.fancyBorderOverhead(2) - sideWidth));
        printer().println("Message body (with the default options; a side that is not listed is not known):");
        printer().println(AsciiTable.getTable(AsciiTable.FANCY_ASCII, lines.entrySet(), Arrays.asList(
                new Column().header("SIDE").dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(sideWidth, OverflowBehaviour.NEWLINE)
                        .with(e -> BODY_SIDES.getOrDefault(e.getKey(), e.getKey())),
                new Column().header("BODY").dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(bodyWidth, OverflowBehaviour.NEWLINE)
                        .with(e -> String.valueOf(e.getValue())))));
        printer().println("");
    }

    /**
     * The fake worlds of camel-test-dst for the consumer of the component (CAMEL-27257): what each covers, the faults
     * it injects, the invariants its tests check, and its tests. Nothing when the component has none.
     */
    private void printDstWorlds(List<DstWorldModel> worlds) {
        if (worlds.isEmpty()) {
            return;
        }
        printer().println("Deterministic simulation tests (fake worlds of camel-test-dst, see: camel doc test-dst):");
        for (DstWorldModel w : worlds) {
            printer().printf("  %s%s%n", w.getName(),
                    w.getTests().isEmpty() ? "" : " (tests: " + String.join(", ", w.getTests()) + ")");
            printer().printf("    fake: %s%n", w.getFake());
            printList("covers", w.getCovers());
            printList("faults", w.getFaults());
            printList("invariants", w.getInvariants());
            printList("issues", w.getIssues());
        }
        printer().println("  Replay a failing seed with -Ddst.seed=<seed>.");
        printer().println("");
    }

    private void printList(String label, List<String> values) {
        if (values.isEmpty()) {
            return;
        }
        printer().printf("    %s:%n", label);
        for (String v : values) {
            printer().printf("      - %s%n", v);
        }
    }

    private String optionTable(List<? extends BaseOptionModel> options) {
        int[] w = docColumnWidths(35, 80, 25, 25);
        return AsciiTable.getTable(AsciiTable.FANCY_ASCII, options, Arrays.asList(
                new Column().header("NAME").dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(w[0], OverflowBehaviour.NEWLINE)
                        .with(this::getName),
                new Column().header("DESCRIPTION").dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(w[1], OverflowBehaviour.NEWLINE)
                        .with(this::getDescription),
                new Column().header("DEFAULT").dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(w[2], OverflowBehaviour.NEWLINE)
                        .with(r -> r.getShortDefaultValue(w[2])),
                new Column().header("TYPE").dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(w[3], OverflowBehaviour.NEWLINE)
                        .with(BaseOptionModel::getShortJavaType)));
    }

    private int[] docColumnWidths5(int nameMax, int descMax, int defaultMax, int typeMax, int exampleMax) {
        int tw = terminalWidth();
        int borders = TerminalWidthHelper.fancyBorderOverhead(5);
        int totalPreferred = nameMax + descMax + defaultMax + typeMax + exampleMax;
        return new int[] {
                TerminalWidthHelper.scaleWidth(tw, borders, nameMax, 12, totalPreferred),
                TerminalWidthHelper.scaleWidth(tw, borders, descMax, 15, totalPreferred),
                TerminalWidthHelper.scaleWidth(tw, borders, defaultMax, 8, totalPreferred),
                TerminalWidthHelper.scaleWidth(tw, borders, typeMax, 8, totalPreferred),
                TerminalWidthHelper.scaleWidth(tw, borders, exampleMax, 8, totalPreferred)
        };
    }

    String getName(BaseOptionModel o) {
        String l = o.getShortGroup();
        if (l != null && !"common".equals(l)) {
            return o.getName() + "\n" + "(" + l + ")";
        }
        return o.getName();
    }

    String getDescription(BaseOptionModel o) {
        String prefix = "";
        String suffix = "";
        if (o.isDeprecated()) {
            prefix = "DEPRECATED: " + prefix;
        }
        if (o.isRequired()) {
            prefix = "REQUIRED: " + prefix;
        }
        if (o.getEnums() != null) {
            suffix = "\n\nEnum values:\n- " + String.join("\n- ", o.getEnums());
        }
        return prefix + o.getDescription() + suffix;
    }

    String getDescription(KameletOptionModel o) {
        String prefix = "";
        String suffix = "";
        if (o.required) {
            prefix = "REQUIRED: " + prefix;
        }
        if (o.enumValues != null) {
            suffix = "\n\nEnum values:\n- " + String.join("\n- ", o.enumValues);
        }
        return prefix + o.description + suffix;
    }

    List<? extends BaseOptionModel> filter(String name, List<? extends BaseOptionModel> options) {
        if (name == null || name.isEmpty()) {
            return options;
        }
        String target = name.toLowerCase(Locale.ROOT);
        return options.stream().filter(
                r -> r.getName().toLowerCase(Locale.ROOT).contains(target) || r.getName().equalsIgnoreCase(target)
                        || r.getDescription().toLowerCase(Locale.ROOT).contains(target)
                        || r.getShortGroup() != null && r.getShortGroup().toLowerCase(Locale.ROOT).contains(target))
                .collect(Collectors.toList());
    }

    Collection<KameletOptionModel> filterKameletOptions(String name, Collection<KameletOptionModel> options) {
        if (name == null || name.isEmpty()) {
            return options;
        }
        String target = name.toLowerCase(Locale.ROOT);
        return options.stream().filter(
                r -> r.name.equalsIgnoreCase(target) || r.description.toLowerCase(Locale.ROOT).contains(target))
                .collect(Collectors.toList());
    }

    String websiteLink(String prefix, String name, String version) {
        String v = "next";
        if (version != null && !version.endsWith("-SNAPSHOT")) {
            // 3.18.2 -> 3.18.x
            int pos = version.lastIndexOf('.');
            v = version.substring(0, pos) + ".x";
        }
        if ("component".equals(prefix)) {
            return String.format("https://camel.apache.org/components/%s/%s-component.html", v, name);
        } else if ("dataformat".equals(prefix)) {
            return String.format("https://camel.apache.org/components/%s/dataformats/%s-dataformat.html", v, name);
        } else if ("language".equals(prefix)) {
            return String.format("https://camel.apache.org/components/%s/languages/%s-language.html", v, name);
        } else if ("other".equals(prefix)) {
            return String.format("https://camel.apache.org/components/%s/others/%s.html", v, name);
        } else if ("kamelet".equals(prefix)) {
            return String.format("https://camel.apache.org/camel-kamelets/%s/%s.html", v, name);
        } else if ("eip".equals(prefix)) {
            return String.format("https://camel.apache.org/components/%s/eips/%s-eip.html", v, name);
        }

        return null;
    }

    List<? extends BaseOptionModel> filterMain(String prefix, String name, List<? extends BaseOptionModel> options) {
        options = options.stream().filter(o -> o.getName().startsWith(prefix)).collect(Collectors.toList());

        if (name == null || name.isEmpty()) {
            return options;
        }
        String target = name.toLowerCase(Locale.ROOT);
        return options.stream().filter(
                r -> r.getName().toLowerCase(Locale.ROOT).contains(target) || r.getName().equalsIgnoreCase(target)
                        || r.getDescription().toLowerCase(Locale.ROOT).contains(target)
                        || r.getShortGroup() != null && r.getShortGroup().toLowerCase(Locale.ROOT).contains(target))
                .collect(Collectors.toList());
    }

    static String fixQuarkusSince(String since) {
        // quarkus-catalog may have 0.1 and 0.0.1 versions that are really 1.0
        if (since != null && since.startsWith("0")) {
            return "1.0";
        }
        return since;
    }

    // the version a kind first came in, when the catalog has one: an EIP of the catalog has none, which printed an empty
    // Since line (CAMEL-26931)
    private void printSince(String since) {
        if (since != null && !since.isBlank()) {
            printer().printf("Since: %s%n", since);
        }
    }
}
