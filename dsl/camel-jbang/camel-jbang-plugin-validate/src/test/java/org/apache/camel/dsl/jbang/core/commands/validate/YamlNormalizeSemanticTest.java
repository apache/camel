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

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28472: <code>camel validate normalize</code> keeps the top-level semantic block of a YAML file, which is not
 * part of the route model that the normalized output is written from.
 */
// camel run empties its work directory (.camel-jbang) when it starts, so two normalizations must not run at the same time
@Isolated
class YamlNormalizeSemanticTest {

    private static final String SEMANTIC = """
            # the experts of the routes
            - semantic:
                evaluation:
                  injection:
                    expert: security
                    operation: injection
                    state: "${body}"
            """;

    private static final String ROUTE = """
            - route:
                id: guarded
                from:
                  uri: timer:guarded
                  steps:
                    - log:
                        message: "${body}"
            """;

    private static final String OTHER = """
            - route:
                id: other
                from:
                  uri: timer:other
                  steps:
                    - log:
                        message: "other"
            """;

    @TempDir
    Path dir;

    private StringPrinter printer;
    private Path guarded;
    private Path other;

    @BeforeEach
    void writeInputs() throws Exception {
        // the semantic block after the route, as declarations may come anywhere in the file
        guarded = Files.writeString(dir.resolve("guarded.yaml"), ROUTE + SEMANTIC);
        other = Files.writeString(dir.resolve("other.yaml"), OTHER);
    }

    private int normalize(String... args) throws Exception {
        printer = new StringPrinter();
        YamlNormalizeCommand cmd = new CamelJBangMain().withPrinter(printer).command(new YamlNormalizeCommand());
        CommandLineTestHelper.parse(cmd, args);
        cmd.stderr = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        return cmd.doCall();
    }

    @Test
    void theConsoleOutputKeepsTheSemanticBlock() throws Exception {
        assertThat(normalize(guarded.toString())).isZero();

        String yaml = printer.getOutput();
        assertThat(yaml).contains(SEMANTIC).contains("id: guarded");
        // once: the block is not also left in the route
        assertThat(yaml.indexOf("- semantic:")).isEqualTo(yaml.lastIndexOf("- semantic:"));
    }

    @Test
    void aDirectoryKeepsTheSemanticBlockInItsOwnFile() throws Exception {
        Path out = Files.createDirectory(dir.resolve("out"));
        assertThat(normalize("--output=" + out, guarded.toString(), other.toString())).isZero();

        assertThat(Files.readString(out.resolve("guarded.yaml"))).contains(SEMANTIC).contains("id: guarded");
        assertThat(Files.readString(out.resolve("other.yaml"))).contains("id: other").doesNotContain("semantic");
    }

    @Test
    void theMergedOutputKeepsTheSemanticBlock() throws Exception {
        Path out = dir.resolve("merged.yaml");
        assertThat(normalize("--output=" + out, guarded.toString(), other.toString())).isZero();

        String merged = Files.readString(out);
        assertThat(merged).contains(SEMANTIC).contains("id: guarded").contains("id: other");
    }

    @Test
    void theBlocksToKeep() {
        String yaml = """
                # routes
                - route:
                    id: a
                    from:
                      uri: timer:a
                      steps:
                        - log: "a"
                # the experts
                - semantic:
                    evaluation:
                      injection:
                        expert: security

                - semantic:
                    audit:
                      mode: log
                ---
                - route:
                    id: b
                """;
        assertThat(YamlNormalizeCommand.keptBlocks(yaml)).isEqualTo("""
                # the experts
                - semantic:
                    evaluation:
                      injection:
                        expert: security
                - semantic:
                    audit:
                      mode: log
                """);
        assertThat(YamlNormalizeCommand.keptBlocks(ROUTE)).isEmpty();
    }
}
