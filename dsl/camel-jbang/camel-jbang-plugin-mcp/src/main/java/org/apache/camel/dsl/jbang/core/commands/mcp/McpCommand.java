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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.LauncherHelper;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.apache.camel.tooling.maven.MavenResolutionException;

/**
 * Runs the Camel MCP server: the runner JAR of camel-jbang-mcp, which is downloaded from Maven the first time, with the
 * Java of the CLI. Only the CLI and Java are needed, not JBang (CAMEL-28272).
 */
@CommandDefinition(name = "mcp", description = "MCP server for AI coding assistants", generateHelp = true)
public class McpCommand extends CamelCommand {

    static final String GROUP_ID = "org.apache.camel";
    static final String ARTIFACT_ID = "camel-jbang-mcp";
    static final String CLASSIFIER = "runner";

    @Option(name = "http", hasValue = false,
            description = "Enable HTTP transport (Streamable HTTP and SSE). Default uses STDIO transport.",
            defaultValue = "false")
    boolean http;

    @Option(name = "port", description = "HTTP server port (only used with --http)", defaultValue = "8080")
    int port = 8080;

    @Option(name = "log-level", description = "Log level (ERROR, WARN, INFO, DEBUG, TRACE)", defaultValue = "WARN")
    String logLevel = "WARN";

    @Option(name = "version",
            description = "Camel MCP server version to use (default: current Camel version). It is downloaded from Maven the first time.")
    String version;

    @Override
    public Integer doCall() throws Exception {
        String mcpVersion = version;
        if (mcpVersion == null || mcpVersion.isBlank()) {
            mcpVersion = VersionHelper.extractCamelVersion();
        }

        Path jar = resolveServer(mcpVersion);

        // the MCP client talks to the server over stdin and stdout (STDIO transport): the server gets them as they are.
        // The CLI writes nothing to stdout, as its logging is off
        ProcessBuilder pb = new ProcessBuilder(serverCommand(jar));
        pb.inheritIO();
        Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            throw CliException.failure("Cannot start the Camel MCP server with " + pb.command().get(0) + ": "
                                       + e.getMessage());
        }
        // the MCP client stops camel mcp: stop the server too, so it does not outlive the CLI
        Thread stopServer = new Thread(process::destroy, "CamelMcpServerStop");
        Runtime.getRuntime().addShutdownHook(stopServer);
        try {
            return process.waitFor();
        } catch (InterruptedException e) {
            // the hook is removed below, so stop the server here, or it outlives the CLI
            process.destroy();
            throw e;
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(stopServer);
            } catch (IllegalStateException e) {
                // the JVM is shutting down, and the hook stops the server
            }
        }
    }

    /**
     * The command that runs the MCP server JAR, with the Java of the CLI.
     */
    List<String> serverCommand(Path jar) {
        List<String> cmd = new ArrayList<>();
        cmd.add(LauncherHelper.getJavaCommand());
        cmd.add("-Dquarkus.log.level=" + logLevel);
        if (http) {
            cmd.add("-Dquarkus.http.host-enabled=true");
            cmd.add("-Dquarkus.http.port=" + port);
        }
        cmd.add("-jar");
        cmd.add(jar.toString());
        return cmd;
    }

    /**
     * The runner JAR of the MCP server of the version, from the local Maven repository, where it is downloaded the
     * first time.
     */
    Path resolveServer(String mcpVersion) throws Exception {
        String gav = GROUP_ID + ":" + ARTIFACT_ID + ":jar:" + CLASSIFIER + ":" + mcpVersion;
        try (MavenDownloader downloader = createDownloader()) {
            // the MCP server of a SNAPSHOT CLI is in the Apache snapshots repository
            List<MavenArtifact> artifacts
                    = downloader.resolveArtifacts(List.of(gav), Set.of(), false, mcpVersion.endsWith("-SNAPSHOT"));
            if (artifacts.isEmpty() || artifacts.get(0).getFile() == null) {
                throw CliException.failure("Cannot download the Camel MCP server " + gav);
            }
            return artifacts.get(0).getFile().toPath();
        } catch (MavenResolutionException e) {
            throw CliException.failure("Cannot download the Camel MCP server " + gav + " (" + e.getMessage()
                                       + "). Check the version, the network connection, and the Maven repositories"
                                       + " of the Camel CLI (camel config, ~/.m2/settings.xml).");
        }
    }

    /**
     * A downloader with the Maven settings of the CLI.
     */
    MavenDownloader createDownloader() {
        MavenDownloaderImpl downloader = new MavenDownloaderImpl();
        downloader.setRepos(System.getProperty(CamelJBangConstants.REPOS));
        downloader.setMavenSettingsLocation(System.getProperty(CamelJBangConstants.MAVEN_SETTINGS));
        downloader.setMavenSettingsSecurityLocation(System.getProperty(CamelJBangConstants.MAVEN_SETTINGS_SECURITY));
        downloader.setMavenCentralEnabled(Boolean.parseBoolean(
                System.getProperty(CamelJBangConstants.MAVEN_CENTRAL_ENABLED, "true")));
        downloader.setMavenApacheSnapshotEnabled(Boolean.parseBoolean(
                System.getProperty(CamelJBangConstants.MAVEN_APACHE_SNAPSHOTS, "true")));
        downloader.setOffline(!Boolean.parseBoolean(System.getProperty(CamelJBangConstants.DOWNLOAD, "true")));
        downloader.setFresh(Boolean.parseBoolean(System.getProperty(CamelJBangConstants.FRESH, "false")));
        downloader.build();
        return downloader;
    }
}
