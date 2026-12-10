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
import java.nio.file.Path;

import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.export.ExportRequest;
import org.apache.camel.dsl.jbang.run.export.ProjectExporter;

/**
 * Common project-export behavior shared by export, dependency and SBOM commands.
 */
public abstract class ExportCommandBase extends ExportBaseCommand {

    @Override
    public boolean disarrangeLogging() {
        return false; // export logs specially to a camel-export.log
    }

    @Override
    protected Integer export() throws Exception {
        int answer = doExport();
        if (answer == 0 && !exportOptions.quiet) {
            printer().println("Project export successful!");
        }
        return answer;
    }

    protected Integer doExport() throws Exception {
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
            String pn = getProjectName();
            if (pn == null) {
                printer().printErr("Failed to resolve project name: Please provide --name, --gav or source file");
                return 1;
            }
            exportOptions.gav = "org.example.project:%s:%s".formatted(pn, getVersion());
            request.gav = exportOptions.gav;
        }

        customizeRequest(request);
        return exporter.export(baseDir, request);
    }

    /**
     * To customize the request before it is exported, such as the pom template to use.
     */
    protected void customizeRequest(ExportRequest request) {
    }

    protected String getProjectName() {
        return ProjectExporter.projectName(exportOptions.name, exportOptions.gav, files);
    }

    protected String getVersion() {
        return ProjectExporter.projectVersion(exportOptions.gav);
    }
}
