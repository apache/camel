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

import org.apache.camel.dsl.jbang.core.commands.catalog.CatalogRecipe;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests for the non-interactive {@code camel catalog recipe} command. */
class CatalogRecipeTest extends CamelCommandBaseTestSupport {

    @Test
    void listsRecipesAsMarkdownByDefault() throws Exception {
        assertThat(command().doCall()).isEqualTo(CliExitCode.OK);
        assertThat(printer.getStdout()).contains("# Pattern recipes", "idempotent-consumer", "Idempotent Consumer");
    }

    @Test
    void searchesRecipesAndRendersSingleMatch() throws Exception {
        CatalogRecipe command = command();
        command.query = java.util.List.of("Idempotent Consumer");
        assertThat(command.doCall()).isEqualTo(CliExitCode.OK);
        assertThat(printer.getStdout()).contains("# Idempotent Consumer", "Recommended options", "```yaml");
    }

    @Test
    void displaysOneRecipeById() throws Exception {
        assertThat(command("--id=idempotent-consumer").doCall()).isEqualTo(CliExitCode.OK);
        assertThat(printer.getStdout()).contains("# Idempotent Consumer", "Transport variants", "Kafka");
    }

    @Test
    void writesMarkdownToAnMdFile(@TempDir Path dir) throws Exception {
        Path output = dir.resolve("idempotent-consumer.md");
        assertThat(command("--id=idempotent-consumer", "--output=" + output).doCall()).isEqualTo(CliExitCode.OK);
        assertThat(Files.readString(output)).contains("# Idempotent Consumer", "```yaml");
        assertThat(printer.getStdout()).contains("Wrote " + output.toAbsolutePath().normalize());
    }

    @Test
    void returnsStructuredJsonOnRequest() throws Exception {
        assertThat(command("--id=idempotent-consumer", "--format=json").doCall()).isEqualTo(CliExitCode.OK);
        assertThat(printer.getStdout()).contains("idempotent-consumer", "exampleRoute", "transportVariants");
    }

    @Test
    void inheritedCatalogJsonOptionProducesStructuredJson() throws Exception {
        assertThat(command("--id=idempotent-consumer", "--json").doCall()).isEqualTo(CliExitCode.OK);
        assertThat(printer.getStdout()).contains("idempotent-consumer", "exampleRoute", "transportVariants");
    }

    @Test
    void unknownRecipeIdReturnsNotFound() throws Exception {
        assertThat(command("--id=does-not-exist").doCall()).isEqualTo(CliExitCode.NOT_FOUND);
        assertThat(printer.getStderr()).contains("No pattern recipe has ID 'does-not-exist'");
    }

    @Test
    void invalidFormatIsAUsageError() throws Exception {
        assertThatThrownBy(() -> command("--format=text").doCall())
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.USAGE))
                .hasMessage("--format must be markdown or json, was: text");
    }

    @Test
    void idAndQueryCannotBeCombined() throws Exception {
        assertThatThrownBy(() -> command("kafka", "--id=idempotent-consumer").doCall())
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.USAGE))
                .hasMessage("Pass either --id or a search query, not both");
    }

    private CatalogRecipe command(String... args) {
        CatalogRecipe command = new CamelJBangMain().withPrinter(printer).command(new CatalogRecipe());
        CommandLineTestHelper.parse(command, args);
        return command;
    }
}
