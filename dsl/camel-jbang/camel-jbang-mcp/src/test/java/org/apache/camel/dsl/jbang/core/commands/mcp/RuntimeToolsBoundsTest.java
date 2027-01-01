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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.cli.connector.DefaultCliConnectorFactory;
import org.apache.camel.cli.connector.LocalCliConnector;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.CliConnectorFactory;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The output bounds of the runtime tools against a running integration: a CamelContext with the CLI connector in this
 * JVM, so the bounds apply to what the consoles write, and each argument of a tool reaches the shared tool under its
 * name.
 * <p>
 * Isolated because it changes {@code user.home}, where the connector and the tools exchange their files.
 */
@Isolated
class RuntimeToolsBoundsTest {

    private static final long PID = ProcessHandle.current().pid();

    @TempDir
    Path home;

    private String userHome;
    private Path cliHome;
    private CamelContext context;
    private LocalCliConnector connector;
    private final RuntimeTools tools = new RuntimeTools();

    @BeforeEach
    void useTheTemporaryHome() {
        userHome = System.getProperty("user.home");
        cliHome = CommandLineHelper.getHomeDir();
        System.setProperty("user.home", home.toString());
        CommandLineHelper.useHomeDir(home.toString());
        tools.runtimeService = new RuntimeService() {
            @Override
            public ProcessInfo findSingleProcess(String nameOrPid) {
                // the integration of the test runs in this JVM, which the real lookup never finds
                return new ProcessInfo(PID, "shop", "shop");
            }
        };
    }

    @AfterEach
    void stop() {
        try {
            if (connector != null) {
                connector.stop();
            }
            if (context != null) {
                context.stop();
            }
        } finally {
            System.setProperty("user.home", userHome);
            CommandLineHelper.useHomeDir(cliHome.toString());
        }
    }

    private void start() throws Exception {
        context = new DefaultCamelContext();
        // only the connector of the test, which polls faster
        DefaultCliConnectorFactory disabled = new DefaultCliConnectorFactory();
        disabled.setEnabled(false);
        context.getCamelContextExtension().addContextPlugin(CliConnectorFactory.class, disabled);
        context.setBacklogTracing(true);
        context.getPropertiesComponent().addInitialProperty("shop.one", "1");
        context.getPropertiesComponent().addInitialProperty("shop.two", "2");
        context.getPropertiesComponent().addInitialProperty("other", "3");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:orders").routeId("orders").to("direct:stock");
                from("direct:stock").routeId("stock").setHeader("stock", constant("ok"));
            }
        });
        context.start();
        connector = new LocalCliConnector(new DefaultCliConnectorFactory());
        connector.setCamelContext(context);
        connector.start();
        connector.updateDelay(100);
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> tools.camel_runtime_endpoints("shop", null, null).containsKey("endpoints"));
    }

    @Test
    void theEndpointsAndThePropertiesOfTheIntegration() throws Exception {
        start();

        // as the route has it; the integration has direct://orders
        JsonObject orders = tools.camel_runtime_endpoints("shop", "direct:orders", null);
        assertThat(entries(orders, "endpoints")).isNotEmpty()
                .allSatisfy(e -> assertThat(e.getString("uri")).isEqualTo("direct://orders"));
        JsonObject one = tools.camel_runtime_endpoints("shop", null, 1);
        assertThat(entries(one, "endpoints")).hasSize(1);
        assertThat(one.getString("note")).contains("first 1 of ");

        JsonObject shop = tools.camel_runtime_properties("shop", "shop.*", null);
        assertThat(entries(shop, "properties")).extracting(e -> e.getString("key"))
                .containsExactlyInAnyOrder("shop.one", "shop.two");
        assertThat(entries(tools.camel_runtime_properties("shop", "shop.*", 1), "properties")).hasSize(1);
    }

    @Test
    void theServices() throws Exception {
        // the status as the connector writes it, as no route of the test uses a service
        Files.createDirectories(CommandLineHelper.getCamelDir());
        JsonObject status = new JsonObject(
                Map.of("services", Map.of("services", List.of(
                        Map.of("component", "sql"), Map.of("component", "kafka", "routeId", "a"),
                        Map.of("component", "kafka", "routeId", "b")))));
        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"), status.toJson());

        JsonObject kafka = tools.camel_runtime_services("shop", "kafka", 1);
        assertThat(entries(kafka, "services")).extracting(e -> e.getString("routeId")).containsExactly("a");
        assertThat(kafka.getString("note")).contains("first 1 of 2 services");
    }

    @Test
    void theLatestTracesWithTheirBodiesCut() throws Exception {
        start();
        try (ProducerTemplate template = context.createProducerTemplate()) {
            template.sendBody("direct:orders", "x".repeat(100));
            // a Map is traced as text and as JSON
            template.sendBody("direct:orders", Map.of("sku", "y".repeat(100)));
        }

        JsonObject all = tools.camel_runtime_trace_dump("shop", null, null);
        List<JsonObject> steps = entries(all, "traces");
        assertThat(steps).hasSizeGreaterThan(3);
        assertThat(all.toJson()).contains("x".repeat(100)).contains("\"json\":{\"sku\"");

        // different numbers, so they cannot be taken for each other
        for (JsonObject cut : List.of(tools.camel_runtime_trace_dump("shop", 3, 20),
                tools.camel_runtime_trace("shop", "dump", 3, 20))) {
            assertThat(entries(cut, "traces")).extracting(e -> e.getLong("uid"))
                    .containsExactlyElementsOf(
                            steps.subList(steps.size() - 3, steps.size()).stream().map(e -> e.getLong("uid")).toList());
            assertThat(cut.toJson()).contains("Body clipped after 20 chars").doesNotContain("y".repeat(21))
                    .doesNotContain("\"json\":");
        }
    }

    @Test
    void theThreadsByName() throws Exception {
        start();

        assertThat(tools.camel_runtime_thread_dump("shop", null, null, null).toJson()).contains("\"stackTrace\"");
        JsonObject camel = tools.camel_runtime_thread_dump("shop", "Camel*", 1, false);
        assertThat(entries(camel, "threads")).hasSize(1)
                .allSatisfy(t -> assertThat(t.getString("name")).startsWith("Camel"));
        assertThat(camel.toJson()).doesNotContain("\"stackTrace\"");
    }

    @Test
    void aBoundDoesNotShowAPartOfASecretThatIsRedacted() throws Exception {
        redact();
        start();
        try (ProducerTemplate template = context.createProducerTemplate()) {
            template.sendBody("direct:orders", "card PIN-12345678 " + "x".repeat(50));
        }

        // as the server answers: the interceptor redacts what the tool returns. The cut is inside the secret
        JsonObject whole = tools.camel_runtime_trace_dump("shop", null, null);
        tools.redactor.redactStructured(whole);
        assertThat(whole.toJson()).doesNotContain("PIN-1");
        JsonObject cut = tools.camel_runtime_trace_dump("shop", null, 12);
        tools.redactor.redactStructured(cut);
        assertThat(cut.toJson()).contains("Body clipped").doesNotContain("PIN-1");
    }

    @Test
    void aFilterDoesNotTellWhatARedactedSecretIs() throws Exception {
        redact();
        Files.createDirectories(CommandLineHelper.getCamelDir());
        JsonObject status = new JsonObject(
                Map.of("endpoints", Map.of("endpoints", List.of(Map.of("uri", "ftp://host?password=hunter2&passive=true")))));
        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"), status.toJson());

        for (String guess : List.of("hunter2", "password=h", "*password=hunter*", ".*password=h.*")) {
            assertThat(entries(tools.camel_runtime_endpoints("shop", guess, null), "endpoints")).as(guess).isEmpty();
        }
        assertThat(entries(tools.camel_runtime_endpoints("shop", "ftp:host", null), "endpoints")).hasSize(1);
    }

    private void redact() {
        McpSecurityConfig config = new McpSecurityConfig();
        config.enabled = true;
        config.redactionEnabled = true;
        config.redactionPatterns = Optional.of("PIN-\\d{8}");
        tools.redactor = new McpSecretRedactor();
        tools.redactor.config = config;
    }

    private static List<JsonObject> entries(JsonObject answer, String list) {
        return ((JsonArray) answer.get(list)).stream().map(JsonObject.class::cast).toList();
    }
}
