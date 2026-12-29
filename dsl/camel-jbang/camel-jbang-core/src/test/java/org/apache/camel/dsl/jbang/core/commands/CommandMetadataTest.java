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

import java.util.List;
import java.util.Map;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionVisibility;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.apache.camel.dsl.jbang.core.common.Plugin;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CommandMetadataTest {

    @Test
    void commandsOfTheCli() throws Exception {
        List<Map<String, Object>> commands = CommandMetadata.commands();

        // added under another name than the name of its @CommandDefinition(name = "", description = "", generateHelp = true, sortOptions = true) (complete)
        Map<String, Object> completion = command(commands, "completion");
        assertThat(completion.get("sourceClass")).isEqualTo(Complete.class.getCanonicalName());
        assertThat(subcommands(command(commands, "get"))).extracting(c -> c.get("name")).contains("group", "route");

        Map<String, Object> run = command(commands, "run");
        assertThat(run.get("hidden")).isEqualTo(false);
        Map<String, Object> dev = option(run, "--reload,--dev");
        assertThat(dev.get("javaType")).isEqualTo("boolean");
        assertThat(dev.get("hidden")).isEqualTo(false);
        assertThat(option(run, "--dep,--dependency").get("javaType")).isEqualTo("java.util.List");
    }

    @Test
    @SuppressWarnings("unchecked")
    void argumentsFooterAndGroup() throws Exception {
        List<Map<String, Object>> commands = CommandMetadata.commands();

        Map<String, Object> run = command(commands, "run");
        assertThat(run.get("group")).isEqualTo("Running");
        assertThat((List<String>) run.get("footer")).startsWith("Examples:", "  camel run hello.java");
        Map<String, Object> files = ((List<Map<String, Object>>) run.get("arguments")).get(0);
        assertThat(files).containsEntry("name", "files").containsEntry("many", true).containsEntry("required", false);
        assertThat((String) files.get("description")).startsWith("The Camel file(s) to run.");

        // one value, that must be given; its label has brackets in the annotation or not, here it has none
        Map<String, Object> infraRun = command(subcommands(command(commands, "infra")), "run");
        assertThat(infraRun.get("group")).isNull();
        Map<String, Object> service = ((List<Map<String, Object>>) infraRun.get("arguments")).get(0);
        assertThat(service).containsEntry("name", "service").containsEntry("required", true);
        assertThat((List<?>) command(commands, "completion").get("arguments")).isEmpty();
    }

    @Test
    void valuesAsWrittenInTheAnnotations() throws Exception {
        List<Map<String, Object>> commands = CommandMetadata.commands();

        // not filled in by picocli from the system properties of the JVM
        Map<String, Object> add = command(subcommands(command(commands, "plugin")), "add");
        assertThat(option(add, "--version").get("defaultValue")).isEqualTo("${camel-version}");

        // the completion candidates for a description that lists them, and the description as written
        Map<String, Object> receive = command(subcommands(command(commands, "cmd")), "receive");
        Map<String, Object> output = option(receive, "--output");
        assertThat(output.get("description")).isEqualTo("Output format (${COMPLETION-CANDIDATES})");
        assertThat(output.get("completionCandidates")).isEqualTo(List.of("text", "json"));
        assertThat(option(receive, "--grep").get("javaType")).isEqualTo("java.lang.String[]");
    }

    @Test
    void commandsOfAPlugin() throws Exception {
        List<Map<String, Object>> commands = CommandMetadata.pluginCommands(FooPlugin.class);

        assertThat(commands).hasSize(1);
        Map<String, Object> foo = commands.get(0);
        assertThat(foo.get("name")).isEqualTo("foo");
        assertThat(foo.get("description")).isEqualTo("The foo commands");
        assertThat(foo.get("sourceClass")).isEqualTo(FooCommand.class.getCanonicalName());
        assertThat(option(foo, "--profile").get("defaultValue")).isEqualTo("dev");
        assertThat(option(foo, "--secret").get("hidden")).isEqualTo(true);
        assertThat(option(foo, "--secret").get("paramLabel")).isNull();
        assertThat(option(foo, "--label").get("paramLabel")).isEqualTo("<key=value>");
        assertThat(option(foo, "--label").get("required")).isEqualTo(true);

        // once, not again under its alias
        assertThat(subcommands(foo)).extracting(c -> c.get("name")).containsExactly("bar");
        Map<String, Object> bar = subcommands(foo).get(0);
        // aesh has no hidden commands (picocli: @Command(hidden = true)); the CLI has none either
        assertThat(bar.get("hidden")).isEqualTo(false);
        assertThat(bar.get("deprecated")).isEqualTo(true);
        // the option of the parent for its sub-commands is documented with the parent
        // (aesh gives every command its help option)
        assertThat(options(bar)).extracting(o -> o.get("names")).containsExactlyInAnyOrder("-h,--help", "--name");
    }

    private static Map<String, Object> command(List<Map<String, Object>> commands, String name) {
        return commands.stream().filter(c -> name.equals(c.get("name"))).findFirst()
                .orElseThrow(() -> new AssertionError("No command " + name));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> subcommands(Map<String, Object> command) {
        return (List<Map<String, Object>>) command.get("subcommands");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> options(Map<String, Object> command) {
        return (List<Map<String, Object>>) command.get("options");
    }

    private static Map<String, Object> option(Map<String, Object> command, String names) {
        return options(command).stream().filter(o -> names.equals(o.get("names"))).findFirst()
                .orElseThrow(() -> new AssertionError("No option " + names + " in " + command.get("name")));
    }

    public static class FooPlugin implements Plugin {

        @Override
        public void customize(CommandTree commandLine, CamelJBangMain main) {
            commandLine.addSubcommand("foo", new CommandTree(new FooCommand())
                    .addSubcommand("bar", new CommandTree(new BarCommand())));
        }
    }

    @CommandDefinition(name = "foo", description = "The foo commands", generateHelp = true, sortOptions = true)
    public static class FooCommand implements Command<CommandInvocation> {

        @Option(name = "profile", description = "Profile", defaultValue = "dev", inherited = true)
        String profile;

        @Option(name = "secret", description = "Not documented", visibility = OptionVisibility.HIDDEN)
        String secret;

        @Option(name = "label", description = "A label", argument = "<key=value>", required = true)
        String label;

        @Override
        public CommandResult execute(CommandInvocation invocation) {
            return CommandResult.SUCCESS;
        }
    }

    @Deprecated
    @CommandDefinition(name = "bar", description = "The bar command", generateHelp = true, sortOptions = true)
    public static class BarCommand implements Command<CommandInvocation> {

        @Option(name = "name", description = "The name")
        String name;

        @Override
        public CommandResult execute(CommandInvocation invocation) {
            return CommandResult.SUCCESS;
        }
    }
}
