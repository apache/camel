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

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * camel transform route: a route in another DSL, printed or written to a file or directory.
 */
class TransformRouteTest extends CamelCommandBaseTestSupport {

    @BeforeEach
    @Override
    public void setup() throws Exception {
        super.setup();
        useTestWorkDir();
    }

    private static final String YAML = """
            - route:
                id: hello
                from:
                  uri: timer:tick
                  steps:
                    - log: Hello Camel
            """;

    private static final String JAVA = """
            import org.apache.camel.builder.RouteBuilder;

            public class Hello extends RouteBuilder {
                @Override
                public void configure() throws Exception {
                    from("timer:tick").routeId("hello")
                        .log("Hello Camel");
                }
            }
            """;

    @TempDir
    Path dir;

    @Test
    void javaToYamlWithoutCompiling() throws Exception {
        Path java = Files.writeString(dir.resolve("Hello.java"), JAVA);

        assertThat(command(List.of(java.toString())).doCall()).isZero();

        assertThat(printer.getOutput()).contains("- route:", "id: hello", "uri: timer", "Hello Camel")
                .doesNotContain("Transformed:");
    }

    @Test
    void yamlToJava() throws Exception {
        Path yaml = Files.writeString(dir.resolve("hello.camel.yaml"), YAML);

        assertThat(command(List.of(yaml.toString()), "--format=java").doCall()).isZero();

        assertThat(printer.getOutput()).contains("extends RouteBuilder", "from(\"timer:tick\")", "Hello Camel");
    }

    @Test
    void beansThatCannotBeCreatedAreKept() throws Exception {
        // CAMEL-28974: the script of a bean is not run, and the class of a bean can be one of the application
        Path yaml = Files.writeString(dir.resolve("beans.camel.yaml"), """
                - beans:
                    - name: scripted
                      type: java.util.Map
                      scriptLanguage: groovy
                      script: "[a: 1]"
                    - name: custom
                      type: com.acme.NotHere
                """ + YAML);
        Path xml = dir.resolve("beans.camel.xml");

        assertThat(command(List.of(yaml.toString()), "--format=xml", "--output=" + xml).doCall()).isZero();
        assertThat(Files.readString(xml)).contains("name=\"scripted\"", "scriptLanguage=\"groovy\"", "[a: 1]",
                "type=\"com.acme.NotHere\"", "Hello Camel");

        assertThat(command(List.of(xml.toString())).doCall()).isZero();
        assertThat(printer.getOutput()).contains("name: scripted", "scriptLanguage: groovy", "[a: 1]",
                "type: com.acme.NotHere", "Hello Camel");
    }

    @Test
    void everythingBesideTheRoutesIsKept() throws Exception {
        // CAMEL-28995: these were left out without a warning
        Path yaml = Files.writeString(dir.resolve("api.camel.yaml"), """
                - restConfiguration:
                    component: platform-http
                    port: "{{api.port}}"
                    bindingMode: json
                    inlineRoutes: true
                    apiProperty:
                      - key: api.title
                        value: Hello API
                    corsHeaders:
                      - key: Access-Control-Allow-Origin
                        value: "*"
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: direct:dead
                - routeTemplate:
                    id: tick
                    parameters:
                      - name: name
                    from:
                      uri: "timer:{{name}}"
                      steps:
                        - log: tick
                - rest:
                    path: /api
                    get:
                      - path: /hello
                        to: direct:hello
                - route:
                    id: hello
                    from:
                      uri: direct:hello
                      steps:
                        - log: Hello Camel
                    """);
        Path xml = dir.resolve("api.camel.xml");

        assertThat(command(List.of(yaml.toString()), "--format=xml", "--output=" + xml).doCall()).isZero();
        assertThat(Files.readString(xml)).containsSubsequence(
                "<restConfiguration component=\"platform-http\" port=\"{{api.port}}\" bindingMode=\"json\">",
                "<apiProperty key=\"api.title\" value=\"Hello API\"/>",
                "<corsHeaders key=\"Access-Control-Allow-Origin\" value=\"*\"/>",
                "<rest path=\"/api\">",
                "<routeTemplate id=\"tick\">", "deadLetterUri=\"direct:dead\"",
                "<route id=\"hello\">", "deadLetterUri=\"direct:dead\"");

        assertThat(command(List.of(xml.toString())).doCall()).isZero();
        assertThat(printer.getOutput()).containsSubsequence("- restConfiguration:", "port: \"{{api.port}}\"", "apiProperty:",
                "corsHeaders:", "- rest:", "- routeTemplate:", "deadLetterUri: direct:dead", "- route:", "id: hello",
                "deadLetterUri: direct:dead");
        assertThat(printer.getStderr()).isEmpty();
    }

    @Test
    void whatIsNotKeptIsSaid() throws Exception {
        Path yaml = Files.writeString(dir.resolve("ssl.camel.yaml"), """
                - sslContextParameters:
                    id: mySsl
                    keyStore: ks.p12
                    keystorePassword: "{{secret}}"
                """ + YAML);

        assertThat(command(List.of(yaml.toString()), "--format=xml").doCall()).isZero();

        assertThat(printer.getOutput() + printer.getStderr()).contains("Hello Camel",
                "Not carried over from ssl.camel.yaml, add it yourself: sslContextParameters");
    }

    @Test
    void aKameletIsNotTransformed() throws Exception {
        Path yaml = Files.writeString(dir.resolve("hello.camel.yaml"), YAML);
        Path kamelet = Files.writeString(dir.resolve("my-sink.kamelet.yaml"), """
                apiVersion: camel.apache.org/v1
                kind: Kamelet
                metadata:
                  name: my-sink
                spec:
                  template:
                    from:
                      uri: kamelet:source
                      steps:
                        - log: sink
                """);

        assertThat(command(List.of(yaml.toString(), kamelet.toString()), "--format=xml").doCall()).isZero();

        assertThat(printer.getOutput() + printer.getStderr()).contains("Hello Camel", "Not transformed", "my-sink.kamelet.yaml")
                .doesNotContain("<routeTemplate");
    }

    @Test
    void yamlToAJavaFileNamesTheClassAfterTheFile() throws Exception {
        // CAMEL-26931: --output=Out.java got a class named after the route file, which does not compile
        Path yaml = Files.writeString(dir.resolve("hello.camel.yaml"), YAML);
        Path out = dir.resolve("Out.java");

        assertThat(command(List.of(yaml.toString()), "--format=java", "--output=" + out).doCall()).isZero();

        assertThat(Files.readString(out)).contains("public class Out extends RouteBuilder");
    }

    @Test
    void aJavaFileWhoseNameIsNoClassNameKeepsTheClassName() throws Exception {
        // a qualified name, such as My.Route, would give class My.Route, which does not compile
        Path yaml = Files.writeString(dir.resolve("hello.camel.yaml"), YAML);
        Path out = dir.resolve("My.Route.java");

        assertThat(command(List.of(yaml.toString()), "--format=java", "--output=" + out).doCall()).isZero();

        assertThat(Files.readString(out)).contains("extends RouteBuilder").doesNotContain("class My.Route");
    }

    @Test
    void yamlToJavaFilesInADirectory() throws Exception {
        Path one = Files.writeString(dir.resolve("hello.camel.yaml"), YAML);
        Path two = Files.writeString(dir.resolve("bye.camel.yaml"), YAML.replace("hello", "bye"));
        Path out = dir.resolve("java");

        assertThat(command(List.of(one.toString(), two.toString()), "--format=java", "--output=" + out).doCall()).isZero();

        try (var files = Files.list(out)) {
            assertThat(files.map(f -> f.getFileName().toString()).toList()).hasSize(2).allMatch(n -> n.endsWith(".java"));
        }
        // CAMEL-20858: it said nothing about the files it wrote
        assertThat(printer.getOutput()).containsSubsequence(
                "Transformed: " + one + " -> " + out.resolve("Hello.java"),
                "Transformed: " + two + " -> " + out.resolve("Bye.java"));
    }

    @Test
    void javaToXmlFile() throws Exception {
        Path java = Files.writeString(dir.resolve("Hello.java"), JAVA);
        Path out = dir.resolve("hello.xml");

        assertThat(command(List.of(java.toString()), "--format=xml", "--output=" + out).doCall()).isZero();

        assertThat(Files.readString(out)).contains("<route", "id=\"hello\"", "timer:tick");
        // CAMEL-20858: it said nothing about the file it wrote
        assertThat(printer.getOutput()).isEqualToIgnoringNewLines("Transformed: " + java + " -> " + out);
    }

    @Test
    void anOutputFileThatIsThereIsOverwritten() throws Exception {
        Path java = Files.writeString(dir.resolve("Hello.java"), JAVA);
        Path out = Files.writeString(dir.resolve("hello.yaml"), "old");

        assertThat(command(List.of(java.toString()), "--format=yaml", "--output=" + out).doCall()).isZero();

        assertThat(Files.readString(out)).contains("- route:").doesNotContain("old");
        assertThat(printer.getOutput()).isEqualToIgnoringNewLines("Transformed: " + java + " -> " + out + " (overwritten)");
    }

    @Test
    void routesThatRunToTransformThemAreWrittenToADirectoryAgain() throws Exception {
        // the YAML routes run to transform them, and the route dumper of that run writes the file
        Path yaml = Files.writeString(dir.resolve("hello.camel.yaml"), YAML);
        Path out = dir.resolve("xml");
        Path written = out.resolve("hello.camel.xml");

        assertThat(command(List.of(yaml.toString()), "--format=xml", "--output=" + out).doCall()).isZero();

        assertThat(Files.readString(written)).contains("<route", "id=\"hello\"");
        assertThat(printer.getOutput()).isEqualToIgnoringNewLines("Transformed: " + yaml + " -> " + written);

        // a file of the directory that is not written is not named
        Path notes = Files.writeString(out.resolve("notes.txt"), "mine");
        Files.setLastModifiedTime(notes, FileTime.from(Instant.now().minus(1, ChronoUnit.HOURS)));
        printer = new StringPrinter();

        // a directory with files failed with DirectoryNotEmptyException and the stack trace
        assertThat(command(List.of(yaml.toString()), "--format=xml", "--output=" + out).doCall()).isZero();

        assertThat(Files.readString(written)).contains("<route", "id=\"hello\"");
        assertThat(Files.readString(notes)).isEqualTo("mine");
        assertThat(printer.getOutput())
                .isEqualToIgnoringNewLines("Transformed: " + yaml + " -> " + written + " (overwritten)");
    }

    @Test
    void unknownFormatIsAUsageError() throws Exception {
        Path yaml = Files.writeString(dir.resolve("hello.camel.yaml"), YAML);

        TransformRoute command = command(List.of(yaml.toString()), "--format=json");

        assertThatThrownBy(command::doCall)
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.USAGE))
                .hasMessage("--format must be xml, yaml or java, was: json");
    }

    @ParameterizedTest
    @ValueSource(strings = { "--format=java", "--format=xml", "--format=yaml" })
    void aFileThatDoesNotExistIsNotFound(String format) {
        // for xml and yaml it exited 1 without saying which file (CAMEL-26931)
        String file = dir.resolve("nope.camel.yaml").toString();
        TransformRoute command = command(List.of(file), format);

        assertThatThrownBy(command::doCall)
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.FILE_NOT_FOUND))
                .hasMessage("File does not exist: " + file);
    }

    @Test
    void anInvalidRouteIsAFailure() throws Exception {
        Path yaml = Files.writeString(dir.resolve("bad.camel.yaml"), "- route:\n    from:\n      steps: []\n");

        TransformRoute command = command(List.of(yaml.toString()), "--format=xml");

        // the route is wrong, not the CLI (which exited with 70 and the stack trace)
        assertThatThrownBy(command::doCall)
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.FAILURE))
                .hasMessageStartingWith("Cannot transform the routes: ")
                .hasMessageContaining("bad.camel.yaml");
    }

    @Test
    void anInvalidRouteToJavaIsAFailure() throws Exception {
        Path yaml = Files.writeString(dir.resolve("bad.camel.yaml"), "- route:\n    from:\n      steps: []\n");

        assertThat(command(List.of(yaml.toString()), "--format=java").doCall()).isEqualTo(CliExitCode.FAILURE);

        assertThat(printer.getStderr()).isNotEmpty();
    }

    private TransformRoute command(List<String> files, String... args) {
        TransformRoute command = new CamelJBangMain().withPrinter(printer).command(new TransformRoute());
        CommandLineTestHelper.parse(command, args);
        command.files = Arrays.asList(files.toArray(String[]::new));
        return command;
    }
}
