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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.w3c.dom.NodeList;

import io.quarkiverse.mcp.server.TextResourceContents;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DependencyResourcesTest {

    private final DependencyResources resources;

    DependencyResourcesTest() {
        resources = new DependencyResources();
        resources.dependencyData = new DependencyData();
    }

    // ---- Core transitive artifacts ----

    @Test
    void coreTransitiveArtifactsReturnsValidJson() throws Exception {
        TextResourceContents contents = resources.coreTransitiveArtifacts();

        assertThat(contents.uri()).isEqualTo("camel://dependency/core-transitive-artifacts");
        assertThat(contents.mimeType()).isEqualTo("application/json");

        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        assertThat(result.getInteger("totalCount")).isGreaterThan(0);

        JsonArray artifacts = result.getCollection("artifacts");
        assertThat(artifacts).isNotEmpty();
    }

    @Test
    void coreTransitiveArtifactsContainsKnownEntries() throws Exception {
        TextResourceContents contents = resources.coreTransitiveArtifacts();
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        JsonArray artifacts = result.getCollection("artifacts");

        assertThat(artifacts).contains("camel-core", "camel-direct", "camel-log",
                "camel-seda", "camel-timer", "camel-api", "camel-support");
    }

    @Test
    void coreTransitiveArtifactsAreSorted() throws Exception {
        TextResourceContents contents = resources.coreTransitiveArtifacts();
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        JsonArray artifacts = result.getCollection("artifacts");

        for (int i = 1; i < artifacts.size(); i++) {
            String prev = (String) artifacts.get(i - 1);
            String curr = (String) artifacts.get(i);
            assertThat(prev.compareTo(curr))
                    .as("Expected sorted order: '%s' should come before '%s'", prev, curr)
                    .isLessThanOrEqualTo(0);
        }
    }

    @Test
    void coreTransitiveArtifactsCountMatchesData() throws Exception {
        TextResourceContents contents = resources.coreTransitiveArtifacts();
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());

        DependencyData data = new DependencyData();
        assertThat(result.getInteger("totalCount")).isEqualTo(data.getCoreTransitiveArtifacts().size());
    }

    // the list is what a project gets with camel-core, so it follows the poms
    @Test
    void coreTransitiveArtifactsAreTheDependenciesOfCamelCore() throws Exception {
        Map<String, Path> poms = new HashMap<>();
        for (String dir : List.of("core", "components", "tooling")) {
            try (Stream<Path> modules = Files.list(Path.of("../../..", dir))) {
                modules.map(m -> m.resolve("pom.xml")).filter(Files::exists)
                        .forEach(p -> poms.put(p.getParent().getFileName().toString(), p));
            }
        }

        Set<String> expected = new TreeSet<>();
        Deque<String> todo = new ArrayDeque<>(List.of("camel-core"));
        while (!todo.isEmpty()) {
            String artifact = todo.pop();
            if (expected.add(artifact)) {
                assertThat(poms).containsKey(artifact);
                todo.addAll(compileDependencies(poms.get(artifact)));
            }
        }

        assertThat(new DependencyData().getCoreTransitiveArtifacts())
                .as("the list in DependencyData follows the poms").containsExactlyInAnyOrderElementsOf(expected);
    }

    /** The Camel dependencies written in the pom itself: these poms have no inherited, managed or profile ones. */
    static List<String> compileDependencies(Path pom) throws Exception {
        NodeList nodes = (NodeList) XPathFactory.newInstance().newXPath().evaluate(
                "/project/dependencies/dependency[groupId='org.apache.camel' or groupId='${project.groupId}']"
                                                                                   + "[not(scope) or scope='compile' or scope='runtime']"
                                                                                   + "[not(optional='true')][not(type='test-jar')]/artifactId",
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.toFile()), XPathConstants.NODESET);
        List<String> answer = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            answer.add(nodes.item(i).getTextContent().trim());
        }
        return answer;
    }

    // ---- BOM template for known runtimes ----

    @Test
    void bomTemplateReturnsMainRuntime() throws Exception {
        TextResourceContents contents = resources.bomTemplate("main");

        assertThat(contents.uri()).isEqualTo("camel://dependency/bom-template/main");
        assertThat(contents.mimeType()).isEqualTo("application/json");

        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        assertThat(result.getString("runtime")).isEqualTo("main");
        assertThat(result.getBoolean("found")).isTrue();
        assertThat(result.getString("groupId")).isEqualTo("org.apache.camel");
        assertThat(result.getString("artifactId")).isEqualTo("camel-bom");
        assertThat(result.getString("snippet")).contains("<dependencyManagement>");
        assertThat(result.getString("snippet")).contains("camel-bom");
    }

    @Test
    void bomTemplateReturnsSpringBootRuntime() throws Exception {
        TextResourceContents contents = resources.bomTemplate("spring-boot");
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());

        assertThat(result.getBoolean("found")).isTrue();
        assertThat(result.getString("groupId")).isEqualTo("org.apache.camel.springboot");
        assertThat(result.getString("artifactId")).isEqualTo("camel-spring-boot-bom");
        assertThat(result.getString("snippet")).contains("camel-spring-boot-bom");
    }

    @Test
    void bomTemplateReturnsQuarkusRuntime() throws Exception {
        TextResourceContents contents = resources.bomTemplate("quarkus");
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());

        assertThat(result.getBoolean("found")).isTrue();
        assertThat(result.getString("groupId")).isEqualTo("org.apache.camel.quarkus");
        assertThat(result.getString("artifactId")).isEqualTo("camel-quarkus-bom");
        assertThat(result.getString("snippet")).contains("camel-quarkus-bom");
    }

    // ---- BOM template not found ----

    @Test
    void bomTemplateReturnsNotFoundForUnknownRuntime() throws Exception {
        TextResourceContents contents = resources.bomTemplate("unknown");

        assertThat(contents.uri()).isEqualTo("camel://dependency/bom-template/unknown");

        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        assertThat(result.getString("runtime")).isEqualTo("unknown");
        assertThat(result.getBoolean("found")).isFalse();
        assertThat(result.getString("message")).contains("Unknown runtime");

        JsonArray available = result.getCollection("availableRuntimes");
        assertThat(available).contains("main", "spring-boot", "quarkus");
    }
}
