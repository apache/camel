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

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;
import org.apache.camel.component.dataweave.DataWeaveConversionException;
import org.apache.camel.component.dataweave.DataWeaveConverter;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;

@CommandDefinition(name = "dataweave", description = "Convert DataWeave scripts to DataSonnet format", generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel transform dataweave --input=script.dwl --output=script.ds" })
public class TransformDataWeave extends CamelCommand {

    @Option(name = "input", shortName = 'i', description = "Input .dwl file or directory containing .dwl files")
    String input;

    @Option(name = "output", shortName = 'o', description = "Output .ds file or directory (defaults to stdout)")
    String output;

    @Option(name = "expression", shortName = 'e', description = "Inline DataWeave expression to convert")
    String expression;

    @Option(name = "include-comments", hasValue = false, description = "Include conversion notes as comments in output",
            defaultValue = "true")
    boolean includeComments = true;

    @Override
    public Integer doCall() throws Exception {
        if (expression != null) {
            return convertExpression();
        }
        if (input != null) {
            return convertFiles();
        }

        printer().printErr("Either --input or --expression must be specified");
        return CliExitCode.USAGE;
    }

    private int convertExpression() {
        DataWeaveConverter converter = new DataWeaveConverter();
        converter.setIncludeComments(includeComments);

        String result;
        try {
            if (expression.contains("%dw") || expression.contains("---")) {
                result = converter.convert(expression);
            } else {
                result = converter.convertExpression(expression);
            }
        } catch (DataWeaveConversionException e) {
            printer().printErr(e.getMessage());
            return CliExitCode.FAILURE;
        }

        printer().println(result);
        printSummary(converter, 1);
        return 0;
    }

    private int convertFiles() throws IOException {
        Path inputPath = Path.of(input);
        if (!Files.exists(inputPath)) {
            printer().printErr("Input path does not exist: " + input);
            return CliExitCode.FILE_NOT_FOUND;
        }

        List<Path> dwlFiles = new ArrayList<>();
        boolean directory = Files.isDirectory(inputPath);
        if (directory && output != null && Files.isRegularFile(Path.of(output))) {
            printer().printErr("The input is a directory, but the output is a file: " + output);
            return CliExitCode.USAGE;
        }
        if (directory) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(inputPath, "*.dwl")) {
                for (Path entry : stream) {
                    dwlFiles.add(entry);
                }
            }
            if (dwlFiles.isEmpty()) {
                printer().printErr("No .dwl files found in: " + input);
                return CliExitCode.FILE_NOT_FOUND;
            }
        } else {
            dwlFiles.add(inputPath);
        }

        int totalTodos = 0;
        int totalConverted = 0;
        int failedFiles = 0;

        for (Path dwlFile : dwlFiles) {
            DataWeaveConverter converter = new DataWeaveConverter();
            converter.setIncludeComments(includeComments);

            String dwContent = Files.readString(dwlFile);
            String dsContent;
            try {
                dsContent = converter.convert(dwContent);
            } catch (DataWeaveConversionException e) {
                printer().printErr(dwlFile.getFileName() + ": " + e.getMessage());
                failedFiles++;
                continue;
            }

            totalTodos += converter.getTodoCount();
            totalConverted += converter.getConvertedCount();

            if (output != null) {
                Path outputPath = resolveOutputPath(dwlFile, Path.of(output), directory);
                Path parentDir = outputPath.getParent();
                if (parentDir != null) {
                    Files.createDirectories(parentDir);
                }
                Files.writeString(outputPath, dsContent);
                printer().println("Converted: " + dwlFile + " -> " + outputPath);
            } else {
                if (dwlFiles.size() > 1) {
                    printer().println("// === " + dwlFile.getFileName() + " ===");
                }
                printer().println(dsContent);
            }
        }

        printSummary(totalConverted, totalTodos, dwlFiles.size());
        return failedFiles > 0 ? CliExitCode.FAILURE : CliExitCode.OK;
    }

    // The output of an input directory is a directory too, which may not exist yet
    private Path resolveOutputPath(Path dwlFile, Path outputPath, boolean directory) {
        String dsFileName = dwlFile.getFileName().toString().replaceFirst("\\.dwl$", ".ds");
        if (directory || Files.isDirectory(outputPath) || output.endsWith("/")) {
            return outputPath.resolve(dsFileName);
        }
        // Single file output
        return outputPath;
    }

    private void printSummary(DataWeaveConverter converter, int fileCount) {
        printSummary(converter.getConvertedCount(), converter.getTodoCount(), fileCount);
    }

    private void printSummary(int converted, int todos, int fileCount) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n");
        if (fileCount > 1) {
            sb.append("Files: ").append(fileCount).append(", ");
        }
        sb.append("Converted: ").append(converted).append(" expressions");
        if (todos > 0) {
            sb.append(", ").append(todos).append(" require manual review");
        }
        // a report, not part of the converted output
        printer().printDiagnostic(sb.toString());
    }
}
