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
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.ai.DeprecationChecks;
import org.apache.camel.dsl.jbang.core.commands.ai.RouteAssist;
import org.apache.camel.dsl.jbang.core.commands.ai.SourceValidator;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.yaml.validator.YamlValidator;

/**
 * Validates any source file camel run would load: YAML routes (schema, endpoints, simple, bean references), properties
 * (camel.* keys), Java (compiles it), XSLT (compiles the stylesheet) and XML (well formed), with the same checks the
 * MCP tools and the TUI apply before writing a file (CAMEL-24698).
 */
@CommandDefinition(name = "source", description = "Validate any Camel source file: YAML, properties, Java, XSLT, XML",
                   generateHelp = true, sortOptions = true)
public class SourceValidateCommand extends CamelCommand {

    @Arguments(required = true, description = "The source files to validate.", paramLabel = "files")
    List<String> files = new ArrayList<>();

    @Mixin
    CatalogVersionMixin catalogVersion;

    @Option(name = "json", hasValue = false,
            description = "Output in JSON Format: valid, file, errors and notes of each file, as the MCP tool"
                          + " camel_validate_source answers")
    boolean jsonOutput;

    @Override
    public Integer doCall() throws Exception {
        // the catalog and schema of the Camel version and runtime asked for; the CLI's own without options
        CatalogVersionMixin.Loaded loaded = catalogVersion.load();
        CamelCatalog catalog = loaded.catalog();
        YamlValidator schemaValidator = loaded.camelVersion() != null ? catalogVersion.yamlValidator(loaded, false) : null;
        Map<String, List<String>> reports = new LinkedHashMap<>();
        Map<String, List<String>> notes = new LinkedHashMap<>();
        for (String n : files) {
            File f = new File(n);
            if (!SourceValidator.isValidatableFile(n)) {
                printer().printWarn("Skipping file: " + n);
                continue;
            }
            String content = Files.readString(f.toPath());
            File parent = f.getAbsoluteFile().getParentFile();
            reports.put(n, SourceValidator.validate(f.getName(), content, catalog, null,
                    parent != null ? parent.toPath() : null, schemaValidator));
            // what is deprecated is a note: the route works, so the file stays valid (CAMEL-28275)
            List<String> deprecated = SourceValidator.isCitrusTest(n)
                    ? List.of()
                    : DeprecationChecks.notes(f.getName(), content, catalog,
                            RouteAssist.javaSources(parent != null ? parent.toPath() : null));
            if (!deprecated.isEmpty()) {
                notes.put(n, deprecated);
            }
        }
        if (reports.isEmpty()) {
            // before, "Validation success (files:0)" with exit code 0
            throw CliException.fileNotFound("No files to validate (YAML, XML, Java and properties files)");
        }
        int count = reports.values().stream().mapToInt(List::size).sum();
        if (jsonOutput) {
            JsonOutput.printList(printer(),
                    reports.entrySet().stream()
                            .map(e -> ValidateJson.file(e.getKey(), e.getValue(), notes.get(e.getKey())))
                            .toList());
            return count > 0 ? 1 : 0;
        }
        if (count > 0) {
            StringBuilder sb = new StringBuilder();
            sb.append("Validation error detected (errors:").append(count).append(")\n\n");
            for (var e : reports.entrySet()) {
                if (!e.getValue().isEmpty()) {
                    sb.append("\tFile: ").append(e.getKey()).append("\n");
                    for (String msg : e.getValue()) {
                        sb.append("\t\t").append(msg).append("\n");
                    }
                    sb.append("\n");
                }
            }
            printer().println(sb.toString());
            printNotes(notes);
            return 1;
        }
        printer().println("Validation success (files:" + reports.size() + ")");
        printNotes(notes);
        return 0;
    }

    /** The notes of the files: what works but is deprecated. They do not change the exit code. */
    private void printNotes(Map<String, List<String>> notes) {
        if (notes.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("\nNotes (notes:").append(notes.values().stream().mapToInt(List::size).sum()).append(")\n\n");
        for (var e : notes.entrySet()) {
            sb.append("\tFile: ").append(e.getKey()).append("\n");
            for (String msg : e.getValue()) {
                sb.append("\t\t").append(msg).append("\n");
            }
            sb.append("\n");
        }
        printer().println(sb.toString());
    }
}
