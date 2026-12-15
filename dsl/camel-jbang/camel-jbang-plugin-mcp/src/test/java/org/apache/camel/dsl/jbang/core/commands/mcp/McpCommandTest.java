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

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.LauncherHelper;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * camel mcp downloads the MCP server and runs it with the Java of the CLI, without JBang (CAMEL-28272).
 */
class McpCommandTest {

    @TempDir
    Path dir;

    @Test
    void stdioRunsTheServerJarWithTheJavaOfTheCli() {
        McpCommand command = new CamelJBangMain().command(new McpCommand());

        Path jar = dir.resolve("camel-jbang-mcp-4.25.0-runner.jar");
        assertThat(command.serverCommand(jar)).containsExactly(
                LauncherHelper.getJavaCommand(), "-Dquarkus.log.level=WARN", "-jar", jar.toString());
    }

    @Test
    void httpGivesThePortToTheServer() {
        McpCommand command = new CamelJBangMain().command(new McpCommand());
        command.http = true;
        command.port = 9123;
        command.logLevel = "DEBUG";

        Path jar = dir.resolve("camel-jbang-mcp-4.25.0-runner.jar");
        List<String> cmd = command.serverCommand(jar);
        assertThat(cmd).containsExactly(
                LauncherHelper.getJavaCommand(), "-Dquarkus.log.level=DEBUG", "-Dquarkus.http.host-enabled=true",
                "-Dquarkus.http.port=9123", "-jar", jar.toString());
    }

    @Test
    void runsTheServerAndAnswersWithItsExitCode() throws Exception {
        Path jar = fakeServerJar();
        McpCommand command = new CamelJBangMain().command(new McpCommand() {
            @Override
            Path resolveServer(String mcpVersion) {
                assertThat(mcpVersion).isEqualTo("4.25.0");
                return jar;
            }
        });
        command.version = "4.25.0";
        command.http = true;
        command.port = 9123;
        command.logLevel = "DEBUG";

        assertThat(command.doCall()).isEqualTo(FakeMcpServer.EXPECTED);
    }

    @Test
    void serverThatCannotBeDownloadedSaysWhich() {
        McpCommand command = new CamelJBangMain().command(new McpCommand() {
            @Override
            MavenDownloader createDownloader() {
                // offline: the version is in no local repository, so the download fails at once
                MavenDownloaderImpl downloader = new MavenDownloaderImpl();
                downloader.setOffline(true);
                downloader.build();
                return downloader;
            }
        });
        command.version = "0.0.0-no-such-version-28272";

        assertThatThrownBy(command::doCall)
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.FAILURE))
                .hasMessageContaining("Cannot download the Camel MCP server")
                .hasMessageContaining("org.apache.camel:camel-jbang-mcp:jar:runner:0.0.0-no-such-version-28272")
                .hasMessageNotContaining("JBang");
    }

    // a JAR that runs FakeMcpServer from the test classes, as java -jar runs the runner JAR of the MCP server
    private Path fakeServerJar() throws Exception {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.put(Attributes.Name.MAIN_CLASS, FakeMcpServer.class.getName());
        attributes.put(Attributes.Name.CLASS_PATH,
                FakeMcpServer.class.getProtectionDomain().getCodeSource().getLocation().toString());
        Path jar = dir.resolve("fake-mcp-server.jar");
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream ignored = new JarOutputStream(out, manifest)) {
            // the manifest is all
        }
        return jar;
    }
}
