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

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.quarkiverse.mcp.server.TextResourceContents;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TestInfraResourcesTest {

    private static final Path TEST_INFRA = Path.of("../../../test-infra");

    private final TestInfraResources resources;

    TestInfraResourcesTest() {
        resources = new TestInfraResources();
        resources.testInfraData = new TestInfraData();
    }

    // ---- Infra services catalog ----

    @Test
    void infraServicesReturnsValidJson() throws Exception {
        TextResourceContents contents = resources.infraServices();

        assertThat(contents.uri()).isEqualTo("camel://testing/infra-services");
        assertThat(contents.mimeType()).isEqualTo("application/json");

        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        assertThat(result.getInteger("totalServices")).isGreaterThan(0);
        assertThat(result.getInteger("totalSchemes")).isGreaterThan(0);

        JsonArray services = result.getCollection("services");
        assertThat(services).isNotEmpty();
    }

    @Test
    void infraServicesGroupsSchemesByService() throws Exception {
        TextResourceContents contents = resources.infraServices();
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        JsonArray services = result.getCollection("services");

        JsonObject artemis = services.stream()
                .map(s -> (JsonObject) s)
                .filter(s -> "ArtemisServiceFactory.createVMService()".equals(s.getString("creation")))
                .findFirst()
                .orElseThrow();

        JsonArray schemes = artemis.getCollection("schemes");
        assertThat(schemes).containsExactly("jms", "sjms", "sjms2");
    }

    @Test
    void infraServicesEntriesHaveRequiredFields() throws Exception {
        TextResourceContents contents = resources.infraServices();
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        JsonArray services = result.getCollection("services");

        for (Object obj : services) {
            JsonObject entry = (JsonObject) obj;
            assertThat(entry.getString("serviceClass")).isNotBlank();
            assertThat(entry.getString("creation")).isNotBlank();
            assertThat(entry.getString("artifactId")).isNotBlank();
            assertThat(entry.getString("package")).isNotBlank();
            JsonArray entrySchemes = entry.getCollection("schemes");
            assertThat(entrySchemes).isNotEmpty();
        }
    }

    @Test
    void infraServicesTotalSchemeMatchesMap() throws Exception {
        TextResourceContents contents = resources.infraServices();
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());

        TestInfraData data = new TestInfraData();
        assertThat(result.getInteger("totalSchemes")).isEqualTo(data.getTestInfraMap().size());
    }

    // ---- Infra service detail for known scheme ----

    @Test
    void detailReturnsKafkaService() throws Exception {
        TextResourceContents contents = resources.infraServiceDetail("kafka");

        assertThat(contents.uri()).isEqualTo("camel://testing/infra-service/kafka");
        assertThat(contents.mimeType()).isEqualTo("application/json");

        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        assertThat(result.getString("scheme")).isEqualTo("kafka");
        assertThat(result.getBoolean("found")).isTrue();
        assertThat(result.getString("serviceClass")).isEqualTo("KafkaService");
        assertThat(result.getString("factoryClass")).isEqualTo("KafkaServiceFactory");
        assertThat(result.getString("artifactId")).isEqualTo("camel-test-infra-kafka");
        assertThat(result.getString("package")).isNotBlank();
        assertThat(result.getString("usageSnippet")).contains("@RegisterExtension");
        assertThat(result.getString("usageSnippet")).contains("KafkaServiceFactory.createService()");
        assertThat(result.getString("mavenDependency")).contains("camel-test-infra-kafka");
    }

    @Test
    void detailReturnsArtemisForJmsScheme() throws Exception {
        TextResourceContents contents = resources.infraServiceDetail("jms");
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());

        assertThat(result.getBoolean("found")).isTrue();
        assertThat(result.getString("serviceClass")).isEqualTo("ArtemisService");
        assertThat(result.getString("artifactId")).isEqualTo("camel-test-infra-artemis");
    }

    // ---- Infra service detail not found ----

    @Test
    void detailReturnsNotFoundForUnknownScheme() throws Exception {
        TextResourceContents contents = resources.infraServiceDetail("nonexistent");

        assertThat(contents.uri()).isEqualTo("camel://testing/infra-service/nonexistent");

        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        assertThat(result.getString("scheme")).isEqualTo("nonexistent");
        assertThat(result.getBoolean("found")).isFalse();
        assertThat(result.getString("message")).contains("No test infrastructure service");
    }

    // ---- Deduplication ----

    @Test
    void infraServicesDeduplicatesServices() throws Exception {
        TextResourceContents contents = resources.infraServices();
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        JsonArray services = result.getCollection("services");

        // one type can serve several schemes in different ways (AWSService), but each way is listed once
        List<String> creations = services.stream()
                .map(s -> ((JsonObject) s).getString("artifactId") + " " + ((JsonObject) s).getString("creation"))
                .toList();
        assertThat(creations).doesNotHaveDuplicates();
    }

    // ---- The table against the catalog and the sources of test-infra ----

    @Test
    void schemesAreInTheCatalog() {
        assertThat(new DefaultCamelCatalog().findComponentNames())
                .containsAll(new TestInfraData().getSupportedSchemes());
    }

    // a snippet with a type or method that is not in the artifact does not compile
    @Test
    void servicesExistInTheirArtifact() throws Exception {
        for (TestInfraData.TestInfraInfo info : new TestInfraData().getUniqueServices()) {
            String what = "TestInfraData: " + info.creation() + " with " + info.artifactId();
            Set<String> artifacts = withDependencies(info.artifactId());
            for (String type : info.imports()) {
                assertThat(source(type, artifacts)).as(what + " needs " + type).isNotNull();
            }

            if (info.factoryType() == null) {
                Matcher constructor = Pattern.compile("new (\\w+)\\(\\)").matcher(info.creation());
                assertThat(constructor.matches()).as(what).isTrue();
                String type = info.imports().stream().filter(t -> t.endsWith("." + constructor.group(1))).findFirst()
                        .orElseThrow();
                assertThat(Files.readString(source(type, artifacts))).as(what)
                        .contains("public " + constructor.group(1) + "()")
                        .containsPattern("(implements|extends) [^{]*\\b" + info.serviceClass() + "\\b");
                continue;
            }

            Matcher call = Pattern.compile("(\\w+)\\.(\\w+)\\((\\)?).*", Pattern.DOTALL).matcher(info.creation());
            assertThat(call.matches()).as(what).isTrue();
            assertThat(call.group(1)).isEqualTo(info.factoryClass());
            Matcher method = Pattern
                    .compile("public static (?:synchronized )?([\\w<>]+) " + call.group(2)
                             + (!call.group(3).isEmpty() ? "\\(\\)" : "\\(\\s*\\w"))
                    .matcher(Files.readString(source(info.factoryType(), artifacts)));
            assertThat(method.find()).as(what).isTrue();
            // the FTP factory returns subtypes of the service, and a builder has the service as its type argument
            assertThat(method.group(1)).as(what)
                    .matches(".*\\b" + info.serviceClass() + "\\b.*|Ftps?EmbeddedService");
        }
    }

    // camel infra run lists its services in the catalog: a new one needs a scheme here, or a place in this list
    @Test
    void servicesOfTheCatalogAreMapped() throws Exception {
        List<String> withoutComponent = List.of(
                "camel-test-infra-ibmmq", "camel-test-infra-jaeger", "camel-test-infra-microprofile-lra",
                "camel-test-infra-observability", "camel-test-infra-wolf-defender");
        Set<String> known = new TreeSet<>(withoutComponent);
        new TestInfraData().getUniqueServices().forEach(i -> known.add(i.artifactId()));

        JsonArray metadata;
        try (InputStream is = DefaultCamelCatalog.class.getResourceAsStream("test-infra/metadata.json")) {
            metadata = (JsonArray) Jsoner.deserialize(new String(is.readAllBytes(), StandardCharsets.UTF_8));
        }
        assertThat(metadata).isNotEmpty();
        assertThat(metadata).extracting(m -> ((JsonObject) m).getString("artifactId"))
                .as("add the scheme of a new service to TestInfraData").isSubsetOf(known);
    }

    @Test
    void schemesGetTheServerOfTheirProtocol() throws Exception {
        assertThat(snippet("ftp")).contains("FtpServiceFactory.createEmbeddedService()");
        assertThat(snippet("sftp")).contains("new SftpEmbeddedService()");
        assertThat(snippet("ftps")).contains("createSecureEmbeddedService(");
        assertThat(snippet("amqp")).contains("createAMQPService()");
        // the embedded Artemis broker has no module for MQTT and OpenWire
        assertThat(snippet("paho")).contains("MosquittoServiceFactory");
        assertThat(snippet("activemq")).contains("new ArtemisContainer()");
    }

    @Test
    void detailHasTheImportsOfTheSnippet() throws Exception {
        JsonObject sftp = detail("sftp");
        assertThat(sftp.<JsonArray> getCollection("imports")).containsExactly(
                "org.apache.camel.test.infra.ftp.services.FtpService",
                "org.apache.camel.test.infra.ftp.services.embedded.SftpEmbeddedService");
        assertThat(sftp.getString("creation")).isEqualTo("new SftpEmbeddedService()");
        assertThat(sftp).doesNotContainKey("factoryClass");
        // the service and its factory are in different packages
        assertThat(detail("aws2-s3").<JsonArray> getCollection("imports")).containsExactly(
                "org.apache.camel.test.infra.aws.common.services.AWSService",
                "org.apache.camel.test.infra.aws2.services.AWSServiceFactory");
    }

    private String snippet(String scheme) throws Exception {
        return detail(scheme).getString("usageSnippet");
    }

    private JsonObject detail(String scheme) throws Exception {
        return (JsonObject) Jsoner.deserialize(resources.infraServiceDetail(scheme).text());
    }

    private static Set<String> withDependencies(String artifactId) throws Exception {
        Set<String> answer = new TreeSet<>();
        Deque<String> todo = new ArrayDeque<>(List.of(artifactId));
        while (!todo.isEmpty()) {
            String artifact = todo.pop();
            Path pom = TEST_INFRA.resolve(artifact).resolve("pom.xml");
            if (Files.exists(pom) && answer.add(artifact)) {
                todo.addAll(DependencyResourcesTest.compileDependencies(pom));
            }
        }
        return answer;
    }

    private static Path source(String type, Set<String> artifacts) {
        String file = "src/main/java/" + type.replace('.', '/') + ".java";
        return artifacts.stream().map(a -> TEST_INFRA.resolve(a).resolve(file)).filter(Files::exists).findFirst()
                .orElse(null);
    }
}
