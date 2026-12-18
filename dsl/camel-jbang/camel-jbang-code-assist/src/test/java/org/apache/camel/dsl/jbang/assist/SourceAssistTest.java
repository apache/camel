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
package org.apache.camel.dsl.jbang.assist;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;

/**
 * The code assist of route files and properties without the Camel TUI: an editor gives the project, and asks for
 * completions and quick docs (CAMEL-28276).
 */
class SourceAssistTest {

    private static final List<String> YAML = List.of("""
            - route:
                from:
                  uri: "timer:tick"
                  steps:
                    - filter:
                        expression:
                          simple:
                            expression: "${header.foo} == 'bar'"
                        steps:
                          - setBody:
                              simple: "Hello ${body}"
            """.split("\\n"));

    @Test
    void aProjectOfNoGivenVersionUsesTheCatalogOfTheCli() {
        SourceAssist assist = new SourceAssist(AssistProject.of(null));
        assertThat(assist.getCatalog()).isNotNull();
        assertThat(assist.validationCatalog()).isSameAs(assist.getCatalog());
        // the components a from can consume from, and a to send to
        assertThat(assist.provideComponentNameCompletions("consumer")).extracting(CompletionItem::key)
                .contains("timer", "kafka").doesNotContain("log");
        assertThat(assist.provideComponentNameCompletions("producer")).extracting(CompletionItem::key)
                .contains("log", "kafka").doesNotContain("timer");
    }

    @Test
    void theQuickDocOfAUriInSingleQuotes() {
        // CAMEL-28477: the editor reads a uri as camel validate does, in single quotes too
        SourceAssist assist = new SourceAssist(AssistProject.of(null));
        List<String> lines = List.of("""
                - route:
                    from:
                      uri: 'timer:tick'
                      parameters:
                        period: 1000
                      steps:
                        - to: 'log:out'
                """.split("\\n"));
        assertThat(assist.provideEditQuickDoc(lines, 2)).extracting(DocEntry::text).singleElement(STRING)
                .startsWith("Timer");
        assertThat(assist.provideEditQuickDoc(lines, 4)).extracting(DocEntry::title).singleElement(STRING)
                .startsWith("period");
        assertThat(assist.provideEditQuickDoc(lines, 6)).extracting(DocEntry::text).singleElement(STRING)
                .startsWith("Log");
    }

    @Test
    void theQuickDocOfAYamlAndAJavaRoute() {
        SourceAssist assist = new SourceAssist(AssistProject.of(null));
        assertThat(assist.provideEditQuickDoc(YAML, 7)).extracting(DocEntry::text)
                .containsExactly("Simple predicate: ${header.foo} == 'bar'");
        assertThat(assist.provideEditQuickDoc(YAML, 10)).extracting(DocEntry::text)
                .containsExactly("Simple expression: Hello ${body}");
        List<String> java = List.of("""
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick")
                            .filter(simple("${header.foo} == 'bar'"))
                            .to("seda:out");
                    }
                }
                """.split("\\n"));
        assertThat(assist.provideRouteEditQuickDoc(Path.of("MyRoute.java"), java, 3))
                .extracting(DocEntry::text).contains("Simple predicate: ${header.foo} == 'bar'");
    }

    @Test
    void theSpringBootMetadataOfTheProject() {
        JsonObject port = new JsonObject();
        port.put("name", "server.port");
        port.put("type", "java.lang.Integer");
        port.put("description", "Server HTTP port.");
        SpringBootMetadata metadata = new SpringBootMetadata(Map.of("server.port", port), Map.of());
        SourceAssist assist = new SourceAssist(new AssistProject() {
            @Override
            public String camelVersion() {
                return null;
            }

            @Override
            public CamelCatalog catalog() {
                return null;
            }

            @Override
            public CompletableFuture<SpringBootMetadata> springBootMetadata() {
                return CompletableFuture.completedFuture(metadata);
            }
        });
        assertThat(assist.validateSpringBootPropertyLine("server.port=8080")).isNull();
        assertThat(assist.validateSpringBootPropertyLine("server.prot=8080"))
                .isEqualTo("Unknown Spring Boot property: server.prot");
        // Camel's own properties are not Spring Boot's to check
        assertThat(assist.validateSpringBootPropertyLine("camel.main.name=x")).isNull();
        assertThat(SpringBootMetadata.formatDoc(port)).isEqualTo("Server HTTP port. (Integer)");
    }

    @Test
    void theMetadataARunningApplicationAnswersWith() {
        JsonObject port = new JsonObject();
        port.put("name", "server.port");
        JsonObject response = new JsonObject();
        response.put("properties", new JsonArray(List.of(port, new JsonObject())));
        assertThat(SpringBootMetadata.parseProperties(response)).containsOnlyKeys("server.port");
        assertThat(SpringBootMetadata.parseProperties(null)).isEmpty();
        assertThat(SpringBootMetadata.parseProperties(new JsonObject())).isEmpty();
    }
}
