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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.EndpointPathCompletions.Suggestion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class EndpointPathCompletionsTest {

    private static CamelCatalog catalog;

    @TempDir
    Path dir;

    // a Kamelet catalog of its own version, so no other test sees it
    private final String version = "0.0.0-" + UUID.randomUUID();

    @BeforeAll
    static void loadCatalog() {
        catalog = new DefaultCamelCatalog();
    }

    @BeforeEach
    void kamelets() throws Exception {
        Map<String, KameletDefinitions.Definition> kamelets = new LinkedHashMap<>();
        kamelets.put("timer-source", kamelet("timer-source", "source", "Timer Source"));
        kamelets.put("log-sink", kamelet("log-sink", "sink", "Log Sink"));
        kamelets.put("insert-field-action", kamelet("insert-field-action", "action", "Insert Field Action"));
        KameletDefinitions.setTestCatalog(version, kamelets);
        Files.writeString(dir.resolve("application.properties"), "camel.jbang.kameletsVersion=" + version + "\n");
    }

    @AfterEach
    void noKamelets() {
        KameletDefinitions.setTestCatalog(version, null);
    }

    private static KameletDefinitions.Definition kamelet(String name, String type, String title) {
        return new KameletDefinitions.Definition(name, type, title, title + " description", "catalog", List.of());
    }

    private static List<String> names(List<Suggestion> suggestions) {
        return suggestions.stream().map(Suggestion::name).toList();
    }

    @Test
    void aConsumerKameletIsASource() {
        List<Suggestion> s = EndpointPathCompletions.of(catalog, "kamelet:", true, dir);
        assertThat(names(s)).containsExactly("timer-source");
        assertThat(s.get(0).kind()).isEqualTo("kamelet");
        assertThat(s.get(0).description()).isEqualTo("Timer Source");
        assertThat(s.get(0).then()).isEmpty();
    }

    @Test
    void aProducerKameletIsASinkOrAnAction() {
        assertThat(names(EndpointPathCompletions.of(catalog, "kamelet:lo", false, dir)))
                .containsExactly("insert-field-action", "log-sink");
    }

    @Test
    void theProjectsOwnKameletHidesTheOneOfTheCatalog() throws Exception {
        Files.writeString(dir.resolve("log-sink.kamelet.yaml"), """
                apiVersion: camel.apache.org/v1
                kind: Kamelet
                metadata:
                  name: log-sink
                  labels:
                    camel.apache.org/kamelet.type: sink
                spec:
                  definition:
                    title: My Own Log
                  template:
                    from:
                      uri: kamelet:source
                      steps:
                        - to: log:mine
                """);
        List<Suggestion> s = EndpointPathCompletions.of(catalog, "kamelet:", false, dir);
        assertThat(names(s)).containsExactly("insert-field-action", "log-sink");
        assertThat(s.get(1).description()).isEqualTo("My Own Log");
    }

    @Test
    void nothingAfterTheKameletName() {
        assertThat(EndpointPathCompletions.of(catalog, "kamelet:log-sink/", false, dir)).isEmpty();
        assertThat(EndpointPathCompletions.of(catalog, "kamelet:log-sink?", false, dir)).isEmpty();
    }

    @Test
    void theApiNamesOfAnApiComponentAndThenItsMethods() {
        List<Suggestion> apis = EndpointPathCompletions.of(catalog, "box:", false, dir);
        assertThat(names(apis)).contains("files", "folders", "users");
        assertThat(apis).allSatisfy(a -> {
            assertThat(a.kind()).isEqualTo("api");
            assertThat(a.then()).isEqualTo("/");
        });

        List<Suggestion> methods = EndpointPathCompletions.of(catalog, "box:files/get", false, dir);
        assertThat(names(methods)).contains("getFileInfo", "uploadFile");
        assertThat(methods).allSatisfy(m -> {
            assertThat(m.kind()).isEqualTo("method");
            assertThat(m.then()).isEmpty();
        });
        assertThat(names(EndpointPathCompletions.of(catalog, "box://files/", false, dir))).contains("getFileInfo");
    }

    @Test
    void anApiComponentWithASingleApiHasItsMethodsFirst() {
        // zendesk:methodName and olingo4:apiName/methodName with only the DEFAULT api
        assertThat(names(EndpointPathCompletions.of(catalog, "zendesk:", false, dir))).contains("getTicket");
        assertThat(names(EndpointPathCompletions.of(catalog, "olingo4:", false, dir))).contains("read", "create");
    }

    @Test
    void anUnknownApiHasNoMethods() {
        assertThat(EndpointPathCompletions.of(catalog, "box:nope/", false, dir)).isEmpty();
        assertThat(EndpointPathCompletions.of(catalog, "box:files/getFileInfo/", false, dir)).isEmpty();
    }

    @Test
    void otherComponentsHaveTheirOwnPath() {
        assertThat(EndpointPathCompletions.of(catalog, "timer:", true, dir)).isEmpty();
        assertThat(EndpointPathCompletions.of(catalog, "nope:", true, dir)).isEmpty();
        assertThat(EndpointPathCompletions.of(catalog, "box", false, dir)).isEmpty();
        assertThat(EndpointPathCompletions.of(catalog, "box:files/getFileInfo?", false, dir)).isEmpty();
    }

    @Test
    void thePrefixIsTheSegmentAtTheCursor() {
        assertThat(EndpointPathCompletions.prefix("kamelet:log")).isEqualTo("log");
        assertThat(EndpointPathCompletions.prefix("box:files/get")).isEqualTo("get");
        assertThat(EndpointPathCompletions.prefix("box:")).isEmpty();
    }
}
