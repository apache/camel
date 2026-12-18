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

import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;

import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.export.ExportRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The options of camel export are one aesh mixin, which camel export, camel dependency list and camel sbom share, with
 * the mixins of the Quarkus platform and the Maven resolver in it.
 */
class ExportOptionsTest extends CamelCommandBaseTestSupport {

    private static final String[] ARGS = {
            "--runtime=quarkus", "--dep=camel:kafka", "--gav=com.acme:hello:2.0", "--camel-version=4.11.0",
            "--quarkus-version=3.22.2", "--repos=https://repo.acme.com/maven2", "--profile=prod",
            "--build-property=foo=bar", "--quiet", "hello.camel.yaml" };

    @ParameterizedTest
    @ValueSource(strings = { "export", "dependency list", "sbom" })
    void commandsShareTheExportOptions(String name) {
        CommandAndOptions command = command(name);
        CommandLineTestHelper.parse(command.command(), ARGS);

        ExportOptions options = command.options();
        assertThat(options.runtime).isEqualTo(RuntimeType.quarkus);
        assertThat(options.dependencies).containsExactly("camel:kafka");
        assertThat(options.profile).isEqualTo("prod");
        assertThat(options.quiet).isTrue();
        // the mixins in the mixin
        assertThat(options.quarkusPlatform.quarkusVersion).isEqualTo("3.22.2");
        assertThat(options.mavenResolver.repos).isEqualTo("https://repo.acme.com/maven2");

        ExportRequest request = options.toRequest(command.files().apply(command.command()), Path.of("base"));
        assertThat(request.files).containsExactly("hello.camel.yaml");
        assertThat(request.baseDir).isEqualTo(Path.of("base"));
        assertThat(request.gav).isEqualTo("com.acme:hello:2.0");
        assertThat(request.camelVersion).isEqualTo("4.11.0");
        assertThat(request.buildProperties).containsExactly("foo=bar");
        assertThat(request.quarkusPlatform.quarkusVersion()).isEqualTo("3.22.2");
        assertThat(request.mavenResolver.repos()).isEqualTo("https://repo.acme.com/maven2");
    }

    @Test
    void exportRequestKnowsTheOptionsGivenOnTheCommandLine() {
        // so that the options given win over application.properties (CAMEL-28004)
        Export export = new CamelJBangMain().withPrinter(printer).command(new Export());
        CommandLineTestHelper.parse(export, ARGS);

        ExportRequest request = export.toRequest();
        assertThat(request.given("runtime")).isTrue();
        assertThat(request.given("gav")).isTrue();
        assertThat(request.given("camel-version")).isTrue();
        // an option with a default value that was not given
        assertThat(request.given("java-version")).isFalse();
        assertThat(request.javaVersion).isEqualTo("21");
    }

    private record CommandAndOptions(CamelCommand command, ExportOptions options, Function<CamelCommand, List<String>> files) {
    }

    private CommandAndOptions command(String name) {
        CamelJBangMain main = new CamelJBangMain().withPrinter(printer);
        return switch (name) {
            case "export" -> {
                Export export = main.command(new Export());
                yield new CommandAndOptions(export, export.exportOptions, c -> ((Export) c).files);
            }
            case "dependency list" -> {
                DependencyList list = main.command(new DependencyList());
                yield new CommandAndOptions(list, list.exportOptions, c -> ((DependencyList) c).files);
            }
            default -> {
                SBOMGenerator sbom = main.command(new SBOMGenerator());
                yield new CommandAndOptions(sbom, sbom.exportOptions, c -> ((SBOMGenerator) c).files);
            }
        };
    }
}
