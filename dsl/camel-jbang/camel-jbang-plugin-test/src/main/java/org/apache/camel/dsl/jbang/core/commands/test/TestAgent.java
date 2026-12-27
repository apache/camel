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

import java.util.List;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.invocation.CommandInvocation;
import org.citrusframework.jbang.cli.CitrusJBangMain;
import org.citrusframework.jbang.cli.commands.Agent;

/**
 * The Citrus {@link Agent} group command, whose sub-commands are those that {@link TestPlugin} adds to its command tree
 * ({@link TestAgentStart}, {@link TestAgentRun} and {@link TestAgentStop}), which run the plain Citrus commands with
 * the class loader of the plugin. The sub-commands extend those of Citrus, which need an {@link Agent} as their parent
 * command.
 * <p>
 * aesh adds the sub-commands of a group command from three places: the {@code groupCommands} of its definition (the
 * plain Citrus commands, in the generated metadata of {@link Agent}), its {@link #getCommands()}, and the command tree.
 * The help listed start, run and stop three times, and a plain Citrus command could be the one that ran (CAMEL-28915).
 * So this command has a definition of its own, without {@code groupCommands} ({@link TestPlugin} has aesh read it
 * instead of the metadata of {@link Agent}), and no commands of its own: only those of the command tree, which also
 * list them in the documentation of the commands.
 */
@CommandDefinition(name = "agent", description = "Manage Citrus agents (use agent --help to see sub commands)",
                   generateHelp = true)
public class TestAgent extends Agent {

    public TestAgent(CitrusJBangMain main) {
        super(main);
    }

    @Override
    public List<Command<CommandInvocation>> getCommands() {
        // the sub-commands are those of the command tree (see TestPlugin)
        return List.of();
    }
}
