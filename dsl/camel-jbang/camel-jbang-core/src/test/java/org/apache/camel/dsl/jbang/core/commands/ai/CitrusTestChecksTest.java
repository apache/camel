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

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.yaml.validator.YamlTrees;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Citrus test is checked against the test schema of the Citrus catalog, which the tests have on the classpath (it is
 * never downloaded here). The invalid tests in src/test/resources/citrus-orders are tests a local model wrote for
 * test-citrus-orders of the local-model benchmark; camel test run failed on each of them.
 */
class CitrusTestChecksTest {

    private static final Path ORDERS = Path.of("src/test/resources/citrus-orders");
    private static final ObjectMapper YAML = YamlTrees.newMapper();

    /** What is said of an action named log: what to write to log a message, and to check the log of the integration. */
    private static final String LOG_HINT = "echo: {message: \"...\"} writes a message to the test log, and camel: {cli:"
                                           + " {verify: {integration: \"<name>\", logMessage: \"...\"}}} checks that the"
                                           + " integration logged a line that contains that text as written (plain"
                                           + " text, not a pattern)";

    /** What is said of the request and its response written as one http action, before the lines to write. */
    private static final String TWO_ACTIONS = ". An http action of a client either sends the request (sendRequest) or"
                                              + " receives the response (receiveResponse), so the request and the"
                                              + " response it expects are two http actions.";

    private static final String KAFKA_ROUTE = "- route:\n    from:\n      uri: kamelet:kafka-sink\n      steps:\n"
                                              + "        - log: hi\n";
    private static final String SEND_TO_KAFKA = """
            name: kafka-sink-test
            actions:
              - send:
                  endpoint: "kafka:orders?server=localhost:9092"
                  message:
                    body:
                      data: "hello"
            """;

    /**
     * CAMEL-27520: a Kamelet test of camel-kamelets is loaded from the classpath (packageScan), and its route file is a
     * kafka-sink-route.yaml beside it: the note names it from the root of the resources, kafka/kafka-sink-route.yaml.
     * The test only sends to Kafka (no http action, no verify), and still never starts the integration.
     */
    @Test
    void theStartNoteOfATestLoadedFromTheClasspath(@TempDir Path project) throws Exception {
        Path kafka = Files.createDirectories(project.resolve("src/test/resources/kafka"));
        Files.writeString(kafka.resolve("kafka-source-route.yaml"), KAFKA_ROUTE);
        Files.writeString(kafka.resolve("kafka-sink-route.yaml"), KAFKA_ROUTE);
        Files.writeString(kafka.resolve("application.properties"), "kafka.topic=orders\n");
        Files.writeString(kafka.resolve("kafka-sink-route.citrus.it.yaml"), SEND_TO_KAFKA);

        assertThat(CitrusTestChecks.startNote(SEND_TO_KAFKA, project,
                "src/test/resources/kafka/kafka-sink-route.citrus.it.yaml"))
                .isEqualTo("The test calls the integration but does not start it, and camel test run runs only the test:"
                           + " start it with the first action of the test (or have it running when the test runs) (a"
                           + " file is relative to src/test/resources, as the test is loaded from the classpath):\n"
                           + """
                                     - camel:
                                         cli:
                                           run:
                                             integration:
                                               name: "kafka-sink-route"
                                               file: "kafka/kafka-sink-route.yaml"
                                               systemProperties:
                                                 file: "kafka/application.properties"
                                   The project has other route files too: kafka/kafka-source-route.yaml; start the one the\
                                    test is for.""");
    }

    /** A route file with no .camel. in its name, in the project above the test folder of camel test run. */
    @Test
    void theStartNoteFindsARouteFileOfAnyName(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("test"));
        Files.writeString(project.resolve("orders-route.yaml"), KAFKA_ROUTE);
        Files.writeString(project.resolve("orders.kamelet.yaml"), "apiVersion: camel.apache.org/v1\nkind: Kamelet\n");
        Files.writeString(project.resolve("data.yaml"), "orders:\n  - id: 1\n");

        assertThat(CitrusTestChecks.startNote(SEND_TO_KAFKA, project, "test/orders.citrus.it.yaml"))
                .endsWith(":\n  - camel:\n      cli:\n        run:\n          integration:\n"
                          + "            name: \"orders-route\"\n            file: \"../orders-route.yaml\"");
    }

    /** A test that calls nothing but does not start the integration of the project either. */
    @Test
    void theStartNoteOfATestThatCallsNothing(@TempDir Path project) throws Exception {
        String echo = "name: echo-test\nactions:\n  - echo:\n      message: hello\n";
        Files.createDirectories(project.resolve("test"));

        // no route file: nothing to start
        assertThat(CitrusTestChecks.startNote(echo, project, "test/echo.citrus.it.yaml")).isEmpty();

        Files.writeString(project.resolve("orders.camel.yaml"), KAFKA_ROUTE);
        assertThat(CitrusTestChecks.startNote(echo, project, "test/echo.citrus.it.yaml"))
                .startsWith("The test does not start the integration of the project, and camel test run runs only the"
                            + " test: start it with the first action of the test")
                .contains("file: \"../orders.camel.yaml\"");
    }

    /**
     * CAMEL-28417: Citrus sets the variables of a container when the container starts, so a run action that uses one
     * before any action starts a container gets a variable that Citrus does not know.
     */
    @Test
    void aContainerVariableBeforeTheContainerStartsIsAProblem() {
        String run = """
                  - camel:
                      cli:
                        run:
                          integration:
                            name: orders
                            file: ../orders.camel.yaml
                            systemProperties:
                              properties:
                                - name: camel.component.kafka.brokers
                                  value: "${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}"
                """;
        String start = """
                  - testcontainers:
                      start:
                        kafka: {}
                """;
        List<String> problems = CitrusTestChecks.validate("name: orders-test\nactions:\n" + run + start);
        assertThat(problems).containsExactly("Line 12: ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS} is set when the"
                                             + " container starts, and no action before this one starts it, so Citrus"
                                             + " does not know the variable here: start the container with an action"
                                             + " before this one (testcontainers: start:)");

        // the container first, as it should be
        assertThat(CitrusTestChecks.validate("name: orders-test\nactions:\n" + start + run)).isEmpty();
    }

    @Test
    void theSchemaIsOnTheClasspath() {
        assertThat(CitrusTestChecks.hasSchema()).as(CitrusTestChecks.schemaProblem()).isTrue();
        assertThat(CitrusTestChecks.version()).isNotBlank().doesNotContain("${");
        assertThat(CitrusTestChecks.schema().actions()).contains("echo", "http", "camel", "sequential", "waitFor")
                .doesNotContain("log");
        // the containers, whose actions the schema takes as any object, read from the schema
        assertThat(CitrusTestChecks.schema().nested().get("sequential")).containsExactly(List.of("actions", "[]"));
        assertThat(CitrusTestChecks.schema().nested().get("waitFor")).containsExactly(List.of("action"));
        assertThat(CitrusTestChecks.schema().lists()).containsExactly(List.of("actions", "[]"), List.of("finally", "[]"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "step1.citrus.it.yaml", "step2.citrus.it.yaml", "step3.citrus.it.yaml" })
    void theTestsOfTheBenchmarkExampleAreValid(String file) throws Exception {
        assertThat(validate(ORDERS.resolve(file))).isEmpty();
    }

    static Stream<Arguments> bundledTests() throws Exception {
        // the Citrus tests of the bundled examples, from the classpath as ExampleRoutesLoadTest reads them, and the
        // golden test
        URL examples = CitrusTestChecksTest.class.getClassLoader().getResource("examples");
        Path dir = Path.of(examples.toURI());
        try (Stream<Path> files = Files.walk(dir)) {
            List<Path> tests = files.filter(p -> SourceValidator.isCitrusTest(p.getFileName().toString())).sorted()
                    .toList();
            assertThat(tests).hasSizeGreaterThan(20);
            Path golden = Path.of("src/test/resources/golden/citrus/test/orders.citrus.it.yaml");
            return Stream.concat(tests.stream().map(p -> Arguments.of(Named.of(dir.relativize(p).toString(), p))),
                    Stream.of(Arguments.of(Named.of("golden/" + golden.getFileName(), golden))));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("bundledTests")
    void theTestsOfTheExamplesAreValid(Path file) throws Exception {
        assertThat(validate(file)).isEmpty();
        // each starts the integration it calls
        Path project = file.getParent().getParent();
        assertThat(CitrusTestChecks.startNote(Files.readString(file), project, project.relativize(file).toString()))
                .isEmpty();
    }

    @Test
    void anHttpActionWithKeysOfItsOwnAndLogActions() throws Exception {
        List<String> msgs = validate(ORDERS.resolve("http-of-its-own.citrus.it.yaml"));

        assertThat(msgs).hasSize(3);
        assertThat(msgs.get(0)).isEqualTo("Line 32: uri, method, requestFile, contentType and expectStatus are not keys of"
                                          + " the http action, which takes actor, client, description, receiveRequest,"
                                          + " receiveResponse, sendRequest, sendResponse, server" + TWO_ACTIONS
                                          + " Write lines 31-36 as:\n" + """
                                                    - http:
                                                        client: "http://localhost:8080"
                                                        sendRequest:
                                                          POST:
                                                            path: "/orders"
                                                            contentType: "application/json"
                                                            body:
                                                              resource:
                                                                file: "sample-order.json"
                                                    - http:
                                                        client: "http://localhost:8080"
                                                        receiveResponse:
                                                          response:
                                                            status: "201"
                                                  """.stripTrailing());
        assertThat(msgs.get(1)).isEqualTo("Line 39: log is not a Citrus test action: " + LOG_HINT);
        assertThat(msgs.get(2)).isEqualTo("Line 44: assert-log is not a Citrus test action: " + LOG_HINT);
    }

    @Test
    void anHttpActionWithARequestAndAResponse() throws Exception {
        List<String> msgs = validate(ORDERS.resolve("request-and-response.citrus.it.yaml"));

        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).startsWith("Line 30: request and response are not keys of the http action, which takes")
                .contains("sendRequest", "receiveResponse")
                .contains(TWO_ACTIONS + " Write lines 29-50 as:\n  - http:\n")
                // the text of the request and of the response as written, under data:
                .contains("""
                                  body:
                                    data: |
                                      {
                                        "orderId": "ORD-1001",
                        """)
                .endsWith("""
                                response:
                                  status: "201"
                                  body:
                                    data: |
                                      {
                                        "orderId": "ORD-1001",
                                        "status": "accepted"
                                      }
                        """.stripTrailing());
        assertThat(msgs.get(1)).startsWith("Line 53: log is not a Citrus test action");
    }

    @Test
    void aBodyIsAnObjectWithItsData() throws Exception {
        // step 2: the body of a request and of a response given as text, which is body: {data: ...}
        List<String> msgs = validate(ORDERS.resolve("body-as-text.citrus.it.yaml"));

        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).isEqualTo("""
                Line 60: http.sendRequest.POST.body: string found, object expected; body takes data, resource, script; the\
                 text goes under data:, which is the body to send. Write line 60 as:
                          body:
                            data: '{"orderId": "ORD-1002", "country": "US", "lines": [{"sku": "CAMEL-HAT", "qty": 1,\
                 "price": 15.0}]}'""");
        assertThat(msgs.get(1)).isEqualTo("""
                Line 66: http.receiveResponse.response.body: string found, object expected; body takes data, resource,\
                 script; the text goes under data:, which is the body the test expects (Citrus compares a JSON body as\
                 JSON). To check fields instead of the whole body, validate them next to response: validate: [{jsonPath:\
                 [{expression: "$.error", value: "an order needs a customer"}]}]. Write line 66 as:
                          body:
                            data: '{"error": "an order needs a customer"}'""");
    }

    /**
     * r28 of the local-model benchmark, test-citrus-orders step 1: all eight writes put the request and its status
     * straight under http:, and were refused with the keys of http only. The lines to write are the two actions with
     * the values as written, the file the request sends named from the test (Citrus reads it from there); written, the
     * http problem is gone.
     */
    @Test
    void theRequestAndItsStatusUnderHttpAreTwoActions(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("sample-order.json"), "{\"orderId\": \"ORD-1001\"}");
        Files.createDirectories(dir.resolve("test"));
        String test = """
                name: orders.citrus.it
                actions:
                  # POST the sample order to /orders endpoint
                  - http:
                      uri: http://localhost:8080/orders
                      method: POST
                      requestFile: sample-order.json
                      contentType: application/json
                      expectStatus: 201

                  - camel:
                      cli:
                        verify:
                          integration: orders
                          logMessage: "Order ORD-1001 accepted for C-482 with 2 line(s)"
                """;
        List<String> msgs = CitrusTestChecks.validate(test, dir, "test/orders.citrus.it.yaml");

        assertThat(msgs).singleElement().asString()
                .startsWith("Line 5: uri, method, requestFile, contentType and expectStatus are not keys of the http"
                            + " action, which takes actor, client,")
                .endsWith(TWO_ACTIONS + " Write lines 4-9 as:\n" + """
                          - http:
                              client: "http://localhost:8080"
                              sendRequest:
                                POST:
                                  path: "/orders"
                                  contentType: "application/json"
                                  body:
                                    resource:
                                      file: "../sample-order.json"
                          - http:
                              client: "http://localhost:8080"
                              receiveResponse:
                                response:
                                  status: "201"
                        """.stripTrailing());
        assertThat(CitrusTestChecks.validate(written(test, msgs.get(0)), dir, "test/orders.citrus.it.yaml")).isEmpty();
    }

    /**
     * r29n-4 test-citrus-orders step 1: the body under http: is the name of a file. The lines to write had it under
     * data:, the model copied them, and the test sent the name as the body. The name of a file goes under resource:, as
     * written for a classpath: or file: resource, and from the test for a file of the project.
     */
    @Test
    void theNameOfAFileAsTheBodyUnderHttpIsAResource(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("sample-order.json"), "{\"orderId\": \"ORD-1001\"}");
        Files.createDirectories(dir.resolve("test"));
        String test = """
                name: orders.citrus.it
                actions:
                  # Send POST request with the sample order JSON to /orders endpoint
                  - http:
                      client: default
                      url: http://localhost:8080/orders
                      method: POST
                      contentType: application/json
                      body: classpath:test/sample-order.json
                      outgoingHeaders:
                        Content-Type: application/json
                """;
        List<String> msgs = CitrusTestChecks.validate(test, dir, "test/orders.citrus.it.yaml");

        assertThat(msgs).singleElement().asString()
                .startsWith("Line 6: url, method, contentType, body and outgoingHeaders are not keys of the http action")
                .endsWith(" Write lines 4-11 as:\n" + """
                          - http:
                              client: "http://localhost:8080"
                              sendRequest:
                                POST:
                                  path: "/orders"
                                  contentType: "application/json"
                                  body:
                                    resource:
                                      file: "classpath:test/sample-order.json"
                        """.stripTrailing());
        assertThat(CitrusTestChecks.validate(written(test, msgs.get(0)), dir, "test/orders.citrus.it.yaml")).isEmpty();

        // a file of the project, named from the project, is read from the test
        msgs = CitrusTestChecks.validate(test.replace("classpath:test/sample-order.json", "sample-order.json"), dir,
                "test/orders.citrus.it.yaml");
        assertThat(msgs).singleElement().asString()
                .endsWith("          body:\n            resource:\n              file: \"../sample-order.json\"");
        // text that names no file is the body itself, under data:
        msgs = CitrusTestChecks.validate(test.replace("classpath:test/sample-order.json", "missing-order.json"), dir,
                "test/orders.citrus.it.yaml");
        assertThat(msgs).singleElement().asString()
                .endsWith("          body:\n            data: \"missing-order.json\"");
    }

    @Test
    void theTextOfTheRequestUnderHttpGoesUnderData() {
        // r28n-3 step 1: url, the order as text, and statusCode
        String test = """
                name: orders.citrus.it
                actions:
                  - http:
                      url: http://localhost:8080/orders
                      method: POST
                      body: |
                        {
                          "orderId": "ORD-1001",
                          "customer": "C-482"
                        }
                      statusCode: 201
                """;
        List<String> msgs = CitrusTestChecks.validate(test);

        assertThat(msgs).singleElement().asString()
                .startsWith("Line 4: url, method, body and statusCode are not keys of the http action")
                .endsWith(TWO_ACTIONS + " Write lines 3-11 as:\n" + """
                          - http:
                              client: "http://localhost:8080"
                              sendRequest:
                                POST:
                                  path: "/orders"
                                  body:
                                    data: |
                                      {
                                        "orderId": "ORD-1001",
                                        "customer": "C-482"
                                      }
                          - http:
                              client: "http://localhost:8080"
                              receiveResponse:
                                response:
                                  status: "201"
                        """.stripTrailing());
        assertThat(CitrusTestChecks.validate(written(test, msgs.get(0)))).isEmpty();
    }

    @Test
    void aRequestWithoutAStatusIsOneActionAndTheKeysWithNoPlaceAreSaid() {
        // r26n-7 step 1 wrote the request without its status; r26n-2 had type: Async, which Citrus has no place for
        String test = """
                name: orders.citrus.it
                actions:
                  - http:
                      uri: http://localhost:8080/orders
                      type: Async
                      method: POST
                      contentType: application/json
                      requestFile: sample-order.json
                """;
        List<String> msgs = CitrusTestChecks.validate(test);

        assertThat(msgs).singleElement().asString()
                .contains(", so the request is an action of its own, and a second http action checks the response with"
                          + " receiveResponse: {response: {status: \"200\"}} (type has no place in them and is left out)."
                          + " Write lines 3-8 as:\n  - http:\n")
                .doesNotContain("Async", "receiveResponse:\n");
        assertThat(CitrusTestChecks.validate(written(test, msgs.get(0)))).isEmpty();
    }

    @Test
    void aRequestUnderHttpWithoutItsUrlIsSaidByItsShape() {
        String test = """
                name: t
                actions:
                  - http:
                      method: GET
                      expectStatus: 200
                """;
        assertThat(CitrusTestChecks.validate(test)).singleElement().asString()
                .startsWith("Line 4: method and expectStatus are not keys of the http action")
                .endsWith(", so the request and the response it expects are two http actions, such as - http: {client:"
                          + " \"http://localhost:8080\", sendRequest: {POST: {path: \"/...\", body: {data: \"...\"}}}}"
                          + " and - http: {client: \"http://localhost:8080\", receiveResponse: {response: {status:"
                          + " \"200\"}}}");
        // a key close to one of http: what is said of it does not change
        assertThat(CitrusTestChecks.validate("""
                name: t
                actions:
                  - http:
                      clientt: c
                """)).containsExactly("Line 4: clientt (did you mean client?) is not a key of the http action, which"
                                      + " takes actor, client, description, receiveRequest, receiveResponse, sendRequest,"
                                      + " sendResponse, server");
    }

    /**
     * r28 test-citrus-orders step 2: five of seven runs had the whole case right except the check of the body, written
     * as text, equal or equalTo; the body the test expects is data, and its fields can be checked with jsonPath.
     */
    @ParameterizedTest
    @ValueSource(strings = { "text", "equal", "equalTo" })
    void theBodyTheTestExpectsIsData(String key) {
        String test = CASE_400.formatted(key + ": '{\"error\": \"an order needs a customer\"}'");
        List<String> msgs = CitrusTestChecks.validate(test);

        assertThat(msgs).singleElement().asString().isEqualTo("""
                Line 16: %s is not a key of http.receiveResponse.response.body, which takes data, resource, script; the\
                 text goes under data:, which is the body the test expects (Citrus compares a JSON body as JSON). To\
                 check fields instead of the whole body, validate them next to response: validate: [{jsonPath:\
                 [{expression: "$.error", value: "an order needs a customer"}]}]. Write lines 15-16 as:
                          body:
                            data: '{"error": "an order needs a customer"}'""".formatted(key));
        assertThat(CitrusTestChecks.validate(written(test, msgs.get(0)))).isEmpty();
        // the check the message offers instead
        assertThat(CitrusTestChecks.validate(CASE_400.formatted("data: x").replace("""
                          body:
                            data: x
                """, """
                        validate: [{jsonPath: [{expression: "$.error", value: "an order needs a customer"}]}]
                """))).isEmpty();
    }

    /**
     * Citrus reads a test with SnakeYAML, as YAML 1.1: 1_000 and 0b101 are integers there, which Jackson 3 reads as
     * text.
     */
    @Test
    void yaml11IntegersAreIntegers() {
        String test = """
                name: orders.citrus.it
                actions:
                  - camel:
                      cli:
                        verify:
                          integration: orders
                          logMessage: "Order accepted"
                          maxAttempts: %s
                """;
        for (String value : List.of("10", "1_000", "0x1F", "0b101", "0123")) {
            assertThat(CitrusTestChecks.validate(test.formatted(value))).as(value).isEmpty();
        }
        assertThat(CitrusTestChecks.validate(test.formatted("ten"))).singleElement().asString().contains("maxAttempts");
    }

    @Test
    void aPartOfTheBodyTheTestExpectsIsCheckedWithJsonPath() {
        // r28n-4 and r28n-7 step 2
        assertThat(CitrusTestChecks.validate(CASE_400.formatted("contains: \"an order needs a customer\"")))
                .containsExactly("Line 16: contains is not a key of http.receiveResponse.response.body, which takes"
                                 + " data, resource, script; data is the whole body the test expects, compared as a"
                                 + " whole. To check that one field holds this text, leave out body: and validate the"
                                 + " field next to response: validate: [{jsonPath: [{expression: \"$.<field>\", value:"
                                 + " \"an order needs a customer\"}]}]");
    }

    @Test
    void theTextOfARequestGoesUnderData() {
        // r28n-2 step 2: the body of the request as text
        String test = """
                name: t
                actions:
                  - http:
                      client: "http://localhost:8080"
                      sendRequest:
                        POST:
                          path: "/orders"
                          body: '{"orderId": "ORD-1002", "country": "US"}'
                """;
        List<String> msgs = CitrusTestChecks.validate(test);

        assertThat(msgs).singleElement().asString().isEqualTo("""
                Line 8: http.sendRequest.POST.body: string found, object expected; body takes data, resource, script; the\
                 text goes under data:, which is the body to send. Write line 8 as:
                          body:
                            data: '{"orderId": "ORD-1002", "country": "US"}'""");
        assertThat(CitrusTestChecks.validate(written(test, msgs.get(0)))).isEmpty();
    }

    /** The name of a file as the body of a request in its place: a resource, not the text to send. */
    @Test
    void theNameOfAFileAsTheBodyOfARequestIsAResource() {
        String test = """
                name: t
                actions:
                  - http:
                      client: "http://localhost:8080"
                      sendRequest:
                        POST:
                          path: "/orders"
                          body: classpath:test/sample-order.json
                """;
        List<String> msgs = CitrusTestChecks.validate(test);

        assertThat(msgs).singleElement().asString().isEqualTo("""
                Line 8: http.sendRequest.POST.body: string found, object expected; body takes data, resource, script;\
                 "classpath:test/sample-order.json" names a file: it goes under resource: {file: ...}, and the body to\
                 send is read from that file (under data:, the name itself would be the body). Write line 8 as:
                          body:
                            resource:
                              file: "classpath:test/sample-order.json\"""");
        assertThat(CitrusTestChecks.validate(written(test, msgs.get(0)))).isEmpty();
    }

    /** The case of test-citrus-orders step 2, with the check of the body of the response to fill in. */
    private static final String CASE_400 = """
            name: t
            actions:
              - http:
                  client: "http://localhost:8080"
                  sendRequest:
                    POST:
                      path: "/orders"
                      body:
                        data: '{"orderId": "ORD-1002"}'
              - http:
                  client: "http://localhost:8080"
                  receiveResponse:
                    response:
                      status: "400"
                      body:
                        %s
            """;

    /** The test with the lines a message says to write in place of the lines it names. */
    private static String written(String test, String message) {
        Matcher m = Pattern.compile(" Write lines? (\\d+)(?:-(\\d+))? as:\n").matcher(message);
        assertThat(m.find()).as(message).isTrue();
        int first = Integer.parseInt(m.group(1));
        int last = m.group(2) != null ? Integer.parseInt(m.group(2)) : first;
        List<String> lines = new ArrayList<>(List.of(test.split("\n", -1)));
        lines.subList(first - 1, last).clear();
        lines.addAll(first - 1, List.of(message.substring(m.end()).split("\n")));
        return String.join("\n", lines);
    }

    /** A test that checks the log of the integration: the key of the camel action, and the logMessage as written. */
    private static final String VERIFY_LOG = """
            name: orders.citrus.it
            actions:
              - camel:
                  %s:
                    verify:
                      integration: "orders"
                      logMessage: %s
            """;

    static Stream<Arguments> logMessagesWithRegexEscapes() {
        return Stream.of(
                // as the model wrote it in r32
                Arguments.of("cli", "\"Order ORD-1001 accepted for C-482 with 2 line\\\\(s\\\\)\""),
                // in single quotes and without quotes, the backslash is written once
                Arguments.of("cli", "'Order ORD-1001 accepted for C-482 with 2 line\\(s\\)'"),
                Arguments.of("cli", "Order ORD-1001 accepted for C-482 with 2 line\\(s\\)"),
                // jbang is the key Citrus had before cli
                Arguments.of("jbang", "'Order ORD-1001 accepted for C-482 with 2 line\\(s\\)'"));
    }

    /**
     * r32 of the local-model benchmark, test-citrus-orders step 1: in three of seven runs the model checked the log
     * line with a regular expression, logMessage: "... line\\(s\\)" (it had first written assert-log: {pattern: ...}),
     * and camel test run waited 60 attempts for a line with the backslashes in it. logMessage is plain text: the line
     * to write has the text without them, and written, the test is valid.
     */
    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("logMessagesWithRegexEscapes")
    void aLogMessageWithRegexEscapesIsPlainText(String cli, String value) throws Exception {
        String test = VERIFY_LOG.formatted(cli, value);
        List<String> msgs = CitrusTestChecks.validate(test);

        assertThat(msgs).containsExactly("Line 7: camel." + cli + ".verify.logMessage is plain text, not a regular"
                                         + " expression: Citrus checks that the integration logged a line that contains"
                                         + " it as written, so the backslashes in \\( and \\) would have to be in the"
                                         + " log too. Write line 7 as:\n"
                                         + "          logMessage: \"Order ORD-1001 accepted for C-482 with 2 line(s)\"");
        String fixed = written(test, msgs.get(0));
        assertThat(CitrusTestChecks.validate(fixed)).isEmpty();
        assertThat(YAML.readTree(fixed).at("/actions/0/camel/" + cli + "/verify/logMessage").asString())
                .isEqualTo("Order ORD-1001 accepted for C-482 with 2 line(s)");
    }

    /**
     * The line to write keeps a backslash before another character, as in a Windows path; the text is then in single
     * quotes, where YAML takes a backslash as written.
     */
    @Test
    void theLineToWriteKeepsTheOtherBackslashes() throws Exception {
        String test = VERIFY_LOG.formatted("cli", "'Wrote ORD-1001\\.json to C:\\orders\\out'");
        List<String> msgs = CitrusTestChecks.validate(test);

        assertThat(msgs).containsExactly("Line 7: camel.cli.verify.logMessage is plain text, not a regular expression:"
                                         + " Citrus checks that the integration logged a line that contains it as"
                                         + " written, so the backslash in \\. would have to be in the log too. Write"
                                         + " line 7 as:\n"
                                         + "          logMessage: 'Wrote ORD-1001.json to C:\\orders\\out'");
        String fixed = written(test, msgs.get(0));
        assertThat(CitrusTestChecks.validate(fixed)).isEmpty();
        assertThat(YAML.readTree(fixed).at("/actions/0/camel/cli/verify/logMessage").asString())
                .isEqualTo("Wrote ORD-1001.json to C:\\orders\\out");
    }

    /**
     * Text without a regular expression escape is checked as written: a backslash before another character (a Windows
     * path, an escaped quote), and two backslashes before a (, as JSON text in the log has them.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "\"Order ORD-1001 accepted for C-482 with 2 line(s)\"",
            "'Wrote ORD-1001.json to C:\\orders\\out'",
            "'Order \\\"ORD-1001\\\" accepted'",
            "'{\"file\": \"C:\\\\orders\\\\(old)\"}'" })
    void aLogMessageWithoutRegexEscapesIsValid(String value) {
        assertThat(CitrusTestChecks.validate(VERIFY_LOG.formatted("cli", value))).isEmpty();
    }

    @Test
    void aTestCutOffInTheMiddleOfAnAction() throws Exception {
        List<String> msgs = validate(ORDERS.resolve("cut-off.citrus.it.yaml"));

        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0)).isEqualTo("Line 72: http: string found, object expected; http takes actor, client,"
                                          + " description, receiveRequest, receiveResponse, sendRequest, sendResponse,"
                                          + " server");
    }

    @Test
    void aKeyCloseToAnActionIsSaid() {
        List<String> msgs = CitrusTestChecks.validate("""
                name: t
                actions:
                  - Echo:
                      message: a
                  - create-variables:
                      variables: []
                  - htpp:
                      client: c
                  - wait:
                      seconds: 1
                """);

        assertThat(msgs).hasSize(4);
        assertThat(msgs.get(0)).isEqualTo("Line 3: Echo is not a Citrus test action (did you mean echo?)");
        assertThat(msgs.get(1)).isEqualTo("Line 5: create-variables is not a Citrus test action (did you mean"
                                          + " createVariables?)");
        assertThat(msgs.get(2)).isEqualTo("Line 7: htpp is not a Citrus test action (did you mean http?)");
        // nothing close: the actions of the schema
        assertThat(msgs.get(3)).startsWith("Line 9: wait is not a Citrus test action; the actions are action, agent,")
                .contains(" echo, ", " http, ", " waitFor");
    }

    @Test
    void theActionsOfAContainerAreCheckedToo() {
        // the schema takes the actions of sequential, parallel, catch and waitFor as any object
        List<String> msgs = CitrusTestChecks.validate("""
                name: t
                actions:
                  - sequential:
                      actions:
                        - assertLog:
                            message: x
                        - echo:
                            msg: y
                        - parallel:
                            actions:
                              - sleep:
                                  millis: 5
                  - waitFor:
                      action:
                        htpp:
                          client: c
                finally:
                  - print:
                      text: bye
                """);

        assertThat(msgs).hasSize(5);
        assertThat(msgs.get(0)).startsWith("Line 5: assertLog is not a Citrus test action: echo:");
        assertThat(msgs.get(1)).isEqualTo("Line 8: msg is not a key of the echo action, which takes description, message");
        assertThat(msgs.get(2)).isEqualTo("Line 12: millis is not a key of the sleep action, which takes description,"
                                          + " milliseconds, seconds");
        assertThat(msgs.get(3)).isEqualTo("Line 15: htpp is not a Citrus test action (did you mean http?)");
        assertThat(msgs.get(4)).isEqualTo("Line 19: text is not a key of the print action, which takes description,"
                                          + " message");
    }

    @Test
    void twoActionsInOneListItem() {
        // a - left out: Citrus runs one of the two
        List<String> msgs = CitrusTestChecks.validate("""
                name: t
                actions:
                  - echo:
                      message: a
                    sleep:
                      milliseconds: 5
                  - echo:
                      message: b
                    echo:
                      message: c
                """);

        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).isEqualTo("Line 5: echo and sleep are two actions in one list item, and Citrus runs only"
                                          + " one of them: start each action with - on a line of its own");
        assertThat(msgs.get(1)).isEqualTo("Line 9: echo is given twice in one list item, and Citrus runs only one of them:"
                                          + " start each action with - on a line of its own");
    }

    @Test
    void theTestItself() {
        // a route, the way a model wrote one in place of the test
        assertThat(CitrusTestChecks.validate("""
                - route:
                    from:
                      uri: timer:tick
                """)).containsExactly("Line 1: array found, object expected: a Citrus test is a map with the keys"
                                      + " actions, author, configuration, description, endpoints, finally, name, status,"
                                      + " variables");
        List<String> msgs = CitrusTestChecks.validate("""
                name: t
                status: final
                steps:
                  - echo:
                      message: a
                """);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).isEqualTo("Line 2: status: final is not one of DRAFT, READY_FOR_REVIEW, FINAL, DISABLED"
                                          + " (did you mean FINAL?)");
        assertThat(msgs.get(1)).isEqualTo("Line 3: steps is not a key of a Citrus test, which takes actions, author,"
                                          + " configuration, description, endpoints, finally, name, status, variables");
    }

    @Test
    void aBodyTakesOneOfItsKeys() {
        assertThat(CitrusTestChecks.validate("""
                name: t
                actions:
                  - http:
                      client: c
                      sendRequest:
                        POST:
                          path: /orders
                          body:
                            data: x
                            resource:
                              file: y
                """)).containsExactly("Line 9: http.sendRequest.POST.body: data and resource are given together, and"
                                      + " body takes only one of data, resource, script");
    }

    @Test
    void aScalarCitrusConvertsIsValid() {
        // SnakeYAML, which Citrus reads the test with, sets 201 as the text "201" and parses "3" as a number
        assertThat(CitrusTestChecks.validate("""
                name: t
                actions:
                  - sleep:
                      milliseconds: 500
                  - iterate:
                      times: "3"
                      actions:
                        - echo:
                            message: hi
                  - http:
                      client: c
                      receiveResponse:
                        response:
                          status: 201
                """)).isEmpty();
        assertThat(CitrusTestChecks.validate("""
                name: t
                actions:
                  - iterate:
                      times: three
                      actions:
                        - echo:
                            message: hi
                """)).containsExactly("Line 4: iterate.times: string found, integer expected");
    }

    @Test
    void anActionIsAMap() {
        List<String> msgs = CitrusTestChecks.validate("""
                name: t
                actions:
                  - echo "hi"
                  - {}
                  - echo:
                """);
        assertThat(msgs).hasSize(3);
        assertThat(msgs.get(0)).isEqualTo("Line 3: string found, object expected: an action is a map with the action as"
                                          + " its key, such as - echo: {message: \"...\"}");
        assertThat(msgs.get(1)).isEqualTo("Line 4: the list item has no action: write the action as its key, such as"
                                          + " - echo: {message: \"...\"}");
        assertThat(msgs.get(2)).isEqualTo("Line 5: echo: null found, object expected; echo takes description, message");
    }

    @Test
    void theYamlCheckSaysWhereATestDoesNotParse() {
        // the schema is for a test that parses: the YAML check comes first
        String content = """
                name: t
                actions:
                  - echo:
                      message: "a
                """;
        assertThat(CitrusTestChecks.validate(content)).isEmpty();
        assertThat(SourceValidator.validate("test/t.citrus.it.yaml", content, new DefaultCamelCatalog(), null))
                .singleElement().asString().contains("the YAML does not parse");
    }

    @Test
    void withoutTheSchemaATestIsCheckedForItsYamlOnly() throws Exception {
        // offline, with no catalog in the local Maven repository: no test is refused for the schema
        CitrusTestChecks.setTestSchema(null);
        try {
            assertThat(CitrusTestChecks.hasSchema()).isFalse();
            assertThat(validate(ORDERS.resolve("http-of-its-own.citrus.it.yaml"))).isEmpty();
            assertThat(AuthoringTools.citrusTestNote("test/orders.citrus.it.yaml"))
                    .contains("only its YAML syntax is checked, as the test schema of Citrus")
                    .contains("could not be loaded (no schema (test))");
        } finally {
            CitrusTestChecks.reset();
        }
        assertThat(CitrusTestChecks.hasSchema()).isTrue();
    }

    private static List<String> validate(Path file) throws Exception {
        return SourceValidator.validate(file.getFileName().toString(), Files.readString(file), new DefaultCamelCatalog(),
                null);
    }

    /**
     * q4k benchmark (qwen4, Dec 2026), connect-service-kafka-orders step 4: the test sent to kafka:orders?brokers=...
     * with the header CamelKafkaKey. The write was taken, and camel test run failed with "Unable to find parameter
     * field on endpoint configuration 'brokers'"; with the right option, CamelKafkaKey reached the route as an empty
     * record key.
     */
    @Test
    void theOptionsOfAnEndpointUriAndTheKafkaRecordKey() {
        String test = """
                name: kafka-orders-test
                actions:
                  - send:
                      endpoint: "kafka:orders?brokers=localhost:9092"
                      message:
                        headers:
                          - name: "CamelKafkaKey"
                            value: "ORD-2001"
                        body:
                          data: '{"orderId": "ORD-2001"}'
                """;
        List<String> problems = CitrusTestChecks.validate(test);
        assertThat(problems).hasSize(2);
        assertThat(problems.get(0)).startsWith("Line 4: brokers")
                .contains("is not an option of a Citrus kafka endpoint URI, which takes", "server", "topic",
                        "docPage=endpoints:kafka");
        assertThat(problems.get(1)).isEqualTo("Line 7: Citrus sends CamelKafkaKey as a Kafka record header, not as the"
                                              + " record key: the key of the record is the header"
                                              + " citrus_kafka_messageKey");

        // the options of the Citrus kafka endpoint, and the key header of Citrus: as the reference test passed
        String right = test.replace("brokers=", "server=").replace("CamelKafkaKey", "citrus_kafka_messageKey")
                .replace("?server", "?consumerGroup=citrus&server");
        assertThat(CitrusTestChecks.validate(right)).isEmpty();

        // a named endpoint of the test: its type says it is Kafka
        String named = """
                name: kafka-orders-test
                endpoints:
                  - kafka:
                      name: ordersTopic
                      topic: orders
                      server: localhost:9092
                actions:
                  - send:
                      endpoint: ordersTopic
                      message:
                        headers:
                          - name: CamelKafkaKey
                            value: ORD-2001
                        body:
                          data: hello
                """;
        assertThat(CitrusTestChecks.validate(named)).singleElement().asString().startsWith("Line 12: Citrus sends");

        // other endpoints: an HTTP URL, a Camel endpoint URI with Camel's options, a header CamelKafkaKey to JMS
        for (String endpoint : List.of("http://localhost:8080/orders?id=1", "camel:direct:orders?timeout=1000",
                "jms:queue:orders")) {
            assertThat(CitrusTestChecks.validate(test.replace("kafka:orders?brokers=localhost:9092", endpoint)))
                    .as(endpoint).isEmpty();
        }
    }

    /**
     * q4v benchmark (qwen4, Dec 2026), connect-service-kafka-orders step 4: 7 of 8 tests sent the key as CamelKafkaKey
     * and one as KafkaKey, to an endpoint of a createEndpoint action or of kafka: synchronous:. The writes were taken,
     * and the route got records without a key.
     */
    @Test
    void theKafkaRecordKeyOfEveryFormOfAnEndpoint() {
        String send = """
                  - send:
                      endpoint: ordersTopic
                      message:
                        headers:
                          - name: CamelKafkaKey
                            value: ORD-2001
                        body:
                          data: hello
                """;
        String created = """
                name: kafka-orders-test
                actions:
                  - createEndpoint:
                      name: ordersTopic
                      type: kafka
                      properties:
                        topic: orders
                        server: localhost:9092
                """ + send;
        String createdByUri = """
                name: kafka-orders-test
                actions:
                  - createEndpoint:
                      name: ordersTopic
                      uri: kafka:orders?server=localhost:9092
                """ + send;
        String createdInline = """
                name: kafka-orders-test
                actions:
                  - createEndpoint:
                      kafka:
                        name: ordersTopic
                        topic: orders
                        server: localhost:9092
                """ + send;
        String synchronous = """
                name: kafka-orders-test
                endpoints:
                  - kafka:
                      synchronous:
                        name: ordersTopic
                        topic: orders
                        bootstrapServers: localhost:9092
                actions:
                """ + send;
        for (String test : List.of(created, createdByUri, createdInline, synchronous)) {
            for (String header : List.of("CamelKafkaKey", "KafkaKey")) {
                String model = test.replace("CamelKafkaKey", header);
                assertThat(CitrusTestChecks.validate(model)).as(model).singleElement().asString()
                        .endsWith(": Citrus sends " + header + " as a Kafka record header, not as the record key: the key"
                                  + " of the record is the header citrus_kafka_messageKey");
            }
            assertThat(CitrusTestChecks.validate(test.replace("CamelKafkaKey", "citrus_kafka_messageKey"))).isEmpty();
            // the key is set: the other header is one the test wants to send
            String both = test.replace("        body:",
                    "          - name: citrus_kafka_messageKey\n            value: ORD-2001\n        body:");
            assertThat(CitrusTestChecks.validate(both)).as(both).isEmpty();
        }
        // an endpoint of another type, and one of another name
        assertThat(CitrusTestChecks.validate(createdByUri.replace("kafka:orders?server=localhost:9092",
                "http://localhost:8080/orders"))).isEmpty();
        assertThat(CitrusTestChecks.validate(created.replace("endpoint: ordersTopic", "endpoint: ordersQueue")))
                .noneMatch(p -> p.contains("record key"));
    }

    @Test
    void theBeansOfAJmsEndpoint() {
        // qwen4's write (the local-model benchmark, Dec 2026): the connection factory set up in the endpoint
        String model = """
                name: stock-service-test
                endpoints:
                  - jms:
                      name: stockQueue
                      connectionFactory: "#class:org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory"
                      connectionFactory.brokerURL: tcp://localhost:61616
                      connectionFactory.user: artemis
                      connectionFactory.password: artemis
                      destination: stock
                actions:
                  - send:
                      endpoint: stockQueue
                      message:
                        body:
                          data: hello
                """;
        List<String> problems = CitrusTestChecks.validate(model);
        assertThat(problems).hasSize(2);
        assertThat(problems.get(0)).startsWith("Line 5: connectionFactory: #class:")
                .contains("is not a bean of the test", "configuration: beans:", "docPage=configuration",
                        "# deps: org.apache.artemis:artemis-jakarta-client:");
        assertThat(problems.get(1)).startsWith("Line 6: connectionFactory.brokerURL, connectionFactory.user and"
                                               + " connectionFactory.password are not keys of")
                .contains("connectionFactory is the name of a bean of the test");

        // the test the docs show passes, the bean and its client included
        assertThat(CitrusTestChecks.validate(CitrusTestDocs.CONFIGURATION_EXAMPLE)).isEmpty();

        // a bean of the Artemis client without the client: camel test run fails with a ClassNotFoundException
        String noDeps = CitrusTestDocs.CONFIGURATION_EXAMPLE.substring(
                CitrusTestDocs.CONFIGURATION_EXAMPLE.indexOf('\n') + 1);
        assertThat(CitrusTestChecks.validate(noDeps)).singleElement().asString()
                .startsWith("Line 5: Citrus has no JMS client of its own: camel test run cannot make the bean"
                            + " artemisCF")
                .endsWith("# deps: " + CitrusTestDocs.clientOf("org.apache.activemq.artemis.jms.client.X"));
        // any version, and with other artifacts on the line
        assertThat(CitrusTestChecks.validate("# deps: com.acme:x:1, org.apache.artemis:artemis-jakarta-client:2.50.0\n"
                                             + noDeps))
                .isEmpty();

        // a connection factory that names no bean of the test
        assertThat(CitrusTestChecks.validate(CitrusTestDocs.CONFIGURATION_EXAMPLE.replace(
                "connectionFactory: artemisCF", "connectionFactory: myFactory")))
                .singleElement().asString()
                .startsWith("Line 16: connectionFactory: myFactory is not a bean of the test");
    }

    @Test
    void theSelectOfAKafkaReceive() {
        // qwen4's receive (the local-model benchmark, Dec 2026): an XPath expression, and Citrus failed at run time
        String test = """
                name: kafka-emails-test
                endpoints:
                  - kafka:
                      name: emailsTopic
                      topic: emails
                      server: localhost:9092
                actions:
                  - receive:
                      endpoint: emailsTopic
                      select: //*[local-name()='orderId' and text()='ORD-2002']
                      message:
                        body:
                          data: '{"orderId": "ORD-2002", "total": 42.5}'
                """;
        assertThat(CitrusTestChecks.validate(test)).singleElement().asString()
                .startsWith("Line 10: select: //*[local-name()='orderId' and text()='ORD-2002'] is not a selector of a"
                            + " Kafka record")
                .contains("citrus_kafka_messageKey = 'ORD-1001' AND event-lookback-window = 'PT1M'");
        // a key without the window Citrus needs
        assertThat(CitrusTestChecks.validate(test.replace("//*[local-name()='orderId' and text()='ORD-2002']",
                "\"citrus_kafka_messageKey = 'ORD-2002'\""))).hasSize(1);
        // as the reference test selects: by key, and by a header
        assertThat(CitrusTestChecks.validate(test.replace("//*[local-name()='orderId' and text()='ORD-2002']",
                "\"citrus_kafka_messageKey = 'ORD-2002' AND event-lookback-window = 'PT1M'\""))).isEmpty();
        assertThat(CitrusTestChecks.validate(test.replace("//*[local-name()='orderId' and text()='ORD-2002']",
                "\"header-filter-key = 'id' AND header-filter-value = 'x' AND event-lookback-window = 'PT1M'\"")))
                .isEmpty();
        // selector: value: takes the same text (qwen4 wrote a JSONPath there)
        String selector = test.replace("select: //*[local-name()='orderId' and text()='ORD-2002']",
                "selector:\n        value: \"$.orderId == 'ORD-2002'\"");
        assertThat(CitrusTestChecks.validate(selector)).singleElement().asString()
                .startsWith("Line 11: selector: value: $.orderId == 'ORD-2002' is not a selector of a Kafka record");
        assertThat(CitrusTestChecks.validate(selector.replace("\"$.orderId == 'ORD-2002'\"",
                "\"citrus_kafka_messageKey = 'ORD-2002' AND event-lookback-window = 'PT1M'\""))).isEmpty();
        // the select of another endpoint is its own business (a JMS message selector)
        assertThat(CitrusTestChecks.validate(test.replace("  - kafka:", "  - jms:").replace("      topic: emails\n", "")
                .replace("      server: localhost:9092\n", "      destination: emails\n")
                .replace("//*[local-name()='orderId' and text()='ORD-2002']", "\"orderId = 'ORD-2002'\"")))
                .isEmpty();
    }

    @Test
    void theResourcesOfCamelCliRun(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("rest-code-first.camel.yaml"), "- from: {uri: timer:x}\n");
        Files.writeString(dir.resolve("Order.java"), "record Order() {}\n");
        String test = """
                name: orders-api-test
                actions:
                  - camel:
                      cli:
                        run:
                          integration:
                            name: "rest-code-first"
                            file: "../rest-code-first.camel.yaml"
                          resources:
                            - "../Order.java"
                """;
        assertThat(CitrusTestChecks.validate(test, dir, "test/orders-api.citrus.it.yaml")).singleElement().asString()
                .startsWith("Line 10: resources: ../Order.java is not a file of the folder of the integration")
                .endsWith("Write Order.java.");
        assertThat(CitrusTestChecks.validate(test.replace("../Order.java", "Order.java"), dir,
                "test/orders-api.citrus.it.yaml")).isEmpty();
        // without the folder of the test, nothing is said
        assertThat(CitrusTestChecks.validate(test)).isEmpty();
    }

    @Test
    void theClientOfAnOpenapiAction() {
        // qwen4's test (the local-model benchmark, Dec 2026): the receiveResponse without client did not load
        String test = """
                name: orders-api-test
                variables:
                  - name: id
                    value: "ORD-1002"
                actions:
                  - openapi:
                      specification: "http://localhost:8080/openapi"
                      client: "http://localhost:8080"
                      sendRequest:
                        operation: "getOrder"
                  - openapi:
                      specification: "http://localhost:8080/openapi"
                      receiveResponse:
                        operation: "getOrder"
                        status: "200"
                """;
        assertThat(CitrusTestChecks.validate(test)).singleElement().asString()
                .isEqualTo("Line 13: an openapi action with receiveResponse needs client: next to specification, as"
                           + " each openapi action names its own; Citrus cannot load the test without it");
        String right = test.replace("      receiveResponse:",
                "      client: \"http://localhost:8080\"\n      receiveResponse:");
        assertThat(CitrusTestChecks.validate(right)).isEmpty();
        // qwen4's next test (cctest4): the request and the response in one openapi action did not load either
        String oneAction = """
                name: orders-api-test
                variables:
                  - name: id
                    value: ORD-1002
                actions:
                  - openapi:
                      specification: "http://localhost:8080/openapi"
                      client: "http://localhost:8080"
                      sendRequest:
                        operation: getOrder
                      receiveResponse:
                        operation: getOrder
                        status: "200"
                        schemaValidation: true
                """;
        assertThat(CitrusTestChecks.validate(oneAction)).singleElement().asString()
                .isEqualTo("Line 11: an openapi action does one thing: sendRequest and receiveResponse are each an"
                           + " openapi action of its own, with its own specification and client, such as - openapi:"
                           + " {specification: ..., client: ..., sendRequest: {operation: getOrder}} and then -"
                           + " openapi: {specification: ..., client: ..., receiveResponse: {operation: getOrder, status:"
                           + " 200}}");
    }
}
