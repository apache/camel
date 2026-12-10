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
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CompletionCandidates;
import org.apache.camel.dsl.jbang.run.export.ExportRequest;
import org.apache.camel.dsl.jbang.run.export.ProjectDependencies;
import org.apache.camel.tooling.maven.MavenGav;

@CommandDefinition(name = "list", description = "Displays all Camel dependencies required to run", generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel dependency list hello.java",
                           "  camel dependency list hello.java --output=gav" })
public class DependencyList extends ExportCommandBase {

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

    @Override
    public Integer doCall() throws Exception {
        this.quiet = true; // be quiet and generate from fresh data to ensure the output is up-to-date
        this.ignoreLoadingError = true; // also attempt to update for source files that are partly complete so ignore errors
        this.lazyBean = true;
        return super.doCall();
    }

    @Override
    protected Integer export() throws Exception {
        if (!"gav".equals(output) && !"maven".equals(output) && !"jbang".equals(output)) {
            throw CliException.usage("--output must be gav, maven or jbang, was: " + output);
        }

        ExportRequest request = toRequest();
        ProjectDependencies dependencies = new ProjectDependencies(exportContext());
        Path baseDir = dependencies.prepare(request);
        // the options that the preparation takes from application.properties, as subclasses read them
        this.exportBaseDir = baseDir;
        this.files = new ArrayList<>(request.files);
        this.exportDir = request.exportDir;
        this.runtime = request.runtime;
        this.gav = request.gav;
        this.javaVersion = request.javaVersion;
        this.camelVersion = request.camelVersion;
        this.kameletsVersion = request.kameletsVersion;
        this.localKameletDir = request.localKameletDir;
        this.springBootVersion = request.springBootVersion;
        if (Files.exists(baseDir.resolve("application.properties"))) {
            this.quarkusPlatform = QuarkusPlatformMixin.of(new Properties(), request.quarkusPlatform);
        }
        applySystemProperties(request);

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
            outPrinter().println(String.valueOf(gav));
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

    protected boolean skipArtifact(String groupId, String artifactId, String version) {
        return ProjectDependencies.isSkipped(groupId, artifactId);
    }

}
