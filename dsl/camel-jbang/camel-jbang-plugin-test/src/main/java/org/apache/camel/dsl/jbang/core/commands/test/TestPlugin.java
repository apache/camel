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

import java.lang.reflect.Field;
import java.util.Optional;
import java.util.Set;

import org.aesh.command.CommandException;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.metadata.MetadataProviderRegistry;
import org.apache.camel.catalog.VersionHelper;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CamelJBangPlugin;
import org.apache.camel.dsl.jbang.core.common.CommandMetadataRegistry;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.apache.camel.dsl.jbang.core.common.LauncherHelper;
import org.apache.camel.dsl.jbang.core.common.Plugin;
import org.apache.camel.dsl.jbang.run.common.PluginExporter;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.citrusframework.CitrusVersion;
import org.citrusframework.jbang.cli.CitrusJBangMain;
import org.citrusframework.jbang.cli._AeshMetadataRegistry;
import org.citrusframework.jbang.cli.commands.Agent;
import org.citrusframework.jbang.cli.commands.Init;
import org.citrusframework.jbang.cli.commands.Run;

@CamelJBangPlugin(name = "camel-jbang-plugin-test", firstVersion = "4.14.0", appliesTo = { "export" })
public class TestPlugin implements Plugin {

    public static final String TEST_DIR = "test";

    /** How Citrus runs the Camel CLI for the camel: cli: actions of a test: jbang (its default) or launcher. */
    static final String CITRUS_CLI_TYPE = "citrus.camel.cli.type";
    static final String CITRUS_CLI_TYPE_ENV = "CITRUS_CAMEL_CLI_TYPE";
    /** The Camel launcher JAR that Citrus runs (java -jar) with the launcher type. */
    static final String CITRUS_LAUNCHER_JAR = "citrus.camel.cli.launcher.jar.path";
    static final String CITRUS_LAUNCHER_JAR_ENV = "CITRUS_CAMEL_CLI_LAUNCHER_JAR_PATH";

    @Override
    public void customize(CommandTree commandLine, CamelJBangMain main) {
        // the CLI tells aesh to use only its own metadata registry (no class path scan), so register the generated
        // aesh metadata of the Citrus commands, which the commands of this plugin extend (see TestInit). TestRun has
        // an option of its own (--json): aesh reads the annotations of TestRun and Run at run time, as for a command
        // of the CLI that a plugin extends with options (see CommandMetadataRegistry); TestInit too (--example). And
        // TestAgent, whose own definition has no group commands, as its sub-commands are those of the command tree
        // below: the metadata of Agent adds the plain Citrus ones (see TestAgent)
        MetadataProviderRegistry.register(new CommandMetadataRegistry(
                new _AeshMetadataRegistry(), Set.of(Run.class.getName(), Init.class.getName(), Agent.class.getName())));

        CitrusJBangMain citrus = new CitrusJBangMain();
        citrus.withPrinter(new PipedPrinter(main.getOut()));

        commandLine.addSubcommand("test", new CommandTree(main.command(new TestCommand()))
                .addSubcommand("init", new CommandTree(new TestInit(citrus)))
                .addSubcommand("inspect", new CommandTree(new TestInspect(citrus)))
                .addSubcommand("run", new CommandTree(new TestRun(citrus)))
                .addSubcommand("ps", new CommandTree(new TestListTests(citrus)), "ls")
                .addSubcommand("validate", new CommandTree(main.command(new TestValidate())))
                .addSubcommand("doc", new CommandTree(main.command(new TestDoc())))
                .addSubcommand("agent", new CommandTree(new TestAgent(citrus))
                        .addSubcommand("start", new CommandTree(new TestAgentStart(citrus)))
                        .addSubcommand("run", new CommandTree(new TestAgentRun(citrus)))
                        .addSubcommand("stop", new CommandTree(new TestAgentStop(citrus)))));
    }

    @Override
    public Optional<PluginExporter> getExporter() {
        return Optional.of(new TestPluginExporter());
    }

    static boolean isCamelLauncherRuntime() {
        return Boolean.parseBoolean(System.getProperty("camel.launcher", "false"));
    }

    /**
     * Executes a Citrus command with the plugin class loader set as the thread context class loader, restoring the
     * original class loader afterward. Also sets the Citrus and Camel version system properties that Citrus commands
     * use for Maven artifact resolution. In the Camel Launcher runtime the class loader is already correct.
     */
    static CommandResult withClassLoader(
            CitrusCommandAction action, CommandInvocation invocation)
            throws CommandException, InterruptedException {
        System.setProperty("citrus.jbang.version", CitrusVersion.version());
        System.setProperty("citrus.camel.jbang.version", new VersionHelper().getVersion());
        if (LauncherHelper.isRunningFromLauncher() && citrusRunsTheLauncher(CitrusVersion.version())) {
            useLauncher(LauncherHelper.getLauncherJarPath());
        }

        if (!isCamelLauncherRuntime()) {
            ClassLoader tccl = Thread.currentThread().getContextClassLoader();
            try {
                Thread.currentThread().setContextClassLoader(TestPlugin.class.getClassLoader());
                return action.execute(invocation);
            } finally {
                Thread.currentThread().setContextClassLoader(tccl);
            }
        }
        return action.execute(invocation);
    }

    /**
     * Run from the Camel launcher, Citrus runs the Camel CLI with the same launcher JAR, not with JBang: its default
     * starts the integration of a test with jbang camel@apache/camel, and downloads and installs JBang when it is not
     * there (CAMEL-28436). Unless the type of the Camel CLI is set for Citrus.
     */
    /**
     * Whether this Citrus version runs the Camel CLI with the launcher: before Citrus 5.3 the launcher command was
     * broken (sh -c with the arguments as separate words: only java ran), and Citrus then must use JBang.
     */
    static boolean citrusRunsTheLauncher(String citrusVersion) {
        if (citrusVersion == null) {
            return false;
        }
        String[] parts = citrusVersion.split("[.-]");
        try {
            int major = Integer.parseInt(parts[0]);
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            return major > 5 || major == 5 && minor >= 3;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static void useLauncher(String launcherJar) {
        if (System.getProperty(CITRUS_CLI_TYPE) != null || System.getenv(CITRUS_CLI_TYPE_ENV) != null
                || launcherJar == null) {
            return;
        }
        System.setProperty(CITRUS_CLI_TYPE, "launcher");
        if (System.getProperty(CITRUS_LAUNCHER_JAR) == null && System.getenv(CITRUS_LAUNCHER_JAR_ENV) == null) {
            System.setProperty(CITRUS_LAUNCHER_JAR, launcherJar);
        }
    }

    @SuppressWarnings("unchecked")
    static <T> T readField(Class<?> clazz, String name, Object instance) throws ReflectiveOperationException {
        Field field = clazz.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(instance);
    }

    static void writeField(Class<?> clazz, String name, Object instance, Object value)
            throws ReflectiveOperationException {
        Field field = clazz.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    @FunctionalInterface
    interface CitrusCommandAction {
        CommandResult execute(CommandInvocation invocation)
                throws CommandException, InterruptedException;
    }

    /**
     * Delegates Citrus printer API methods to Camel printer implementation.
     *
     * @param delegate the Camel printer.
     */
    private record PipedPrinter(Printer delegate) implements org.citrusframework.jbang.cli.Printer {
        @Override
        public void println() {
            delegate.println();
        }

        @Override
        public void println(String line) {
            delegate.println(line);
        }

        @Override
        public void print(String output) {
            delegate.print(output);
        }

        @Override
        public void printf(String format, Object... args) {
            delegate.printf(format, args);
        }

        @Override
        public void printErr(String message) {
            // errors go to the diagnostics channel (stderr) of the Camel printer
            delegate.printErr(message);
        }
    }
}
