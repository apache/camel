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
package org.apache.camel.dsl.jbang.core.commands.process;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.jolokia.jvmagent.client.command.CommandDispatcher;
import org.jolokia.jvmagent.client.util.OptionsAndArgs;
import org.jolokia.jvmagent.client.util.PlatformUtils;
import org.jolokia.jvmagent.client.util.VirtualMachineHandlerOperations;

@CommandDefinition(name = "jolokia", description = "Attach Jolokia JVM Agent to a running Camel integration",
                   generateHelp = true,
                   footer = {
                           "Examples:",
                           "  camel jolokia myApp",
                           "  camel jolokia myApp --stop" })
public class Jolokia extends ProcessBaseCommand {

    @Argument(paramLabel = "name", required = true, description = "Name or pid of running Camel integration")
    String name;

    @Option(name = "stop", hasValue = false, description = "Stops the Jolokia JVM Agent in the running Camel integration")
    boolean stop;

    @Option(name = "port",
            description = "To use a specific port number when attaching Jolokia JVM Agent (default a free port is found in range 8778-9999)")
    int port;

    private volatile long pid;

    @Override
    public Integer doCall() throws Exception {
        // exactly one running integration, or exit 3 (as camel hawtio does with a name too)
        this.pid = ProcessFinder.requireOne(name).pid();
        int exitCode;
        try {
            OptionsAndArgs options;
            if (stop) {
                options = new OptionsAndArgs(null, "stop", Long.toString(pid));
            } else {
                long p = port;
                if (p <= 0) {
                    p = AvailablePortFinder.getNextAvailable(8778, 10000);
                }
                options = new OptionsAndArgs(
                        null, "--port", Long.toString(p), "--discoveryEnabled", "true", "start", Long.toString(pid));
            }

            // OptionsAndArgs resolves the JAR that has its own class. In the camel-launcher
            // distribution this is a JAR in lib/ that is not an agent. The distribution ships
            // the Jolokia agent JAR in bin/, so look for it there.
            File resolvedJar = OptionsAndArgs.lookupJarFile();
            if (!isJolokiaAgentJar(resolvedJar)) {
                File agentJar = findJolokiaAgentJar(resolvedJar);
                if (agentJar != null) {
                    Field jarFileField = OptionsAndArgs.class.getDeclaredField("jarFile");
                    jarFileField.setAccessible(true);
                    jarFileField.set(options, agentJar);
                }
            }

            VirtualMachineHandlerOperations vmHandler = PlatformUtils.createVMAccess(options);
            CommandDispatcher dispatcher = new CommandDispatcher(options);

            Object vm = options.needsVm() ? vmHandler.attachVirtualMachine() : null;
            try {
                exitCode = dispatcher.dispatchCommand(vm, vmHandler);
            } finally {
                if (vm != null) {
                    vmHandler.detachAgent(vm);
                }
            }
        } catch (Exception e) {
            printer().printErr("Cannot execute jolokia command due: " + e.getMessage());
            exitCode = 1;
        }

        return exitCode;
    }

    /**
     * Checks whether the given JAR file is a Jolokia agent JAR by inspecting its manifest for the Agent-Class
     * attribute.
     */
    private boolean isJolokiaAgentJar(File jar) {
        if (jar == null || !jar.isFile()) {
            return false;
        }
        try (JarFile jf = new JarFile(jar)) {
            Manifest manifest = jf.getManifest();
            if (manifest != null) {
                String agentClass = manifest.getMainAttributes().getValue("Agent-Class");
                return agentClass != null && agentClass.contains("jolokia");
            }
        } catch (IOException e) {
            // not a valid JAR or unreadable
        }
        return false;
    }

    /**
     * Finds the Jolokia agent JAR that the camel-launcher distribution ships in the bin/ directory. The given JAR file
     * is in the lib/ directory of the distribution, or in bin/ itself.
     */
    static File findJolokiaAgentJar(File launcherJar) {
        if (launcherJar == null || !launcherJar.isFile()) {
            return null;
        }
        Path dir = launcherJar.toPath().toAbsolutePath().getParent();
        for (Path candidate : List.of(dir, dir.resolveSibling("bin"))) {
            if (!Files.isDirectory(candidate)) {
                continue;
            }
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(candidate, "jolokia-*-javaagent.jar")) {
                for (Path entry : stream) {
                    return entry.toFile();
                }
            } catch (IOException e) {
                // directory not readable
            }
        }
        return null;
    }

    long getPid() {
        return pid;
    }
}
