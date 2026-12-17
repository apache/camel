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

import java.nio.file.Files;
import java.nio.file.Path;

import io.quarkiverse.mcp.server.ToolCallException;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Isolated, with a home of its own, because the processes are found by the status files in the Camel directory of the
 * home, which is global: the integrations that other tests or builds of the machine run must not be seen, and another
 * test must not change the home meanwhile.
 */
@Isolated
class RuntimeServiceTest {

    @TempDir
    Path home;

    private Path previousHome;

    @BeforeEach
    void useTempHome() {
        previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
    }

    @AfterEach
    void restoreHome() {
        CommandLineHelper.useHomeDir(previousHome.toString());
    }

    @Test
    void discoverProcessesReturnsEmptyWhenNoneRunning() {
        RuntimeService service = new RuntimeService();
        assertThat(service.discoverProcesses()).isEmpty();
    }

    @Test
    void findSingleProcessThrowsWhenNoneRunning() {
        RuntimeService service = new RuntimeService();
        assertThatThrownBy(() -> service.findSingleProcess(null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("No running Camel processes found");
    }

    @Test
    void findSingleProcessThrowsForInvalidPid() {
        RuntimeService service = new RuntimeService();
        assertThatThrownBy(() -> service.findSingleProcess("99999999"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("Camel process");
    }

    /**
     * CAMEL-26396: a status file of the server's own pid, as a scratch context left it, does not make the server an
     * integration.
     */
    @Test
    void theServerIsNeverAProcessOfItsOwn() throws Exception {
        long pid = ProcessHandle.current().pid();
        Files.createDirectories(CommandLineHelper.getCamelDir());
        Files.writeString(CommandLineHelper.getCamelDir().resolve(pid + "-status.json"),
                "{\"context\":{\"name\":\"camel-14\",\"phase\":4,\"state\":\"Starting\"}}");
        RuntimeService service = new RuntimeService();

        assertThat(service.discoverProcesses()).isEmpty();
        assertThatThrownBy(() -> service.findSingleProcess(null))
                .isInstanceOf(ToolCallException.class)
                .hasMessage("No running Camel processes found");
        assertThatThrownBy(() -> service.findSingleProcess(String.valueOf(pid)))
                .isInstanceOf(ToolCallException.class)
                .hasMessageStartingWith("pid " + pid + " is this MCP server");
    }

    @Test
    void readStatusReturnsNullForNonExistentPid() {
        RuntimeService service = new RuntimeService();
        assertThat(service.readStatus(99999999L)).isNull();
    }
}
