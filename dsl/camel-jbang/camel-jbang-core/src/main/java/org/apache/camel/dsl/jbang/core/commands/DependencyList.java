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
package org.apache.camel.dsl.jbang.core.commands;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Properties;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CompletionCandidates;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.export.ExportContext;
import org.apache.camel.dsl.jbang.run.export.ExportRequest;
import org.apache.camel.dsl.jbang.run.export.ProjectDependencies;
import org.apache.camel.tooling.maven.MavenGav;

@CommandDefinition(name = "list", description = "Displays all Camel dependencies required to run", generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel dependency list hello.java",
                           "  camel dependency list hello.java --output=gav" })
public class DependencyList extends CamelCommand {

    @Arguments(description = "The Camel file(s) to export. If no files is specified then what was last run will be exported.",
               paramLabel = "files")
    protected List<String> files = new ArrayList<>();

    protected Path exportBaseDir;
    private Printer quietPrinter;

    public static class OutputFormatCompletionCandidates extends CompletionCandidates {

        public OutputFormatCompletionCandidates() {
        }

        @Override
        public Iterator<String> iterator() {
            return List.of("gav", "maven", "jbang").iterator();
        }
    }

    @Option(name = "output", description = "Output format (${COMPLETION-CANDIDATES})", defaultValue = "gav",
            completer = OutputFormatCompletionCandidates.class)
    protected String output;

    // after the options of the command, which the help lists first
    @Mixin
    public ExportOptions exportOptions = new ExportOptions();

    @Override
    public boolean disarrangeLogging() {
        return false; // export logs specially to a camel-export.log
    }

    @Override
    public Integer doCall() throws Exception {
        exportOptions.quiet = true; // be quiet and generate from fresh data to ensure the output is up-to-date
        exportOptions.ignoreLoadingError = true; // also attempt to update for source files that are partly complete so ignore errors
        exportOptions.lazyBean = true;
        exportOptions.configureLogging();
        return export();
    }

    protected Integer export() throws Exception {
        if (!"gav".equals(output) && !"maven".equals(output) && !"jbang".equals(output)) {
            throw CliException.usage("--output must be gav, maven or jbang, was: " + output);
        }

        ExportRequest request = exportOptions.toRequest(files, exportBaseDir);
        request.givenOptions = givenOptions();
        ProjectDependencies dependencies = new ProjectDependencies(exportContext());
        Path baseDir = dependencies.prepare(request);
        // the options that the preparation takes from application.properties, as subclasses read them
        this.exportBaseDir = baseDir;
        this.files = new ArrayList<>(request.files);
        exportOptions.exportDir = request.exportDir;
        exportOptions.runtime = request.runtime;
        exportOptions.gav = request.gav;
        exportOptions.javaVersion = request.javaVersion;
        exportOptions.camelVersion = request.camelVersion;
        exportOptions.kameletsVersion = request.kameletsVersion;
        exportOptions.localKameletDir = request.localKameletDir;
        exportOptions.springBootVersion = request.springBootVersion;
        if (Files.exists(baseDir.resolve("application.properties"))) {
            exportOptions.quarkusPlatform = QuarkusPlatformMixin.of(new Properties(), request.quarkusPlatform);
        }
        ExportOptions.applySystemProperties(request);

        ProjectDependencies.Result result = dependencies.resolve(baseDir, request);
        if (result.getExitCode() == 0) {
            List<MavenGav> gavs = result.getDependencies();
            int total = gavs.size();
            for (int i = 0; i < total; i++) {
                outputGav(gavs.get(i), i, total);
            }
        }
        return result.getExitCode();
    }

    protected void outputGav(MavenGav gav, int index, int total) {
        if ("gav".equals(output)) {
            String val = String.valueOf(gav);
            if (!gav.isCompileScope()) {
                val += " (" + gav.getScope() + ")";
            }
            outPrinter().println(val);
        } else if ("maven".equals(output)) {
            outPrinter().println("<dependency>");
            outPrinter().printf("    <groupId>%s</groupId>%n", gav.getGroupId());
            outPrinter().printf("    <artifactId>%s</artifactId>%n", gav.getArtifactId());
            outPrinter().printf("    <version>%s</version>%n", gav.getVersion());
            if (gav.getScope() != null) {
                outPrinter().printf("    <scope>%s</scope>%n", gav.getScope());
            }
            outPrinter().println("</dependency>");
        } else if ("jbang".equals(output)) {
            if (index == 0) {
                outPrinter().println("//DEPS org.apache.camel:camel-bom:" + gav.getVersion() + "@pom");
            }
            if (gav.getGroupId().equals("org.apache.camel")) {
                // jbang has version in @pom so we should remove this
                gav.setVersion(null);
            }
            outPrinter().println("//DEPS " + gav);
        }
    }

    /**
     * The context of the export: the dependencies are resolved by a silent camel run, the exporters are those of the
     * active plugins.
     */
    protected ExportContext exportContext() {
        return CliExportContext.create(getMain(), outPrinter(), exportOptions.yes);
    }

    protected Printer outPrinter() {
        return super.printer();
    }

    @Override
    protected Printer printer() {
        if (exportOptions.quiet) {
            if (quietPrinter == null) {
                quietPrinter = new Printer.QuietPrinter(super.printer());
            }
            CommandHelper.setPrinter(quietPrinter);
            return quietPrinter;
        }
        return super.printer();
    }

    protected boolean skipArtifact(String groupId, String artifactId, String version) {
        return ProjectDependencies.isSkipped(groupId, artifactId);
    }

}
