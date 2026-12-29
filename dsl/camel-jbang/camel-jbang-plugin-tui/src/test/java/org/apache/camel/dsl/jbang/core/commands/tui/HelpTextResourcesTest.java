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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that every tab help page referenced from {@code getHelpText()} exists under {@code tui/help/} and looks like
 * a markdown document.
 */
class HelpTextResourcesTest {

    private static final List<String> HELP_PAGES = List.of(
            "beans",
            "browse",
            "catalog",
            "circuit-breaker",
            "classpath",
            "configuration",
            "consumers",
            "cve-audit",
            "data-source",
            "diagram",
            "endpoints",
            "errors",
            "event",
            "health",
            "heap-histogram",
            "history",
            "http",
            "inflight",
            "internal-tasks",
            "jfr",
            "kafka",
            "log",
            "maven-dependencies",
            "memory",
            "memory-leak",
            "metrics",
            "network",
            "overview",
            "producers",
            "route-controller",
            "routes",
            "secrets",
            "source",
            "spans",
            "sql-query",
            "sql-trace",
            "startup",
            "threads",
            "timeline",
            "transform",
            "transformers",
            "type-converters",
            "upgrade");

    @Test
    void allHelpPagesLoad() {
        for (String name : HELP_PAGES) {
            String text = DocHelper.loadHelpText(name);
            assertThat(text).as("help page " + name).isNotNull().startsWith("# ");
        }
    }

    @Test
    void missingHelpPageReturnsNull() {
        assertThat(DocHelper.loadHelpText("does-not-exist")).isNull();
    }
}
