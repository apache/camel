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
package org.apache.camel.dsl.jbang.core.commands.validate;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28974: <code>camel validate normalize</code> keeps the top-level blocks of a YAML file that the dump of the
 * routes does not have.
 */
// camel run empties its work directory (.camel-jbang) when it starts, so two normalizations must not run at the same time
@Isolated
class YamlNormalizeKeptBlocksTest {

    private static final String REST_CONFIGURATION = """
            # the settings of the rest services
            - restConfiguration:
                clientRequestValidation: true
                corsHeaders:
                  - key: Access-Control-Allow-Origin
                    value: "{{origin}}"
            """;

    private static final String SSL = """
            - sslContextParameters:
                id: mySsl
                keyStore: ks.p12
                keystorePassword: "{{secret}}"
            """;

    private static final String TRANSFORMERS = """
            - transformers:
                endpointTransformer:
                  uri: direct:x
                  fromType: a
                  toType: b
            """;

    private static final String VALIDATORS = """
            - validators:
                endpointValidator:
                  uri: direct:x
                  type: a
            """;

    private static final String TEMPLATED_ROUTE = """
            - templatedRoute:
                routeTemplateRef: tick
                routeId: my-tick
                parameters:
                  - name: name
                    value: my
            """;

    private static final String ROUTES = """
            - routeTemplate:
                id: tick
                parameters:
                  - name: name
                from:
                  uri: "timer:{{name}}"
                  steps:
                    - log: tick
            - route:
                id: hello
                from:
                  uri: timer:hello
                  steps:
                    - log:
                        message: hello
            """;

    @TempDir
    Path dir;

    private StringPrinter printer;

    private int normalize(String... args) throws Exception {
        printer = new StringPrinter();
        YamlNormalizeCommand cmd = new CamelJBangMain().withPrinter(printer).command(new YamlNormalizeCommand());
        CommandLineTestHelper.parse(cmd, args);
        cmd.stderr = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        return cmd.doCall();
    }

    @ParameterizedTest
    @ValueSource(strings = { REST_CONFIGURATION, SSL, TRANSFORMERS, VALIDATORS, TEMPLATED_ROUTE })
    void theBlockIsKept(String block) throws Exception {
        Path file = Files.writeString(dir.resolve("routes.yaml"), block + ROUTES);

        assertThat(normalize(file.toString())).isZero();

        // the entry once: the dump has the restConfiguration too (CAMEL-29012)
        String entry = block.lines().filter(l -> l.startsWith("- ")).findFirst().orElseThrow();
        assertThat(printer.getOutput()).containsOnlyOnce(block).containsOnlyOnce(entry)
                .containsOnlyOnce("id: hello").containsOnlyOnce("id: tick");
    }

    @Test
    void theBlocksAreKeptInTheOrderOfTheFile() throws Exception {
        Path file = Files.writeString(dir.resolve("routes.yaml"), REST_CONFIGURATION + ROUTES + TEMPLATED_ROUTE);

        assertThat(normalize(file.toString())).isZero();

        assertThat(printer.getOutput()).startsWith(REST_CONFIGURATION + TEMPLATED_ROUTE);
    }

    @Test
    void aFileWithOnlyKeptBlocks() throws Exception {
        Path rest = Files.writeString(dir.resolve("rest.yaml"), REST_CONFIGURATION);
        Path routes = Files.writeString(dir.resolve("routes.yaml"), ROUTES);

        assertThat(normalize(rest.toString())).isZero();
        assertThat(printer.getOutput().strip()).isEqualTo(REST_CONFIGURATION.strip());

        Path out = Files.createDirectory(dir.resolve("out"));
        assertThat(normalize("--output=" + out, rest.toString(), routes.toString())).isZero();
        assertThat(Files.readString(out.resolve("rest.yaml"))).isEqualTo(REST_CONFIGURATION);
        assertThat(Files.readString(out.resolve("routes.yaml"))).contains("id: hello").doesNotContain("restConfiguration");
    }

    /**
     * CAMEL-29012: the dump has the restConfiguration since CAMEL-28995, and the copy from the file is written instead.
     */
    @Test
    void theRestConfigurationOfTheDumpIsLeftOut() throws Exception {
        Path rest = Files.writeString(dir.resolve("rest.yaml"), REST_CONFIGURATION);
        Path routes = Files.writeString(dir.resolve("routes.yaml"), ROUTES);

        assertThat(normalize(rest.toString(), routes.toString())).isZero();
        assertThat(printer.getOutput()).startsWith(REST_CONFIGURATION).containsOnlyOnce("- restConfiguration:")
                .containsOnlyOnce("id: hello");
    }

    @Test
    void withoutBlocks() {
        String dump = """
                - restConfiguration:
                    clientRequestValidation: true
                - route:
                    id: hello
                - restConfiguration:
                    bindingMode: json
                - rest:
                    path: /api
                """;

        assertThat(YamlNormalizeCommand.withoutBlocks(dump, Set.of("restConfiguration"))).isEqualTo("""
                - route:
                    id: hello
                - rest:
                    path: /api
                """);
        assertThat(YamlNormalizeCommand.withoutBlocks(dump, Set.of("sslContextParameters"))).isEqualTo(dump);
        assertThat(YamlNormalizeCommand.withoutBlocks(null, Set.of("restConfiguration"))).isNull();
    }

    /**
     * The dump has the beans, also those that cannot be created here: a script is not run, and the class of a bean can
     * be one of the application.
     */
    @Test
    void beansThatCannotBeCreatedAreKept() throws Exception {
        String beans = """
                - beans:
                    - name: scripted
                      type: java.util.Map
                      scriptLanguage: groovy
                      script: resource:classpath:map/not-here.groovy
                    - name: custom
                      type: com.acme.NotHere
                      properties:
                        size: "5"
                    - name: built
                      builderClass: com.acme.NotHereBuilder
                """;
        Path file = Files.writeString(dir.resolve("routes.yaml"), beans + ROUTES);

        assertThat(normalize(file.toString())).isZero();

        assertThat(printer.getOutput()).containsOnlyOnce(beans).containsOnlyOnce("id: hello");
    }
}
