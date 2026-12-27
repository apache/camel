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
package org.apache.camel.dsl.jbang.core.commands.test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.aesh.command.impl.parser.CommandLineParser;
import org.aesh.command.invocation.CommandInvocation;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.commands.CommandMetadata;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The sub-commands of camel test agent: the help listed start, run and stop three times (CAMEL-28915).
 */
class TestAgentCommandsTest {

    @Test
    void theHelpListsTheSubcommandsOnce() throws Exception {
        CommandLineParser<CommandInvocation> agent = agentParser();
        agent.updateAnsiMode(false);
        String help = agent.printHelp();

        assertEquals(1, occurrences(help, "start  Starts the Citrus agent as a server"), help);
        assertEquals(1, occurrences(help, "run    Runs tests on the agent server"), help);
        assertEquals(1, occurrences(help, "stop   Stop the Citrus agent service"), help);
    }

    @Test
    void theSubcommandsAreThoseOfThePlugin() throws Exception {
        // the commands of the plugin run the Citrus commands with the class loader of the plugin
        List<String> commands = new ArrayList<>();
        for (CommandLineParser<CommandInvocation> sub : agentParser().getAllChildParsers()) {
            commands.add(sub.getProcessedCommand().name() + "=" + sub.getCommand().getClass().getSimpleName());
        }

        assertEquals(List.of("start=TestAgentStart", "run=TestAgentRun", "stop=TestAgentStop"), commands);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theDocumentationOfTheCommandsHasTheSubcommands() throws Exception {
        Map<String, Object> test = CommandMetadata.pluginCommands(TestPlugin.class).get(0);
        Map<String, Object> agent = ((List<Map<String, Object>>) test.get("subcommands")).stream()
                .filter(c -> "agent".equals(c.get("name"))).findFirst().orElseThrow();
        List<String> names = ((List<Map<String, Object>>) agent.get("subcommands")).stream()
                .map(c -> (String) c.get("name")).sorted().toList();

        assertEquals(List.of("run", "start", "stop"), names);
    }

    private static CommandLineParser<CommandInvocation> agentParser() throws Exception {
        // the aesh metadata as the CLI uses it (see CamelJBangMain#execute)
        CamelJBangMain.useCommandMetadata();
        CamelJBangMain main = new CamelJBangMain();
        CommandTree commandLine = new CommandTree(main);
        new TestPlugin().customize(commandLine, main);
        return commandLine.getSubcommands().get("test").getSubcommands().get("agent").parser();
    }

    private static int occurrences(String text, String part) {
        int count = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
            count++;
        }
        return count;
    }
}
