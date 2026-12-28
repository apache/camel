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

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The placeholders {@code #name} of an option in its value, which the value of the user configuration replaces.
 */
class CamelCommandPlaceholdersTest {

    private static final String REPO = "https://repo.example.com/maven2";

    @Test
    void theAliasIsReplacedAsAWholeName() {
        // #repo was replaced inside #repos, giving the value followed by s (CAMEL-28915)
        assertThat(CamelCommand.replacePlaceholders("#repos,https://other", List.of("repo", "repos"), REPO))
                .isEqualTo(REPO + ",https://other");
    }

    @Test
    void theNameIsReplaced() {
        assertThat(CamelCommand.replacePlaceholders("https://other,#repo", List.of("repo", "repos"), REPO))
                .isEqualTo("https://other," + REPO);
    }

    @Test
    void aLongerNameIsNotThePlaceholderOfTheOption() {
        assertThat(CamelCommand.replacePlaceholders("#repository", List.of("repo", "repos"), REPO))
                .isEqualTo("#repository");
        assertThat(CamelCommand.replacePlaceholders("#camel-version", List.of("camel"), "4.25.0"))
                .isEqualTo("#camel-version");
    }

    @Test
    void aValueWithDollarSignsIsKeptAsItIs() {
        assertThat(CamelCommand.replacePlaceholders("#repos", List.of("repo", "repos"), "https://a/$1"))
                .isEqualTo("https://a/$1");
    }
}
