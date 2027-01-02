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

import java.io.File;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Properties;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.util.FileUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ExportMainApplicationPropertiesTest extends CamelCommandBaseTestSupport {

    private File workingDir;
    private File baseDir;
    private File profile;

    @BeforeEach
    @Override
    public void setup() throws Exception {
        super.setup();
        useTestWorkDir();
        workingDir = Files.createTempDirectory("camel-export").toFile();
        // a base directory of its own: the application.properties of the module directory is shared with the other forks
        baseDir = Files.createTempDirectory("camel-export-base").toFile();
        profile = new File(baseDir, "application.properties");
    }

    @AfterEach
    public void end() {
        // force removing, since deleteOnExit is not removing.
        FileUtil.removeDir(workingDir);
        FileUtil.removeDir(baseDir);
    }

    private static Stream<Arguments> runtimeProvider() {
        Stream.Builder<Arguments> builder = Stream.builder();
        builder.add(Arguments.of(RuntimeType.quarkus));
        // camel-spring-boot 4.19+ requires JDK 21 (Spring Boot 4)
        if (Runtime.version().feature() >= 21) {
            builder.add(Arguments.of(RuntimeType.springBoot));
        }
        builder.add(Arguments.of(RuntimeType.main));
        return builder.build();
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldExportUserPropertyOverride(RuntimeType rt) throws Exception {
        // prepare as we need application.properties that contains configuration to be overridden
        Files.copy(
                Paths.get("src/test/resources/sample-application.properties"),
                profile.toPath(),
                StandardCopyOption.REPLACE_EXISTING);

        // We need a real file as we want to test the generated content
        Export command = createCommand(rt,
                new String[] { "src/test/resources/route.yaml", "src/test/resources/sample-application.properties" },
                "--gav=examples:route:1.0.0", "--dir=" + workingDir, "--quiet",
                "--property", "hello=test");
        int exit = command.doCall();

        Assertions.assertEquals(0, exit);
        // Application properties
        File appProperties = new File(workingDir + "/src/main/resources", "application.properties");
        Assertions.assertTrue(appProperties.exists(), "Missing application properties");
        Properties appProps = new Properties();
        appProps.load(new FileInputStream(appProperties));
        Assertions.assertEquals("test", appProps.getProperty("hello"));
        Assertions.assertEquals("true", appProps.getProperty("another.property"));
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldUseProdProfileByDefault(RuntimeType rt) throws Exception {
        Files.writeString(profile.toPath(), "hello=world\n");
        Files.writeString(baseDir.toPath().resolve("application-prod.properties"),
                "production.property=true\ncamel.main.devConsoleEnabled=true\n");

        Export command = createCommand(rt, new String[] { "src/test/resources/route.yaml" });
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Properties appProps = new Properties();
        try (FileInputStream in = new FileInputStream(
                workingDir.toPath().resolve("src/main/resources/application.properties").toFile())) {
            appProps.load(in);
        }
        var prodProfile = workingDir.toPath()
                .resolve("src/main/resources/application-prod.properties");
        Assertions.assertTrue(Files.isRegularFile(prodProfile),
                "The selected production profile file must be exported");
        Assertions.assertTrue(Files.readString(prodProfile).contains("production.property=true"),
                "The exported production profile must retain its settings");

        if (rt == RuntimeType.quarkus) {
            // Do not set an unscoped Camel prod profile: Quarkus dev mode must remain in dev.
            Assertions.assertEquals("prod", appProps.getProperty("%prod.camel.main.profile"));
            Assertions.assertNull(appProps.getProperty("camel.main.profile"));
        } else {
            Assertions.assertEquals("prod", appProps.getProperty("camel.main.profile"));
        }
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldRespectExplicitExportProfile(RuntimeType rt) throws Exception {
        Files.writeString(profile.toPath(), "hello=world\n");
        Files.writeString(baseDir.toPath().resolve("application-dev.properties"), "dev.property=true\n");
        Files.writeString(baseDir.toPath().resolve("application-prod.properties"), "prod.property=true\n");

        Export command = createCommand(rt, new String[] { "src/test/resources/route.yaml" }, "--profile=dev");
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Properties appProps = new Properties();
        try (FileInputStream in = new FileInputStream(
                workingDir.toPath().resolve("src/main/resources/application.properties").toFile())) {
            appProps.load(in);
        }
        Assertions.assertEquals("dev", appProps.getProperty("camel.main.profile"));
        Assertions.assertNull(appProps.getProperty("%prod.camel.main.profile"));
        if (rt != RuntimeType.quarkus) {
            Assertions.assertTrue(Files.exists(
                    workingDir.toPath().resolve("src/main/resources/application-dev.properties")));
            Assertions.assertFalse(Files.exists(
                    workingDir.toPath().resolve("src/main/resources/application-prod.properties")));
        }
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldRespectCamelProfileInApplicationProperties(RuntimeType rt) throws Exception {
        Files.writeString(profile.toPath(), "camel.main.profile=dev\n");
        Files.writeString(baseDir.toPath().resolve("application-dev.properties"), "dev.property=true\n");
        Files.writeString(baseDir.toPath().resolve("application-prod.properties"), "prod.property=true\n");

        Export command = createCommand(rt, new String[] { "src/test/resources/route.yaml" });
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Properties appProps = new Properties();
        try (FileInputStream in = new FileInputStream(
                workingDir.toPath().resolve("src/main/resources/application.properties").toFile())) {
            appProps.load(in);
        }
        Assertions.assertEquals("dev", appProps.getProperty("camel.main.profile"));
        Assertions.assertNull(appProps.getProperty("%prod.camel.main.profile"));
        if (rt != RuntimeType.quarkus) {
            Assertions.assertTrue(Files.exists(
                    workingDir.toPath().resolve("src/main/resources/application-dev.properties")));
            Assertions.assertFalse(Files.exists(
                    workingDir.toPath().resolve("src/main/resources/application-prod.properties")));
        }
    }

    private Export createCommand(RuntimeType rt, String[] files, String... args) {
        Export command = new CamelJBangMain().command(new Export());
        command.exportBaseDir = baseDir.toPath();
        CommandLineTestHelper.parse(command, "--gav=examples:route:1.0.0", "--dir=" + workingDir, "--quiet",
                "--runtime=%s".formatted(rt.runtime()),
                CamelCommandBaseTestSupport.quarkusExtRegistry());
        if (args != null) {
            CommandLineTestHelper.parse(command, args);
        }
        // Set the target directly as well as parsing --dir: this test exercises profile handling,
        // not the command-line parser, and must always inspect the isolated export directory.
        command.exportOptions.exportDir = workingDir.getAbsolutePath();
        // the export adds the application.properties it finds
        command.files = new ArrayList<>(Arrays.asList(files));
        return command;
    }

}
