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
import java.util.List;
import java.util.Set;

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-27521: the mistakes of a Citrus test that are valid to the test schema and fail only when the test runs, each
 * from a test a local model wrote for a Kamelet itest.
 */
class CitrusRunTimeChecksTest {

    private static List<String> validate(String actions) {
        return CitrusTestChecks.validate("name: kamelet-test\nactions:\n" + actions);
    }

    /** The ftp test: "Unknown operator '=='". */
    @Test
    void aConditionWithAnOperatorCitrusDoesNotHave() {
        String repeat = """
                  - repeat:
                      until: "%s"
                      actions:
                        - echo:
                            message: "attempt ${i}"
                """;
        assertThat(validate(repeat.formatted("i == 3")))
                .containsExactly("Line 4: until: i == 3 uses ==, which a Citrus condition does not have (Unknown operator"
                                 + " when the test runs): it takes lt, lt=, gt, gt=, <, <=, >, >=, = (equal), and, or,"
                                 + " such as until: \"i = 3\"");
        assertThat(validate(repeat.formatted("i gt 2 && i lt 5")).get(0)).contains("uses &&,").endsWith(
                "such as until: \"i gt 2 and i lt 5\"");
        assertThat(validate(repeat.formatted("i != 3")).get(0)).endsWith("; for not equal, write lt or gt");
        // the operators of Citrus, and a validation matcher
        assertThat(validate(repeat.formatted("i = 3"))).isEmpty();
        assertThat(validate(repeat.formatted("i gt= 3 or i lt 1"))).isEmpty();
        assertThat(validate(repeat.formatted("@greaterThan(3)@"))).isEmpty();

        assertThat(validate("""
                  - iterate:
                      condition: "i <= 3 || false"
                      actions:
                        - echo:
                            message: "${i}"
                """)).singleElement().asString().startsWith("Line 4: condition: i <= 3 || false uses ||,");
    }

    /** The solr test: "Unable to create endpoint component with name 'httpClient'". */
    @Test
    void anEndpointTypeCitrusDoesNotHave() {
        String send = """
                  - send:
                      endpoint: "%s"
                      message:
                        body:
                          data: "hello"
                """;
        assertThat(validate(send.formatted("httpClient:http://localhost:8983/solr")))
                .singleElement().asString()
                .startsWith("Line 4: httpClient is not an endpoint type of Citrus (did you mean http?), so Citrus"
                            + " cannot create the endpoint httpClient:http://localhost:8983/solr (Unable to create"
                            + " endpoint component with name 'httpClient' when the test runs): an endpoint URI starts"
                            + " with its type, such as http://localhost:8080/orders, kafka:orders or jms:queue:orders,"
                            + " or is the name of an endpoint of endpoints:. The types are ")
                .contains("https, jms, jmx");
        // the schemes of Citrus, a named endpoint, and a variable
        for (String uri : List.of("https://localhost:8443/orders", "kafka:orders", "jms:queue:orders", "ws://localhost/x",
                "camel:direct:orders", "ordersTopic", "${endpoint}")) {
            assertThat(validate(send.formatted(uri))).as(uri).isEmpty();
        }
    }

    /** The postgres test: "Unknown variable 'CITRUS_TESTCONTAINERS_POSTGRESQL_...'". */
    @Test
    void aVariableTheContainerDoesNotSet() {
        String test = """
                  - testcontainers:
                      start:
                        %s
                  - echo:
                      message: "${%s}"
                """;
        assertThat(validate(test.formatted("kafka: {}", "CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVER")))
                .singleElement().asString()
                .startsWith("Line 7: ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVER} is not a variable of the kafka"
                            + " container (did you mean ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}?), so Citrus"
                            + " does not know it when the test runs (Unknown variable): it sets"
                            + " CITRUS_TESTCONTAINERS_KAFKA_ with HOST, ")
                .contains("BOOTSTRAP_SERVERS");
        // the variables of postgresql are named by its type, whatever its name
        assertThat(validate(test.formatted("postgresql: {name: postgres}", "CITRUS_TESTCONTAINERS_POSTGRES_HOST")))
                .containsExactly("Line 7: ${CITRUS_TESTCONTAINERS_POSTGRES_HOST} is not a variable of a container the"
                                 + " test starts before this action, so Citrus does not know it when the test runs"
                                 + " (Unknown variable): the containers started set CITRUS_TESTCONTAINERS_POSTGRESQL_*;"
                                 + " the variables of a container are named by its type, not by its name");
        assertThat(validate(test.formatted("postgresql: {name: postgres}", "CITRUS_TESTCONTAINERS_POSTGRESQL_URL")))
                .isEmpty();
        // those of a container: start by its name
        assertThat(validate(test.formatted("container: {name: my-db, image: \"mirror.gcr.io/library/redis:7\"}",
                "CITRUS_TESTCONTAINERS_MY_DB_HOST"))).isEmpty();
        assertThat(validate(test.formatted("container: {name: my-db, image: \"mirror.gcr.io/library/redis:7\"}",
                "CITRUS_TESTCONTAINERS_MY_DB_URL"))).singleElement().asString()
                .contains("is not a variable of the my-db container");
        // LocalStack sets a variable per service, which the catalog does not list
        assertThat(validate(test.formatted("localstack: {services: [S3]}", "CITRUS_TESTCONTAINERS_LOCALSTACK_S3_URL")))
                .isEmpty();
    }

    /**
     * The header and http tests: "Unknown segment-value for segment 'http' of variable expression 'http.server.port'".
     */
    @Test
    void aVariableTheTestDoesNotHaveYet(@TempDir Path project) throws Exception {
        Files.createDirectories(project.resolve("test"));
        Files.writeString(project.resolve("application.properties"), "http.server.port=8081\n");
        String test = """
                name: header-test
                variables:
                  - name: url
                    value: "http://localhost:${http.server.port}/headers"
                actions:
                  - echo:
                      message: "${url} ${citrus.test.name}"
                """;
        assertThat(CitrusTestChecks.validate(test, project, "test/header.citrus.it.yaml"))
                .containsExactly("Line 4: ${http.server.port} is not a variable of the test: Citrus reads it as the key"
                                 + " server.port of a variable http, which the test does not have (Unknown segment-value"
                                 + " when the test runs). ${...} in a test names a variable of the test (variables:,"
                                 + " createVariables), not a property of the integration; http.server.port is 8081 in"
                                 + " application.properties: write the value, or give it as a variable of the test in"
                                 + " variables:");

        // variables: are resolved when the test starts: a variable given later, or one a container sets
        assertThat(CitrusTestChecks.validate("""
                name: header-test
                variables:
                  - name: url
                    value: "http://localhost:${port}/headers"
                  - name: port
                    value: "8081"
                  - name: brokers
                    value: "${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}"
                actions:
                  - echo:
                      message: "${url} ${brokers}"
                """)).containsExactly(
                "Line 4: ${port} is set only later in the test, and Citrus resolves the variables: of the test in order"
                                      + " when the test starts, before any action: give port before this variable, or use"
                                      + " ${port} in the actions after the one that sets it",
                "Line 8: ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS} is set when the container starts, and Citrus"
                                                                                              + " resolves the variables: of the test when the"
                                                                                              + " test starts, before any action: use"
                                                                                              + " ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}"
                                                                                              + " in the actions after the one that starts the"
                                                                                              + " container, not in variables:");

        // in order, and the key of a variable the test has
        assertThat(CitrusTestChecks.validate("""
                name: header-test
                variables:
                  - name: port
                    value: "8081"
                  - name: url
                    value: "http://localhost:${port}/headers"
                  - name: order
                    value: '{"id": 1}'
                actions:
                  - echo:
                      message: "${url} ${order.id}"
                """)).isEmpty();
    }

    /** An echo-only test passed: it checks nothing. */
    @Test
    void aTestThatChecksNothing() {
        String note = "The test checks nothing: its actions only write to the log, wait, start or send, so it passes"
                      + " whatever the integration does. Add an action that checks a result, such as camel: {cli:"
                      + " {verify: {integration: \"<name>\", logMessage: \"...\"}}} (a line the integration logs),"
                      + " receive: (a message the integration sends) or http: receiveResponse: (the answer to a call)";
        String echo = "  - echo:\n      message: hello\n";
        String run = """
                  - camel:
                      cli:
                        run:
                          integration:
                            name: orders
                            file: ../orders.camel.yaml
                """;
        String send = """
                  - send:
                      endpoint: "kafka:orders"
                      message:
                        body:
                          data: "hello"
                """;
        String verify = """
                  - camel:
                      cli:
                        verify:
                          integration: orders
                          logMessage: "hello"
                """;
        assertThat(CitrusTestChecks.checksNothingNote("name: t\nactions:\n" + echo)).isEqualTo(note);
        assertThat(CitrusTestChecks.checksNothingNote("name: t\nactions:\n" + run + send + echo)).isEqualTo(note);
        assertThat(CitrusTestChecks.checksNothingNote("""
                name: t
                actions:
                  - sequential:
                      actions:
                        - echo:
                            message: hello
                """)).isEqualTo(note);
        assertThat(CitrusTestChecks.checksNothingNote("name: t\nactions:\n" + run + send + verify)).isEmpty();
        assertThat(CitrusTestChecks.checksNothingNote("""
                name: t
                actions:
                  - receive:
                      endpoint: "kafka:orders"
                      message:
                        body:
                          data: "hello"
                """)).isEmpty();
        assertThat(CitrusTestChecks.checksNothingNote("""
                name: t
                actions:
                  - waitFor:
                      http:
                        url: "http://localhost:8080/health"
                """)).isEmpty();

        // in the answer of the tools
        JsonObject result = AuthoringTools.validate(new ToolContext(), "test/t.citrus.it.yaml",
                "name: t\nactions:\n" + run + echo);
        assertThat(result.getString("message")).as(String.valueOf(result)).endsWith(note);
        result = AuthoringTools.validate(new ToolContext(), "test/t.citrus.it.yaml", "name: t\nactions:\n" + run + verify);
        assertThat(result.getString("message")).doesNotContain("checks nothing");
    }

    /**
     * q4v kafka-orders step 4: the run action starts the integration from its file, with no name, so Citrus names it
     * kafka-orders.camel; verify and stop named kafka-orders.camel.yaml, and the test failed with "Camel integration
     * 'kafka-orders.camel.yaml' not found".
     */
    @Test
    void anIntegrationNameThatIsNotTheNameOfTheRun() {
        String unnamed = """
                  - camel:
                      cli:
                        run:
                          integration:
                            file: ../kafka-orders.camel.yaml
                  - camel:
                      cli:
                        verify:
                          integration: %1$s
                          logMessage: "Fulfilment: 1 line(s) of ORD-2001"
                  - camel:
                      cli:
                        stop:
                          integration: %1$s
                """;
        String text = "integration: kafka-orders.camel.yaml is not an integration the test starts: the run action starts"
                      + " it as kafka-orders.camel, as a run takes its name from name:, else from the file name without"
                      + " its last extension, and Citrus finds the integration by that name only (Camel integration"
                      + " 'kafka-orders.camel.yaml' not found when the test runs): give the run action name: kafka-orders"
                      + " and use kafka-orders in each action that names the integration (or kafka-orders.camel, the"
                      + " name the run takes from the file)";
        assertThat(validate(unnamed.formatted("kafka-orders.camel.yaml")))
                .containsExactly("Line 11: " + text, "Line 16: " + text);
        // the name without the extensions is not the name of the run either
        assertThat(validate(unnamed.formatted("kafka-orders"))).hasSize(2)
                .allMatch(p -> p.contains("integration: kafka-orders is not an integration the test starts"));
        // the name Citrus gives the run
        assertThat(validate(unnamed.formatted("kafka-orders.camel"))).isEmpty();
        // another integration, which the test does not start: it may run already
        assertThat(validate(unnamed.formatted("billing"))).isEmpty();

        String named = unnamed.replace("file: ../kafka-orders.camel.yaml",
                "name: kafka-orders\n            file: ../kafka-orders.camel.yaml");
        assertThat(validate(named.formatted("kafka-orders"))).isEmpty();
        assertThat(validate(named.formatted("kafka-orders.camel.yaml"))).hasSize(2)
                .allMatch(p -> p.endsWith("the test runs): use kafka-orders in each action that names the integration"));
    }

    /**
     * q4v kafka-orders step 4: the test started Kafka with fixedPort: true, as the Citrus Kafka example does, while
     * camel infra run kafka was running: "Conflict. The container name "/camel-kafka" is already in use".
     */
    @Test
    void aFixedPortServiceThatCamelInfraRunsAlready() {
        String test = """
                name: t
                actions:
                  - camel:
                      infra:
                        run:
                          service: "kafka"
                          %s
                """;
        String note = "camel infra run kafka is running on this machine already, and this test starts kafka too, with"
                      + " fixedPort: true. Both use the container name camel-kafka and the same ports, so camel test run"
                      + " fails here at camel: infra: run (Docker: Conflict. The container name \"/camel-kafka\" is"
                      + " already in use). To run the test here, use the running kafka and leave out the camel: infra:"
                      + " run action, or stop it first with camel infra stop kafka.";
        assertThat(CitrusTestChecks.infraRunningNote(test.formatted("fixedPort: true"), Set.of("kafka"))).isEqualTo(note);
        assertThat(CitrusTestChecks.infraRunningNote(test.formatted("port: 9092"), Set.of("kafka")))
                .contains("with a fixed port.");
        // a free port and its own container name: no conflict
        assertThat(CitrusTestChecks.infraRunningNote(test.formatted("fixedPort: false"), Set.of("kafka"))).isEmpty();
        // not running, or another service
        assertThat(CitrusTestChecks.infraRunningNote(test.formatted("fixedPort: true"), Set.of())).isEmpty();
        assertThat(CitrusTestChecks.infraRunningNote(test.formatted("fixedPort: true"), Set.of("postgres"))).isEmpty();
        // the shipped example is valid: the note is for this machine only, not a problem of the test
        assertThat(CitrusTestChecks.validate(test.formatted("fixedPort: true"))).isEmpty();
    }
}
