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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Citrus test examples: each test passes the check of camel_validate_source, as does the route it tests, and the
 * pages, samples and the pointer of the check that hand them out (CAMEL-27523). Each was run once for real with camel
 * test run; the containers of the kafka and sql examples need Docker, which a unit test does not have.
 */
class CitrusTestExamplesTest {

    @TempDir
    Path dir;

    private static JsonObject call(String tool, Map<String, String> args) throws Exception {
        Object answer = ToolRegistry.execute(tool, new ToolContext(), new HashMap<>(args));
        return answer instanceof JsonObject o ? o : (JsonObject) Jsoner.deserialize(String.valueOf(answer));
    }

    private Path write(CitrusTestExamples.Example e) throws Exception {
        Path project = dir.resolve(e.kind());
        for (Map.Entry<String, String> f : CitrusTestExamples.files(e).entrySet()) {
            Path target = project.resolve(f.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, f.getValue());
        }
        return project;
    }

    @ParameterizedTest
    @ValueSource(strings = { "http-server", "log", "kafka", "sql" })
    void theTestAndTheRouteOfAnExampleAreValid(String kind) throws Exception {
        assertThat(CitrusTestChecks.hasSchema()).as(CitrusTestChecks.schemaProblem()).isTrue();
        CitrusTestExamples.Example e = CitrusTestExamples.find(kind);
        assertThat(e).isNotNull();
        Path project = write(e);
        ToolContext ctx = new ToolContext();
        for (String file : List.of(e.test(), e.route())) {
            JsonObject result = AuthoringTools.validate(ctx, project, file, Files.readString(project.resolve(file)));
            assertThat(result.getBoolean("valid")).as(file + ": " + result.toJson()).isTrue();
            assertThat(result.get("notes")).as(file + ": " + result.toJson()).isNull();
        }
        // the test starts the route of the example, from the project directory
        assertThat(CitrusTestExamples.files(e).get(e.test()))
                .contains("file: \"../" + e.route() + "\"");
    }

    @Test
    void theSqlExampleAddsTheJdbcDriverOfTheBuild() {
        String deps = CitrusTestExamples.files(CitrusTestExamples.find("sql")).get("test/jbang.properties");
        assertThat(deps).containsPattern("(?m)^run\\.deps=org\\.postgresql:postgresql:\\d+\\.\\d+").doesNotContain("{{");
    }

    @Test
    void examplesByTheirKindOrAWordForIt() {
        assertThat(CitrusTestExamples.find("kafka").kind()).isEqualTo("kafka");
        assertThat(CitrusTestExamples.find("REST").kind()).isEqualTo("http-server");
        assertThat(CitrusTestExamples.find("postgres").kind()).isEqualTo("sql");
        assertThat(CitrusTestExamples.find("timer").kind()).isEqualTo("log");
        assertThat(CitrusTestExamples.find("jms")).isNull();
        assertThat(CitrusTestExamples.kinds()).isEqualTo("http-server, log, kafka, sql");
    }

    @Test
    void theKindOfARouteByItsComponents() {
        assertThat(CitrusTestExamples.pick("""
                - route:
                    from:
                      uri: kafka:orders
                      steps:
                        - to: log:x
                """).kind()).isEqualTo("kafka");
        assertThat(CitrusTestExamples.pick("""
                - route:
                    from:
                      uri: platform-http:/orders
                """).kind()).isEqualTo("http-server");
        assertThat(CitrusTestExamples.pick("""
                - rest:
                    path: /api
                """).kind()).isEqualTo("http-server");
        assertThat(CitrusTestExamples.pick("from(\"timer:tick\").to(\"jdbc:db\");").kind()).isEqualTo("sql");
        assertThat(CitrusTestExamples.pick("<route><from uri=\"sql:select 1\"/></route>").kind()).isEqualTo("sql");
        // an HTTP client is not a server
        assertThat(CitrusTestExamples.pick("""
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: https://example.com
                """).kind()).isEqualTo("log");
        assertThat(CitrusTestExamples.pick("").kind()).isEqualTo("log");
    }

    @Test
    void theExamplePages() throws Exception {
        JsonObject list = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "examples"));
        assertThat(((JsonArray) list.get("examples")).stream().map(o -> ((JsonObject) o).getString("name")).toList())
                .containsExactly("http-server", "log", "kafka", "sql");

        JsonObject kafka = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "example:kafka"));
        assertThat(kafka.getString("title")).isEqualTo("Citrus test example: Kafka");
        JsonArray files = (JsonArray) kafka.get("files");
        assertThat(files.stream().map(o -> ((JsonObject) o).getString("name")).toList())
                .containsExactly("orders.camel.yaml", "test/orders.citrus.it.yaml");
        assertThat(((JsonObject) files.get(1)).getString("content")).contains("infra:", "createEndpoint:");
        assertThat(kafka.getString("run")).contains("camel test run test/orders.citrus.it.yaml", "Docker");
        assertThat(kafka.getString("placement")).contains("--example=kafka");

        JsonObject unknown = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "example:jms"));
        assertThat(unknown.getString("error")).contains("no Citrus test example 'jms'");

        JsonObject overview = call("camel_catalog_doc", Map.of("name", "citrus-test"));
        assertThat(overview.getString("testExamplesHint")).contains("docPage=examples", "http-server, log, kafka, sql");
    }

    @Test
    void theSampleOfAnExample() {
        for (String[] args : new String[][] {
                { null, "citrus-test kafka" }, { "citrus-test", "kafka" }, { "kafka", "citrus-test" } }) {
            JsonObject answer = CatalogSamples.sample(null, args[0], args[1], 2);
            JsonObject sample = (JsonObject) ((JsonArray) answer.get("samples")).get(0);
            assertThat(sample.getString("file")).as(String.join(" ", List.of(String.valueOf(args[0]), args[1])))
                    .isEqualTo("test/orders.citrus.it.yaml");
            assertThat(sample.getString("yaml")).contains("CITRUS_CAMEL_INFRA_KAFKA_BOOTSTRAP_SERVERS");
            assertThat(sample.getString("route")).contains("uri: kafka:orders");
        }
        JsonObject sql = CatalogSamples.sample(null, null, "citrus test sql", 2);
        JsonObject sample = (JsonObject) ((JsonArray) sql.get("samples")).get(0);
        assertThat(sample.get("otherFiles").toString()).contains("test/init.sql", "test/jbang.properties");

        // the sample of the DSL as before, with a pointer to the examples
        JsonObject plain = CatalogSamples.sample(null, null, "citrus-test", 2);
        JsonObject one = (JsonObject) ((JsonArray) plain.get("samples")).get(0);
        assertThat(one.getString("yaml")).isEqualTo(CitrusTestDocs.sample());
        assertThat(plain.getString("testExamplesHint")).contains("citrus-test <kind>");
    }

    @Test
    void aTestWithProblemsPointsToTheExampleOfItsRoute() throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), """
                - route:
                    from:
                      uri: platform-http:/orders
                      steps:
                        - setBody:
                            constant: accepted
                """);
        String test = """
                name: orders-test
                actions:
                  - camel:
                      cli:
                        run:
                          integration:
                            file: ../orders.camel.yaml
                  - http:
                      client: http://localhost:8080
                      sendRequest:
                        POST:
                          path: /orders
                          payload: hello
                """;
        JsonObject result = AuthoringTools.validate(new ToolContext(), dir, "test/orders.citrus.it.yaml", test);
        assertThat(result.getBoolean("valid")).isFalse();
        assertThat(result.getString("message"))
                .contains("(HTTP server)", "camel_catalog_doc name=citrus-test docPage=example:http-server");

        // a test that starts Kafka itself, without a route to read
        String kafka = """
                name: kafka-test
                actions:
                  - camel:
                      infra:
                        run:
                          service: kafka
                  - sleep:
                      milis: 10
                """;
        JsonObject k = AuthoringTools.validate(new ToolContext(), dir.resolve("none"), "test/k.citrus.it.yaml", kafka);
        assertThat(k.getString("message")).contains("docPage=example:kafka");

        // a test that sends HTTP requests, without its route
        String http = test.replace("file: ../orders.camel.yaml", "file: ../missing.camel.yaml");
        JsonObject h = AuthoringTools.validate(new ToolContext(), dir.resolve("none"), "test/h.citrus.it.yaml", http);
        assertThat(h.getString("message")).contains("docPage=example:http-server");

        // a valid test is not pointed anywhere
        String valid = CitrusTestExamples.files(CitrusTestExamples.find("log")).get("test/heartbeat.citrus.it.yaml");
        assertThat(AuthoringTools.validate(new ToolContext(), dir, "test/heartbeat.citrus.it.yaml", valid)
                .getString("message")).doesNotContain("docPage=example");
    }
}
