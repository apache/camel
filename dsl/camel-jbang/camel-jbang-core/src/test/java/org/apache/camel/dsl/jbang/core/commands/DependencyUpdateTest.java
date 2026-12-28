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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.util.FileUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;

class DependencyUpdateTest extends CamelCommandBaseTestSupport {

    private File workingDir;

    @BeforeEach
    @Override
    public void setup() throws Exception {
        super.setup();
        useTestWorkDir();
        workingDir = Files.createTempDirectory("camel-dependency-update-tests").toFile();
    }

    @AfterEach
    void end() {
        // force removing, since deleteOnExit is not removing.
        FileUtil.removeDir(workingDir);
    }

    // ==================== Maven dependency update (existing export-based tests) ====================

    @ParameterizedTest
    @MethodSource("exportRuntimeProvider")
    void shouldDependencyUpdate(RuntimeType rt) throws Exception {
        prepareMavenProject(rt);
        checkNoUpdateOnFreshlyGeneratedproject(rt);
        addArangodbToCamelFile();
        checkOneDependencyAddedForArangoDb(rt);
    }

    private void checkOneDependencyAddedForArangoDb(RuntimeType rt) throws Exception {
        StringPrinter secondUpdateCommandPrinter = new StringPrinter();
        DependencyUpdate command
                = new CamelJBangMain().withPrinter(secondUpdateCommandPrinter).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--dir=" + workingDir,
                "--camel-version=4.13.0",
                CamelCommandBaseTestSupport.quarkusExtRegistry(),
                new File(workingDir, "pom.xml").getAbsolutePath());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit, secondUpdateCommandPrinter.getLines().toString());

        List<String> lines = secondUpdateCommandPrinter.getLines();
        Assertions.assertEquals(1, lines.size(), secondUpdateCommandPrinter.getLines().toString());
        Assertions.assertEquals("Updating pom.xml with 1 dependency added", lines.get(0));

        String pomContent = new String(Files.readAllBytes(new File(workingDir, "pom.xml").toPath()));
        switch (rt) {
            case quarkus: {
                assertThat(pomContent).contains("camel-quarkus-arangodb");
                break;
            }
            case springBoot: {
                assertThat(pomContent).contains("camel-arangodb-starter");
                break;
            }
            case main: {
                assertThat(pomContent).contains("camel-arangodb<");
                break;
            }
        }
    }

    private void checkNoUpdateOnFreshlyGeneratedproject(RuntimeType rt) throws Exception {
        DependencyUpdate command = new CamelJBangMain().withPrinter(printer).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--dir=" + workingDir,
                "--camel-version=4.13.0",
                CamelCommandBaseTestSupport.quarkusExtRegistry(),
                new File(workingDir, "pom.xml").getAbsolutePath());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit, printer.getLines().toString());

        List<String> lines = printer.getLines();
        Assertions.assertEquals(1, lines.size(), printer.getLines().toString());
        Assertions.assertEquals("No updates to pom.xml", lines.get(0));
    }

    private void prepareMavenProject(RuntimeType rt) throws Exception {
        StringPrinter initCommandPrinter = new StringPrinter();
        Init initCommand = new CamelJBangMain().withPrinter(initCommandPrinter).command(new Init());
        String camelFilePath = new File(workingDir, "my.camel.yaml").getAbsolutePath();
        CommandLineTestHelper.parse(initCommand, camelFilePath);
        Assertions.assertEquals(0, initCommand.doCall(), initCommandPrinter.getLines().toString());

        StringPrinter exportCommandPrinter = new StringPrinter();
        Export exportCommand = new CamelJBangMain().withPrinter(exportCommandPrinter).command(new Export());
        CommandLineTestHelper.parse(exportCommand,
                "--gav=examples:route:1.0.0",
                "--dir=" + workingDir,
                // the directory has the route that camel init created, which the export replaces with the project
                "--clean-dir", "--yes",
                "--camel-version=4.13.0",
                "--runtime=" + rt.runtime(),
                CamelCommandBaseTestSupport.quarkusExtRegistry(),
                camelFilePath);
        Assertions.assertEquals(0, exportCommand.doCall(), exportCommandPrinter.getLines().toString());
    }

    // ==================== explicit route file as positional argument ====================

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    void shouldDependencyUpdateWithExplicitRouteFile(RuntimeType rt) throws Exception {
        prepareFixtureProject(rt);

        // add arangodb to the route
        addArangodbToCamelFile();

        // pass BOTH pom.xml AND route file as positional arguments
        // (this is the calling convention used by IDE tooling)
        StringPrinter updatePrinter = new StringPrinter();
        DependencyUpdate command = new CamelJBangMain().withPrinter(updatePrinter).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--camel-version=4.13.0",
                "--dir=" + workingDir,
                CamelCommandBaseTestSupport.quarkusExtRegistry(),
                new File(workingDir, "pom.xml").getAbsolutePath(),
                new File(workingDir, "src/main/resources/camel/my.camel.yaml").getAbsolutePath());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit, updatePrinter.getLines().toString());

        String pomContent = Files.readString(new File(workingDir, "pom.xml").toPath());
        switch (rt) {
            case quarkus:
                assertThat(pomContent).contains("camel-quarkus-arangodb");
                break;
            case springBoot:
                assertThat(pomContent).contains("camel-arangodb-starter");
                break;
            case main:
                assertThat(pomContent).contains("camel-arangodb<");
                break;
        }
    }

    // ==================== scan-routes with Maven (fixture-based tests) ====================

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    void shouldScanRoutesAddDependency(RuntimeType rt) throws Exception {
        prepareFixtureProject(rt);

        // add arangodb to the route
        addArangodbToCamelFile();

        // run with --scan-routes
        StringPrinter updatePrinter = new StringPrinter();
        DependencyUpdate command = new CamelJBangMain().withPrinter(updatePrinter).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--scan-routes",
                "--camel-version=4.13.0",
                "--dir=" + workingDir,
                new File(workingDir, "pom.xml").getAbsolutePath());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit, updatePrinter.getLines().toString());

        String pomContent = Files.readString(new File(workingDir, "pom.xml").toPath());
        switch (rt) {
            case quarkus:
                assertThat(pomContent).contains("camel-quarkus-arangodb");
                break;
            case springBoot:
                assertThat(pomContent).contains("camel-arangodb-starter");
                break;
            case main:
                assertThat(pomContent).contains("camel-arangodb<");
                break;
        }
    }

    @Test
    void shouldScanRoutesRemoveUnusedMavenDependency() throws Exception {
        prepareFixtureProject(RuntimeType.main);

        // manually add camel-kafka to the pom.xml (which is not used by the route)
        File pomFile = new File(workingDir, "pom.xml");
        addCamelKafkaToPom(pomFile.toPath());

        // verify kafka is there
        assertThat(Files.readString(pomFile.toPath())).contains("camel-kafka");

        // run with --scan-routes to sync
        StringPrinter updatePrinter = new StringPrinter();
        DependencyUpdate command = new CamelJBangMain().withPrinter(updatePrinter).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--scan-routes",
                "--dir=" + workingDir,
                pomFile.getAbsolutePath());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit, updatePrinter.getLines().toString());

        // camel-kafka should be removed (not used in routes)
        String updatedPom = Files.readString(pomFile.toPath());
        assertThat(updatedPom).doesNotContain("camel-kafka")
                // should still have camel-yaml-dsl (used for the route file)
                .contains("camel-yaml-dsl");
    }

    @Test
    void shouldScanRoutesAddAndRemoveMavenDependency() throws Exception {
        prepareFixtureProject(RuntimeType.main);

        // manually add camel-kafka to the pom.xml (which is not used by the route)
        File pomFile = new File(workingDir, "pom.xml");
        addCamelKafkaToPom(pomFile.toPath());

        // add arangodb to the route
        addArangodbToCamelFile();

        // run with --scan-routes to sync
        StringPrinter updatePrinter = new StringPrinter();
        DependencyUpdate command = new CamelJBangMain().withPrinter(updatePrinter).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--scan-routes",
                "--dir=" + workingDir,
                pomFile.getAbsolutePath());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit, updatePrinter.getLines().toString());

        String updatedPom = Files.readString(pomFile.toPath());
        // camel-kafka should be removed (not used in routes)
        assertThat(updatedPom).doesNotContain("camel-kafka")
                // camel-arangodb should be added (used in the route)
                .contains("camel-arangodb<")
                // should still have camel-yaml-dsl (used for the route file)
                .contains("camel-yaml-dsl");
    }

    @Test
    void shouldScanRoutesOfTheMavenProjectWhenOnlyThePomIsGiven() throws Exception {
        // the routes are in the Maven project, and only the pom.xml is given (CAMEL-28916)
        Path pom = createMavenProject(TIMER_LOG_ROUTE, """
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-core</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-main</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-kafka</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-timer</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-yaml-dsl</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-test-junit6</artifactId>
                            <scope>test</scope>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-sql</artifactId>
                            <scope>provided</scope>
                        </dependency>
                """);

        StringPrinter updatePrinter = new StringPrinter();
        int exit = runDependencyUpdate(updatePrinter, "--scan-routes", pom.toString());
        Assertions.assertEquals(0, exit, updatePrinter.getLines().toString());
        Assertions.assertEquals(List.of("Updating pom.xml with 1 dependency removed"), updatePrinter.getLines());

        assertThat(Files.readString(pom))
                // the routes do not use kafka
                .doesNotContain("<artifactId>camel-kafka</artifactId>")
                // the routes use them
                .contains("<artifactId>camel-timer</artifactId>", "<artifactId>camel-yaml-dsl</artifactId>")
                // the core of the runtime, a test and a provided scope dependency, and the dependencyManagement are kept
                .contains("<artifactId>camel-core</artifactId>", "<artifactId>camel-main</artifactId>",
                        "<artifactId>camel-test-junit6</artifactId>", "<artifactId>camel-sql</artifactId>",
                        "<artifactId>camel-bom</artifactId>", "<artifactId>camel-jackson</artifactId>");
    }

    @Test
    void shouldScanOnlyTheGivenRouteFiles() throws Exception {
        // the route files given with the pom.xml are the routes, not the files of the project
        Path pom = createMavenProject(TIMER_LOG_ROUTE, """
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-main</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-yaml-dsl</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-arangodb</artifactId>
                        </dependency>
                """);
        Path routes = workingDir.toPath().resolve("src/main/resources/camel");
        Files.writeString(routes.resolve("other.camel.yaml"), ARANGODB_ROUTE);

        StringPrinter updatePrinter = new StringPrinter();
        int exit = runDependencyUpdate(updatePrinter, "--scan-routes", pom.toString(),
                routes.resolve("my.camel.yaml").toString());
        Assertions.assertEquals(0, exit, updatePrinter.getLines().toString());

        // other.camel.yaml, which uses arangodb, is not given
        assertThat(Files.readString(pom)).doesNotContain("camel-arangodb")
                .contains("<artifactId>camel-yaml-dsl</artifactId>");
    }

    @Test
    void shouldScanRoutesAddAfterTheLastCamelDependencyThatIsNotTestScope() throws Exception {
        Path pom = createMavenProject(ARANGODB_ROUTE, MAIN_DEPENDENCIES_WITH_TEST_SCOPE_LAST);

        StringPrinter updatePrinter = new StringPrinter();
        int exit = runDependencyUpdate(updatePrinter, "--scan-routes", pom.toString());
        Assertions.assertEquals(0, exit, updatePrinter.getLines().toString());

        assertAddedBeforeTheTestScopeDependency(Files.readString(pom));
    }

    @Test
    void shouldAddAfterTheLastCamelDependencyThatIsNotTestScope() throws Exception {
        Path pom = createMavenProject(ARANGODB_ROUTE, MAIN_DEPENDENCIES_WITH_TEST_SCOPE_LAST);

        StringPrinter updatePrinter = new StringPrinter();
        int exit = runDependencyUpdate(updatePrinter, pom.toString());
        Assertions.assertEquals(0, exit, updatePrinter.getLines().toString());

        assertAddedBeforeTheTestScopeDependency(Files.readString(pom));
    }

    @Test
    void shouldFailScanRoutesWhenTheMavenProjectHasNoSourceFiles() throws Exception {
        Path pom = workingDir.toPath().resolve("pom.xml");
        Files.writeString(pom, pom(MAIN_DEPENDENCIES_WITH_TEST_SCOPE_LAST));
        String before = Files.readString(pom);

        StringPrinter updatePrinter = new StringPrinter();
        int exit = runDependencyUpdate(updatePrinter, "--scan-routes", pom.toString());

        Assertions.assertEquals(CliExitCode.FILE_NOT_FOUND, exit, updatePrinter.getLines().toString());
        assertThat(updatePrinter.getOutput()).contains("No source files in src/main/java or src/main/resources");
        assertThat(pom).hasContent(before);
    }

    // ==================== JBang file tests (inline fixtures) ====================

    @Test
    void shouldPreserveNonCamelDepsInJBangFile() throws Exception {
        // create a Java file with mixed Camel and non-Camel //DEPS
        Path javaFile = createFile("MyRoute.java", """
                ///usr/bin/env jbang
                //DEPS org.apache.camel:camel-bom:4.13.0@pom
                //DEPS org.apache.camel:camel-kafka
                //DEPS com.google.guava:guava:33.0.0-jre
                //DEPS io.netty:netty-all:4.1.100.Final
                import org.apache.camel.builder.RouteBuilder;
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick").to("log:info");
                    }
                }
                """);

        // run scan-routes with just the Java file (no separate route files)
        StringPrinter p = new StringPrinter();
        DependencyUpdate command = new CamelJBangMain().withPrinter(p).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--scan-routes",
                "--dir=" + workingDir,
                javaFile.toAbsolutePath().toString());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit, p.getLines().toString());

        String content = Files.readString(javaFile);
        // non-Camel deps should be preserved
        assertThat(content).contains("//DEPS com.google.guava:guava:33.0.0-jre")
                .contains("//DEPS io.netty:netty-all:4.1.100.Final")
                // should have camel-bom (resolved fresh)
                .contains("//DEPS org.apache.camel:camel-bom:")
                // kafka should be removed (not used in the route definition)
                .doesNotContain("camel-kafka");
    }

    @Test
    void shouldScanRoutesIdempotentJBang() throws Exception {
        Path javaFile = createFile("MyRoute.java", """
                ///usr/bin/env jbang
                //DEPS com.google.guava:guava:33.0.0-jre
                import org.apache.camel.builder.RouteBuilder;
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick").to("log:info");
                    }
                }
                """);

        // run scan-routes twice
        for (int run = 0; run < 2; run++) {
            StringPrinter p = new StringPrinter();
            DependencyUpdate command = new CamelJBangMain().withPrinter(p).command(new DependencyUpdate());
            CommandLineTestHelper.parse(command,
                    "--scan-routes",
                    "--dir=" + workingDir,
                    javaFile.toAbsolutePath().toString());
            int exit = command.doCall();
            Assertions.assertEquals(0, exit, p.getLines().toString());
        }

        String content = Files.readString(javaFile);
        // should have exactly one camel-bom line
        long bomCount = content.lines().filter(l -> l.contains("camel-bom")).count();
        assertThat(bomCount).isEqualTo(1);
        // non-Camel deps should still be there
        assertThat(content).contains("//DEPS com.google.guava:guava:33.0.0-jre");
    }

    @Test
    void shouldUpdateMultipleJBangFiles() throws Exception {
        Path java1 = createFile("MyRoute1.java", """
                ///usr/bin/env jbang
                import org.apache.camel.builder.RouteBuilder;
                public class MyRoute1 extends RouteBuilder {
                    public void configure() {
                        from("timer:tick").to("log:info");
                    }
                }
                """);
        Path java2 = createFile("MyRoute2.java", """
                ///usr/bin/env jbang
                import org.apache.camel.builder.RouteBuilder;
                public class MyRoute2 extends RouteBuilder {
                    public void configure() {
                        from("timer:tick").to("log:info");
                    }
                }
                """);

        DependencyUpdate command = new CamelJBangMain().withPrinter(printer).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--dir=" + workingDir,
                java1.toAbsolutePath().toString(),
                java2.toAbsolutePath().toString());

        int exit = command.doCall();
        Assertions.assertEquals(0, exit, printer.getLines().toString());

        // both files should have //DEPS
        String content1 = Files.readString(java1);
        String content2 = Files.readString(java2);
        assertThat(content1).contains("//DEPS org.apache.camel:camel-bom:");
        assertThat(content2).contains("//DEPS org.apache.camel:camel-bom:");
    }

    @Test
    void shouldUpdateWhenOnlyTheTargetFilesAreGiven() throws Exception {
        Path java = createFile("MyRoute.java", """
                ///usr/bin/env jbang
                import org.apache.camel.builder.RouteBuilder;
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick").to("arangodb:myDb");
                    }
                }
                """);

        DependencyUpdate command = new CamelJBangMain().withPrinter(printer).command(new DependencyUpdate());
        CommandLineTestHelper.parse(command,
                "--dir=" + workingDir,
                java.toAbsolutePath().toString());

        int exit = command.doCall();
        Assertions.assertEquals(0, exit, printer.getLines().toString());

        assertThat(Files.readString(java)).contains("//DEPS org.apache.camel:camel-arangodb");
    }

    // ==================== Helpers ====================

    private static final String TIMER_LOG_ROUTE = """
            - route:
                from:
                  uri: timer:yaml
                  steps:
                    - log:
                        message: "${body}"
            """;

    private static final String ARANGODB_ROUTE = """
            - route:
                from:
                  uri: timer:arangodb
                  steps:
                    - to:
                        uri: arangodb
                        parameters:
                          database: demo
            """;

    private static final String MAIN_DEPENDENCIES_WITH_TEST_SCOPE_LAST = """
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-main</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-timer</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-yaml-dsl</artifactId>
                    </dependency>
                    <dependency>
                        <groupId>org.junit.jupiter</groupId>
                        <artifactId>junit-jupiter</artifactId>
                        <scope>test</scope>
                    </dependency>
                    <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-test-junit6</artifactId>
                        <scope>test</scope>
                    </dependency>
            """;

    private static void assertAddedBeforeTheTestScopeDependency(String pomContent) {
        int arangodb = pomContent.indexOf("<artifactId>camel-arangodb</artifactId>");
        int yamlDsl = pomContent.indexOf("<artifactId>camel-yaml-dsl</artifactId>");
        int testJunit = pomContent.indexOf("<artifactId>camel-test-junit6</artifactId>");
        assertThat(arangodb).as(pomContent).isPositive();
        // added after the last Camel dependency that is not test scope, not after camel-test-junit6
        assertThat(arangodb).as(pomContent).isGreaterThan(yamlDsl).isLessThan(testJunit);
        // the dependency is added once, and the test scope dependencies are kept
        assertThat(pomContent.indexOf("<artifactId>camel-arangodb</artifactId>", arangodb + 1)).isNegative();
        assertThat(pomContent).contains("<artifactId>junit-jupiter</artifactId>");
    }

    private int runDependencyUpdate(StringPrinter updatePrinter, String... args) throws Exception {
        DependencyUpdate command = new CamelJBangMain().withPrinter(updatePrinter).command(new DependencyUpdate());
        String[] all = new String[args.length + 2];
        all[0] = "--camel-version=4.13.0";
        all[1] = "--dir=" + workingDir;
        System.arraycopy(args, 0, all, 2, args.length);
        CommandLineTestHelper.parse(command, all);
        return command.doCall();
    }

    /**
     * A Camel Main Maven project with the route in src/main/resources/camel/my.camel.yaml, and a pom.xml with the
     * dependencies, and the Camel BOM and camel-jackson in its dependencyManagement.
     */
    private Path createMavenProject(String route, String dependencies) throws Exception {
        Path routeDir = workingDir.toPath().resolve("src/main/resources/camel");
        Files.createDirectories(routeDir);
        Files.writeString(routeDir.resolve("my.camel.yaml"), route);
        Path pom = workingDir.toPath().resolve("pom.xml");
        Files.writeString(pom, pom(dependencies));
        return pom;
    }

    private static String pom(String dependencies) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>examples</groupId>
                    <artifactId>route</artifactId>
                    <version>1.0.0</version>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>org.apache.camel</groupId>
                                <artifactId>camel-bom</artifactId>
                                <version>4.13.0</version>
                                <type>pom</type>
                                <scope>import</scope>
                            </dependency>
                            <dependency>
                                <groupId>org.apache.camel</groupId>
                                <artifactId>camel-jackson</artifactId>
                                <version>4.13.0</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                    <dependencies>
                """ + dependencies.stripIndent().indent(8) + """
                    </dependencies>
                </project>
                """;
    }

    /**
     * Adds camel-kafka to the dependencies of the project (the last {@code </dependencies>}: the first one closes the
     * dependencyManagement).
     */
    private static void addCamelKafkaToPom(Path pom) throws Exception {
        String pomContent = Files.readString(pom);
        int pos = pomContent.lastIndexOf("    </dependencies>");
        String kafkaDep = """
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>camel-kafka</artifactId>
                        </dependency>
                """;
        Files.writeString(pom, pomContent.substring(0, pos) + kafkaDep + pomContent.substring(pos));
        assertThat(Files.readString(pom)).contains("camel-kafka");
    }

    private void addArangodbToCamelFile() throws Exception {
        File camelFile = new File(workingDir, "src/main/resources/camel/my.camel.yaml");
        String content = Files.readString(camelFile.toPath());
        // the generated route ends with a canonical log step; swap it for an arangodb producer
        String log = """
                        - log:
                            message: "${body}"
                """;
        assertThat(content).contains(log);
        content = content.replace(log, """
                        - to:
                            uri: arangodb
                            parameters:
                              database: demo
                """);
        Files.writeString(camelFile.toPath(), content);
    }

    /**
     * Prepares a project from fixture files in src/test/resources/dependency-update. Faster than Init+Export since no
     * command invocation is needed.
     */
    private void prepareFixtureProject(RuntimeType rt) throws Exception {
        String pomResource = switch (rt) {
            case quarkus -> "dependency-update/quarkus-pom.xml";
            case springBoot -> "dependency-update/springboot-pom.xml";
            case main, jbang -> "dependency-update/main-pom.xml";
        };

        // copy pom.xml
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(pomResource)) {
            Files.copy(in, new File(workingDir, "pom.xml").toPath(), StandardCopyOption.REPLACE_EXISTING);
        }

        // copy route file
        Path routeDir = new File(workingDir, "src/main/resources/camel").toPath();
        Files.createDirectories(routeDir);
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("dependency-update/route.yaml")) {
            Files.copy(in, routeDir.resolve("my.camel.yaml"), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Path createFile(String name, String content) throws Exception {
        Path file = workingDir.toPath().resolve(name);
        Files.writeString(file, content);
        return file;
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

    // Export-based tests exclude main runtime: Export and DependencyUpdate use
    // different dependency discovery paths, causing false mismatches for main
    private static Stream<Arguments> exportRuntimeProvider() {
        Stream.Builder<Arguments> builder = Stream.builder();
        builder.add(Arguments.of(RuntimeType.quarkus));
        if (Runtime.version().feature() >= 21) {
            builder.add(Arguments.of(RuntimeType.springBoot));
        }
        return builder.build();
    }

}
