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

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.export.ExportContext;
import org.apache.camel.dsl.jbang.run.export.ExportRequest;
import org.apache.camel.dsl.jbang.run.export.ProjectExporter;

@CommandDefinition(name = "export", description = "Export to other runtimes (Camel Main, Spring Boot, or Quarkus)",
                   generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel export hello.java",
                           "  camel export --runtime=spring-boot hello.java",
                           "  camel export --runtime=quarkus *",
                           "  camel export --gav=com.example:myapp:1.0 hello.java",
                           "  camel export --dry-run hello.java" })
public class Export extends CamelCommand {

    @Option(name = "packaging",
            description = "Project packaging (jar or war; WAR requires --runtime=spring-boot)",
            defaultValue = "jar")
    protected String packaging = "jar";

    protected Path exportBaseDir;
    private Printer quietPrinter;

    @Arguments(description = "The Camel file(s) to export. If no files is specified then what was last run will be exported.",
               paramLabel = "files")
    protected List<String> files = new ArrayList<>();

    @Mixin
    public ExportOptions exportOptions = new ExportOptions();

    @Override
    public boolean disarrangeLogging() {
        return false; // export logs specially to a camel-export.log
    }

    /**
     * Exports the project, as {@code camel export} does: the request is prepared with the options of
     * application.properties and the profile, then the system properties of the CLI are set on it, and it is exported.
     * {@code camel kubernetes export} exports its own way.
     */
    protected Integer export() throws Exception {
        ExportRequest request = toRequest();
        ProjectExporter exporter = new ProjectExporter(exportContext());
        Path baseDir;
        try {
            baseDir = exporter.prepare(request);
        } catch (FileNotFoundException ex) {
            // as ProjectExporter.export: the plain message on stderr, and exit 66
            printer().printErr(ex.getMessage());
            return CliExitCode.FILE_NOT_FOUND;
        }
        ExportOptions.applySystemProperties(request);
        // the options from application.properties, the profile and the system properties
        fromRequest(request);

        if (exportOptions.runtime == null) {
            printer().printErr("The runtime option must be specified");
            return 1;
        }

        if (exportOptions.gav == null) {
            String pn = ProjectExporter.projectName(exportOptions.name, exportOptions.gav, files);
            if (pn == null) {
                printer().printErr("Failed to resolve project name: Please provide --name, --gav or source file");
                return 1;
            }
            exportOptions.gav = "org.example.project:%s:%s".formatted(pn, ProjectExporter.projectVersion(exportOptions.gav));
            request.gav = exportOptions.gav;
        }

        int answer = exporter.export(baseDir, request);
        if (answer == 0 && request.profileDefaulted && !exportOptions.quiet) {
            printer().println("The exported project uses the prod profile. To develop with it, set "
                              + "CAMEL_MAIN_PROFILE=dev or -Dcamel.main.profile=dev.");
        }
        if (answer == 0 && !exportOptions.quiet) {
            printer().println("Project export successful!");
        }
        return answer;
    }

    @Override
    public Integer doCall() throws Exception {
        // configure logging first
        exportOptions.configureLogging();

        if (!exportOptions.quiet) {
            printConfigurationValues("Exporting integration with the following configuration:");
        }

        if (exportOptions.dryRun) {
            return doDryRunExport();
        }

        // export
        return export();
    }

    /**
     * Performs a dry-run export: runs the export to a temporary directory, lists the files that would be generated, and
     * cleans up.
     */
    private Integer doDryRunExport() throws Exception {
        // Save original state
        String originalExportDir = exportOptions.exportDir;
        boolean originalCleanExportDir = exportOptions.cleanExportDir;
        boolean originalQuiet = exportOptions.quiet;
        Path tempDir = Files.createTempDirectory("camel-export-dry-run-");
        try {
            // Redirect export to temp directory
            exportOptions.exportDir = tempDir.toString();
            exportOptions.cleanExportDir = false;
            exportOptions.dryRun = false; // avoid recursion in subclasses
            exportOptions.quiet = true; // suppress normal output

            Integer result = export();

            // Restore quiet so output works correctly
            exportOptions.quiet = originalQuiet;

            printer().println("Dry-run export preview:");
            printer().println();
            printer().println("Target directory: " + (originalExportDir != null ? originalExportDir : "."));
            printer().println();
            printer().println("Files that would be created:");
            try (Stream<Path> walk = Files.walk(tempDir)) {
                walk.filter(Files::isRegularFile)
                        .sorted()
                        .forEach(p -> {
                            Path rel = tempDir.relativize(p);
                            try {
                                long size = Files.size(p);
                                printer().printf("  %s (%s)%n", rel, humanReadableSize(size));
                            } catch (IOException e) {
                                printer().printf("  %s%n", rel);
                            }
                        });
            }

            return result;
        } finally {
            // Restore original state
            exportOptions.exportDir = originalExportDir;
            exportOptions.cleanExportDir = originalCleanExportDir;
            exportOptions.quiet = originalQuiet;
            exportOptions.dryRun = true;
            // Clean up temp directory
            try (Stream<Path> walk = Files.walk(tempDir)) {
                walk.sorted(Comparator.reverseOrder())
                        .forEach(p -> {
                            try {
                                Files.deleteIfExists(p);
                            } catch (IOException e) {
                                // ignore
                            }
                        });
            }
        }
    }

    private static String humanReadableSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " bytes";
        } else if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        } else {
            return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
        }
    }

    /**
     * Whether the directory is the current directory, or one that contains it, such as <tt>./</tt>, <tt>$PWD</tt> or
     * <tt>..</tt>: cleaning it before the export deletes the files of the project, so it is only cleaned with
     * --clean-dir.
     */
    static boolean isCurrentDirOrParent(String dir) {
        return ExportHelper.isCurrentDirOrParent(dir);
    }

    /**
     * The request of the export with the options of this command.
     */
    protected ExportRequest toRequest() {
        ExportRequest request = exportOptions.toRequest(files, exportBaseDir);
        request.packaging = this.packaging;
        // the options given on the command line win over application.properties (CAMEL-28004)
        request.givenOptions = givenOptions();
        // The CLI export targets production by default. The exporter resolves this after it knows the source directory,
        // so an explicit camel.main.profile in application.properties can take precedence.
        request.defaultProfile = "prod";
        return request;
    }

    /**
     * Takes the options that preparing the request has set from application.properties, the profile and the system
     * properties, as subclasses read them after the export.
     */
    protected void fromRequest(ExportRequest request) {
        this.files = request.files;
        exportOptions.fromRequest(request);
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
}
