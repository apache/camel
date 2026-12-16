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

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28417: a variable of a Citrus test in a file that Camel reads itself reaches the integration as is: in both
 * Kafka tests of a benchmark Camel failed with "Invalid url in bootstrap.servers:
 * ${CITRUS_TESTCONTAINERS_REDPANDA_BOOTSTRAP_SERVERS}".
 */
class CitrusVariableChecksTest {

    private static final DefaultCamelCatalog CATALOG = new DefaultCamelCatalog();

    @Test
    void aCitrusVariableInARouteIsAnError(@TempDir Path dir) {
        String route = """
                - from:
                    uri: timer:tick
                    steps:
                      - to:
                          uri: kafka:orders
                          parameters:
                            brokers: "${CITRUS_TESTCONTAINERS_REDPANDA_BOOTSTRAP_SERVERS}"
                """;

        assertThat(SourceValidator.validate("orders.camel.yaml", route, CATALOG, null, dir)).singleElement()
                .asString()
                .startsWith("Line 7: ${CITRUS_TESTCONTAINERS_REDPANDA_BOOTSTRAP_SERVERS} is a variable of a Citrus test,"
                            + " which Camel does not resolve in a route")
                .contains("{{redpanda.bootstrap.servers}}");
        assertThat(SourceValidator.validate("orders.camel.yaml", route.replace(
                "\"${CITRUS_TESTCONTAINERS_REDPANDA_BOOTSTRAP_SERVERS}\"", "\"{{redpanda.bootstrap.servers}}\""),
                CATALOG, null, dir)).isEmpty();
    }

    @Test
    void aCitrusVariableInAJavaOrXmlRouteIsAnError() {
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class Orders extends RouteBuilder {
                    @Override
                    public void configure() {
                        from("timer:tick").to("kafka:orders?brokers=${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}");
                    }
                }
                """;
        assertThat(SourceValidator.validate("Orders.java", java, CATALOG, null))
                .anySatisfy(m -> assertThat(m).startsWith("Line 6: ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}"));
    }

    /**
     * In a properties file the variable is a note, not an error: the test that gives the file to its run action, whose
     * variables Citrus then resolves, may be written after it.
     */
    @Test
    void aCitrusVariableInAPropertiesFileIsANote(@TempDir Path dir) throws Exception {
        String properties = "camel.component.kafka.brokers=${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}\n";

        assertThat(SourceValidator.validate("application.properties", properties, CATALOG, null, dir)).isEmpty();
        assertThat(CitrusVariableChecks.notes("application.properties", properties, dir)).singleElement().asString()
                .startsWith("Line 1: ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS} is a variable of a Citrus test,"
                            + " which Camel does not resolve in a properties file it loads itself")
                .contains("Set camel.component.kafka.brokers from the test instead");

        // a test gives the file to its run action: Citrus resolves its variables
        Files.createDirectories(dir.resolve("test"));
        Files.writeString(dir.resolve("test/orders.citrus.it.yaml"), """
                name: orders-test
                actions:
                  - camel:
                      cli:
                        run:
                          integration:
                            file: ../orders.camel.yaml
                            systemProperties:
                              file: "../application.properties"
                """);
        assertThat(CitrusVariableChecks.notes("application.properties", properties, dir)).isEmpty();
        assertThat(CitrusVariableChecks.notes("other.properties", properties, dir)).isNotEmpty();
    }

    @Test
    void theWriteOfAPropertiesFileWithACitrusVariableHasTheNote(@TempDir Path dir) throws Exception {
        JsonObject result = AuthoringTools.writeFile(new ToolContext(), dir, "application.properties",
                "camel.component.kafka.brokers=${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS}\n", true);

        assertThat(dir.resolve("application.properties")).exists();
        assertThat((JsonArray) result.get("notes")).singleElement().asString()
                .startsWith("Line 1: ${CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS} is a variable of a Citrus test");
    }
}
