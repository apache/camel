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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.AssistProject;
import org.apache.camel.dsl.jbang.assist.CatalogCache;
import org.apache.camel.dsl.jbang.assist.CompletionItem;
import org.apache.camel.dsl.jbang.assist.Diagnostic;
import org.apache.camel.dsl.jbang.assist.SourceAssist;
import org.apache.camel.dsl.jbang.assist.SpringBootMetadata;
import org.apache.camel.dsl.jbang.core.commands.ai.KameletChecks;
import org.apache.camel.dsl.jbang.core.commands.ai.RouteAssist;
import org.apache.camel.dsl.jbang.core.commands.ai.SourceValidator;
import org.apache.camel.util.json.JsonObject;

/**
 * The code assist of the Source tab: the completions and quick docs of {@link SourceAssist} for the integration
 * selected in the TUI, with the checks of camel-jbang core (the source validator, the Kamelet and route checks) and the
 * completions that ask a running integration ({@link SemanticCompletions}). {@link SourceTab} wires the provider
 * methods into {@link SourceViewer}.
 */
final class SourceEditAssist extends SourceAssist {

    private final SemanticCompletions semanticCompletions;

    SourceEditAssist(MonitorContext ctx) {
        super(new SelectedIntegration(ctx));
        this.semanticCompletions = new SemanticCompletions(ctx);
    }

    /**
     * Drops the per-integration completion tree so it is reloaded for the next selected integration.
     */
    @Override
    public void reset() {
        semanticCompletions.reset();
        super.reset();
    }

    String validatePropertyLine(String line) {
        return SourceValidator.validatePropertyLine(line, validationCatalog(), this::validateSpringBootPropertyLine);
    }

    /**
     * Validates Camel YAML DSL source the way the editor does on save: the YAML DSL schema (unknown or misspelled
     * options, wrong structure), then endpoint URIs and simple expressions against the catalog. Returns the messages,
     * empty when the source is valid.
     */
    List<String> validateCamelYaml(String content) {
        return SourceValidator.validateCamelYaml(content, validationCatalog());
    }

    /** Validates a properties file (application.properties) line by line against the catalog, as the editor does. */
    List<String> validateProperties(String content) {
        return SourceValidator.validateProperties(content, validationCatalog(), this::validateSpringBootPropertyLine);
    }

    /**
     * Validates source by file type with the same checks the editor runs on save: Camel YAML DSL for .yaml/.yml files,
     * Camel and Spring Boot options for .properties files. Other file types have no validation and yield no messages.
     */
    List<String> validateSource(String fileName, String content) {
        return SourceValidator.validate(fileName, content, validationCatalog(), this::validateSpringBootPropertyLine);
    }

    static boolean isValidatableFile(String fileName) {
        return SourceValidator.isValidatableFile(fileName);
    }

    List<String> validateYamlEndpoints(String content) {
        return SourceValidator.validateYamlEndpoints(content, validationCatalog());
    }

    /**
     * The Kamelet checks of a YAML file, as camel_validate_source runs them (CAMEL-25411): the shape of a Kamelet file,
     * then the kamelet: endpoints against the catalog and the Kamelets of the file's directory. A Kamelet no catalog or
     * project has yet is not reported, as on a write: it may be the project's own one, not written yet.
     */
    static List<String> validateKamelets(Path file, String content) {
        List<String> msgs = new ArrayList<>();
        if (isKameletFile(file)) {
            msgs.addAll(KameletChecks.validateKameletFile(content));
        }
        if (msgs.isEmpty()) {
            msgs.addAll(KameletChecks.validateYaml(content, file.toAbsolutePath().getParent(), false));
        }
        return msgs;
    }

    /** The notes of a Kamelet file (CAMEL-25403): a camel: dependency its template does not use, and camel:core. */
    static List<String> kameletNotes(Path file, String content) {
        return isKameletFile(file) ? KameletChecks.unusedDependencies(content) : List.of();
    }

    static boolean isKameletFile(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".kamelet.yaml") || name.endsWith(".kamelet.yml");
    }

    /**
     * The Camel checks of a Java or XML DSL route file (CAMEL-25208): the endpoint uris and simple expressions the
     * compiler cannot see, as "Line N: message". The endpoints no route consumes are notes of their own, as finding
     * them reads the whole project: ConsumedEndpoints reads it in the background.
     */
    List<String> validateRoutes(Path file, String content) {
        List<String> answer = new ArrayList<>();
        for (Diagnostic d : RouteAssist.diagnostics(file.getFileName().toString(), content,
                validationCatalog(), null, javaSources(), false)) {
            if (d.severity() == Diagnostic.Severity.ERROR) {
                answer.add(d.format());
            }
        }
        return answer;
    }

    List<String> validateYamlSimple(String content) {
        return SourceValidator.validateYamlSimple(content, validationCatalog());
    }

    CompletableFuture<List<CompletionItem>> provideSemanticCompletions(SemanticCompletionContext context) {
        List<CompletionItem> placeholders = loadPropertyPlaceholders();
        return semanticCompletions.provide(context).thenApply(operations -> {
            List<CompletionItem> items = new ArrayList<>(operations);
            items.addAll(placeholders);
            return items;
        });
    }

    /**
     * The integration selected in the TUI as the project of the assist: its Camel version and catalog, the Spring Boot
     * metadata it answers with when it runs (else read from the JARs of its pom.xml), and its Java sources.
     */
    private static final class SelectedIntegration implements AssistProject {

        private final MonitorContext ctx;
        private final CatalogCache catalogCache = new CatalogCache();

        SelectedIntegration(MonitorContext ctx) {
            this.ctx = ctx;
        }

        @Override
        public String camelVersion() {
            IntegrationInfo info = ctx.findSelectedIntegration();
            return info != null ? info.camelVersion : null;
        }

        @Override
        public CamelCatalog catalog() {
            return catalogCache.get(camelVersion());
        }

        @Override
        public CompletableFuture<SpringBootMetadata> springBootMetadata() {
            IntegrationInfo info = ctx.findSelectedIntegration();
            if (info == null || !"Spring Boot".equals(info.platform)) {
                return null;
            }
            if (!info.phantom && info.pid != null && !info.pid.isEmpty()) {
                Map<String, JsonObject> properties = SpringBootMetadataHelper.fetchMetadata(ctx, info.pid);
                if (properties != null && !properties.isEmpty()) {
                    return CompletableFuture.completedFuture(new SpringBootMetadata(properties, Map.of()));
                }
            }
            if (info.directory != null) {
                Path pomFile = Path.of(info.directory, "pom.xml");
                if (Files.isRegularFile(pomFile)) {
                    String camelVersion = info.camelVersion;
                    return CompletableFuture.supplyAsync(
                            () -> SpringBootMetadataResolver.loadFromPom(pomFile, camelVersion), ctx.backgroundExecutor);
                }
            }
            return null;
        }

        @Override
        public Map<String, Supplier<String>> javaSources(Path directory) {
            return RouteAssist.javaSources(directory);
        }
    }
}
