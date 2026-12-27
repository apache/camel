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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandException;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.VersionHelper;
import org.apache.camel.dsl.jbang.core.commands.ai.CitrusTestExamples;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.util.IOHelper;
import org.citrusframework.CitrusSettings;
import org.citrusframework.CitrusVersion;
import org.citrusframework.jbang.cli.CitrusJBangMain;
import org.citrusframework.jbang.cli.commands.Init;

/**
 * Automatically uses test subfolder as a working directory for creating new tests. Automatically adds a
 * citrus-application.properties configuration if not present. With --example, writes a Citrus test that works with the
 * route it tests (CAMEL-27523).
 */
public class TestInit extends Init {

    @Option(name = "example",
            description = "Writes a Citrus test that works, with the route it tests, as the test file: http-server, log,"
                          + " kafka or sql (camel test doc examples describes them). Files that exist are kept unless"
                          + " --force is given")
    String example;

    public TestInit(CitrusJBangMain citrus) {
        super(citrus);
    }

    @Override
    public CommandResult execute(CommandInvocation invocation)
            throws CommandException, InterruptedException {
        if (example != null && !example.isBlank()) {
            return TestPlugin.withClassLoader(inv -> CommandResult.valueOf(writeExample()), invocation);
        }
        return TestPlugin.withClassLoader(super::execute, invocation);
    }

    private int writeExample() {
        CitrusTestExamples.Example e = CitrusTestExamples.find(example);
        if (e == null) {
            printer().printErr("There is no Citrus test example '%s': %s".formatted(example, CitrusTestExamples.kinds()));
            return 1;
        }
        try {
            String file = TestPlugin.readField(Init.class, "file", this);
            String directory = TestPlugin.readField(Init.class, "directory", this);
            boolean force = TestPlugin.<Boolean> readField(Init.class, "force", this);
            Path testDir = Path.of(resolveTargetDirectory(directory)).toAbsolutePath().normalize();
            Path projectDir = testDir.getParent() != null ? testDir.getParent() : testDir;
            Path cwd = Path.of("").toAbsolutePath();
            List<String> written = new ArrayList<>();
            for (Map.Entry<String, String> f : exampleFiles(e, file).entrySet()) {
                Path target = f.getKey().startsWith(TestPlugin.TEST_DIR + "/")
                        ? testDir.resolve(f.getKey().substring(TestPlugin.TEST_DIR.length() + 1))
                        : projectDir.resolve(f.getKey());
                Path shown = cwd.relativize(target);
                if (Files.exists(target) && !force) {
                    printer().printErr("Keeping %s, which exists (--force replaces it)".formatted(shown));
                    continue;
                }
                Files.createDirectories(target.getParent());
                Files.writeString(target, f.getValue());
                written.add(shown.toString().replace('\\', '/'));
            }
            initAdditionalFiles(testDir);
            for (String w : written) {
                printer().println("Created " + w);
            }
            String test = projectDir.relativize(testDir.resolve(testFileName(e, file))).toString().replace('\\', '/');
            printer().println("Run the test from %s with: camel test run %s%s".formatted(
                    projectDir.equals(cwd) ? "this directory" : projectDir.toString(), test,
                    e.requires() != null ? " (it needs " + e.requires() + ")" : ""));
            return 0;
        } catch (ReflectiveOperationException | IOException ex) {
            printer().printErr("Cannot write the example %s: %s".formatted(e.kind(), ex.getMessage()));
            return 1;
        }
    }

    /** The test file of an example: the file given, a Citrus test of that name, or the test of the example. */
    static String testFileName(CitrusTestExamples.Example e, String file) {
        String name = file != null && !file.isBlank() ? Path.of(file).getFileName().toString() : null;
        if (name == null) {
            return Path.of(e.test()).getFileName().toString();
        }
        return name.endsWith(".citrus.it.yaml")
                ? name : name.replaceFirst("(\\.citrus)?(\\.it)?(\\.ya?ml)?$", "") + ".citrus.it.yaml";
    }

    /**
     * The files of an example by their path from the project directory, with the test under the file name given, and
     * named after it.
     */
    static Map<String, String> exampleFiles(CitrusTestExamples.Example e, String file) {
        Map<String, String> files = new LinkedHashMap<>();
        String testName = testFileName(e, file);
        String baseName = testName.substring(0, testName.length() - ".citrus.it.yaml".length());
        CitrusTestExamples.files(e).forEach((path, content) -> {
            if (path.equals(e.test())) {
                files.put(TestPlugin.TEST_DIR + "/" + testName,
                        content.replaceFirst("(?m)^name: .*$", "name: " + baseName + "-test"));
            } else {
                files.put(path, content);
            }
        });
        return files;
    }

    @Override
    protected String resolveTargetDirectory(String directory) {
        if (directory == null || ".".equals(directory)) {
            return TestPlugin.TEST_DIR;
        }

        return super.resolveTargetDirectory(directory);
    }

    @Override
    protected void initAdditionalFiles(Path workingDir) {
        // Create Citrus application properties if not present
        if (!workingDir.resolve(CitrusSettings.getApplicationPropertiesFile()).toFile().exists()) {
            Path citrusApplicationProperties = workingDir.resolve(CitrusSettings.getApplicationPropertiesFile());
            try (InputStream is
                    = TestPlugin.class.getClassLoader()
                            .getResourceAsStream("templates/citrus-application-properties.tmpl")) {
                String context = IOHelper.loadText(is);

                context = context.replaceAll("\\{\\{ \\.CitrusVersion }}", CitrusVersion.version());
                context = context.replaceAll("\\{\\{ \\.CamelVersion }}", new VersionHelper().getVersion());

                ExportHelper.safeCopy(new ByteArrayInputStream(context.getBytes(StandardCharsets.UTF_8)),
                        citrusApplicationProperties);
            } catch (Exception e) {
                printer().printErr("Failed to create '%s' in: %s"
                        .formatted(CitrusSettings.getApplicationPropertiesFile(), citrusApplicationProperties));
            }
        }
    }
}
