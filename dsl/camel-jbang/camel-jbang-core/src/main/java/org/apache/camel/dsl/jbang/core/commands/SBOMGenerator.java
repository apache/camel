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

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.common.PathUtils;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.export.ExportContext;
import org.apache.camel.dsl.jbang.run.export.ExportRequest;
import org.apache.camel.dsl.jbang.run.export.ProjectDependencies;
import org.apache.camel.dsl.jbang.run.export.ProjectExporter;
import org.apache.camel.util.FileUtil;

@CommandDefinition(name = "sbom", description = "Generate a CycloneDX or SPDX SBOM for a specific project", generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel sbom hello.java",
                           "  camel sbom hello.java --sbom-format=spdx",
                           "  camel sbom hello.java --sbom-output-format=xml" })
public class SBOMGenerator extends CamelCommand {

    @Arguments(description = "The Camel file(s) to export. If no files is specified then what was last run will be exported.",
               paramLabel = "files")
    protected List<String> files = new ArrayList<>();

    private Printer quietPrinter;

    protected static final String CYCLONEDX_FORMAT = "cyclonedx";
    protected static final String SPDX_FORMAT = "spdx";
    protected static final String SBOM_JSON_FORMAT = "json";
    protected static final String SBOM_XML_FORMAT = "xml";

    @Option(name = "output-directory", description = "Directory where the SBOM will be saved", defaultValue = ".")
    protected String outputDirectory = ".";

    @Option(name = "output-name", description = "Output name of the SBOM file", defaultValue = "sbom")
    protected String outputName = "sbom";

    @Option(name = "cyclonedx-plugin-version", description = "The CycloneDX Maven Plugin version", defaultValue = "2.9.1")
    protected String cyclonedxPluginVersion = "2.9.1";

    @Option(name = "spdx-plugin-version", description = "The SPDX Maven Plugin version", defaultValue = "0.7.4")
    protected String spdxPluginVersion = "0.7.4";

    @Option(name = "sbom-format", description = "The SBOM format, possible values are cyclonedx or spdx",
            defaultValue = CYCLONEDX_FORMAT)
    protected String sbomFormat = CYCLONEDX_FORMAT;

    @Option(name = "sbom-output-format", description = "The SBOM output format, possible values are json or xml",
            defaultValue = SBOM_JSON_FORMAT)
    protected String sbomOutputFormat = SBOM_JSON_FORMAT;

    // after the options of the command, which the help lists first
    @Mixin
    public ExportOptions exportOptions = new ExportOptions();

    @Override
    public Integer doCall() throws Exception {
        if (!CYCLONEDX_FORMAT.equalsIgnoreCase(sbomFormat) && !SPDX_FORMAT.equalsIgnoreCase(sbomFormat)) {
            throw CliException.usage("Unknown SBOM format: " + sbomFormat + " (use cyclonedx or spdx)");
        }
        if (!SBOM_JSON_FORMAT.equalsIgnoreCase(sbomOutputFormat) && !SBOM_XML_FORMAT.equalsIgnoreCase(sbomOutputFormat)) {
            throw CliException.usage("Unknown SBOM output format: " + sbomOutputFormat + " (use json or xml)");
        }
        exportOptions.quiet = true; // be quiet and generate from fresh data to ensure the output is up-to-date
        exportOptions.configureLogging();
        return export();
    }

    @Override
    public boolean disarrangeLogging() {
        return false; // export logs specially to a camel-export.log
    }

    protected Integer export() throws Exception {
        // the same temporary project as camel dependency list, with a GAV of its own
        ExportRequest request = exportOptions.toRequest(files, null);
        request.givenOptions = givenOptions();
        Path baseDir = new ProjectDependencies(exportContext()).prepare(request);
        ExportOptions.applySystemProperties(request);
        if (request.gav == null) {
            request.gav = "org.example.project:camel-jbang-run:1.0";
        }
        Path buildDir = Path.of(request.exportDir);

        int answer = new ProjectExporter(exportContext()).export(baseDir, request);
        if (answer == 0) {
            List<String> mvnProgramCall;
            if (FileUtil.isWindows()) {
                mvnProgramCall = List.of("cmd", "/c", "mvn");
            } else {
                mvnProgramCall = List.of("mvn");
            }
            boolean done;
            if (sbomFormat.equalsIgnoreCase(CYCLONEDX_FORMAT)) {
                String outputDirectoryParameter = "-DoutputDirectory=";
                if (Paths.get(outputDirectory).isAbsolute()) {
                    outputDirectoryParameter += outputDirectory;
                } else {
                    outputDirectoryParameter += "../../" + outputDirectory;
                }
                List<String> cmd = new ArrayList<>(mvnProgramCall);
                cmd.add("org.cyclonedx:cyclonedx-maven-plugin:" + cyclonedxPluginVersion + ":makeAggregateBom");
                cmd.add(outputDirectoryParameter);
                cmd.add("-DoutputName=" + outputName);
                cmd.add("-DoutputFormat=" + sbomOutputFormat);
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(buildDir.toFile());
                pb.inheritIO();

                Process p = pb.start();
                done = p.waitFor(60, TimeUnit.SECONDS);
                if (!done) {
                    p.destroyForcibly();
                    printer().printErr("Maven did not generate the SBOM within 60 seconds");
                    answer = CliExitCode.TIMEOUT;
                } else if (p.exitValue() != 0) {
                    answer = p.exitValue();
                }
            } else if (sbomFormat.equalsIgnoreCase(SPDX_FORMAT)) {
                String outputDirectoryParameter;
                String outputFormat = null;
                if (Paths.get(outputDirectory).isAbsolute()) {
                    outputDirectoryParameter = outputDirectory;
                } else {
                    outputDirectoryParameter = "../../" + outputDirectory;
                }
                if (sbomOutputFormat.equalsIgnoreCase(SBOM_JSON_FORMAT)) {
                    outputFormat = "JSON";
                } else if (sbomOutputFormat.equalsIgnoreCase(SBOM_XML_FORMAT)) {
                    outputFormat = "RDF/XML";
                }
                List<String> cmd = new ArrayList<>(mvnProgramCall);
                cmd.add("org.spdx:spdx-maven-plugin:" + spdxPluginVersion + ":createSPDX");
                cmd.add("-DspdxFileName=" + Paths.get(outputDirectoryParameter, outputName + "." + sbomOutputFormat));
                cmd.add("-DoutputFormat=" + outputFormat);
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(buildDir.toFile());
                pb.inheritIO();

                Process p = pb.start();
                done = p.waitFor(60, TimeUnit.SECONDS);
                if (!done) {
                    p.destroyForcibly();
                    printer().printErr("Maven did not generate the SBOM within 60 seconds");
                    answer = CliExitCode.TIMEOUT;
                } else if (p.exitValue() != 0) {
                    answer = p.exitValue();
                }
            }
            // cleanup dir after complete
            PathUtils.deleteDirectory(buildDir);
        }
        return answer;
    }

    /**
     * The context of the export: the dependencies are resolved by a silent camel run, the exporters are those of the
     * active plugins.
     */
    private ExportContext exportContext() {
        return CliExportContext.create(getMain(), super.printer(), exportOptions.yes);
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
}
