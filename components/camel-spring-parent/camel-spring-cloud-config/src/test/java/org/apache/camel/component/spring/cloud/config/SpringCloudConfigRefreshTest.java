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
package org.apache.camel.component.spring.cloud.config;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.support.SecretRotationRetryPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * On Spring Boot the properties function has the Spring environment, which keeps the values from startup.
 */
public class SpringCloudConfigRefreshTest {

    private final SpringCloudConfigPropertiesFunction function = new SpringCloudConfigPropertiesFunction();
    private final SpringCloudConfigReloadTriggerTask task = new SpringCloudConfigReloadTriggerTask();
    private DefaultCamelContext context;
    private StandardEnvironment environment;
    private HttpServer server;
    // the Config Server returns the property source with the highest precedence first
    private volatile String propertySources;
    private volatile int status = 200;
    private volatile String requestPath;
    private volatile String requestToken;
    private int reloads;
    private int failReloads;

    @BeforeEach
    void setUp() throws Exception {
        SpringConfigRemaindersCache.get().clear();
        server("""
                {"greeting": "server"}""");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requestPath = exchange.getRequestURI().getPath();
            requestToken = exchange.getRequestHeaders().getFirst("X-Config-Token");
            byte[] body = ("{\"name\": \"test\", \"profiles\": [\"default\"], \"propertySources\": [" + propertySources + "]}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        context = new DefaultCamelContext();
        context.getVaultConfiguration().springConfig().setRefreshEnabled(true);
        context.getVaultConfiguration().springConfig().setUris(
                "http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort());
        ContextReloadStrategy reload = new DefaultContextReloadStrategy() {
            @Override
            public void onReload(Object source) {
                reloads++;
                if (reloads <= failReloads) {
                    // as a reload where the placeholder is resolved, but a route then fails to start
                    function.apply("greeting");
                    throw new IllegalStateException("Forced");
                }
            }
        };
        context.addService(reload);
        context.start();

        environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource(
                "startup", Map.of("greeting", "startup", "local", "only-local", "name", "Camel")));
        function.setCamelContext(context);
        function.setEnvironment(environment);
        context.getPropertiesComponent().addPropertiesFunction(function);
        task.setCamelContext(context);
    }

    @AfterEach
    void tearDown() throws IOException {
        context.close();
        server.stop(0);
        SpringConfigRemaindersCache.get().clear();
    }

    /** Sets the property sources of the server, each as a JSON object, the highest precedence first. */
    private void server(String... sources) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sources.length; i++) {
            sb.append(i > 0 ? "," : "").append("{\"name\": \"s").append(i).append("\", \"source\": ").append(sources[i])
                    .append("}");
        }
        propertySources = sb.toString();
    }

    @Test
    void environmentIsUsedWhenRefreshIsDisabled() {
        context.getVaultConfiguration().springConfig().setRefreshEnabled(false);

        assertEquals("startup", function.apply("greeting"));
    }

    @Test
    void environmentIsUsedWithoutCamelContext() {
        // the early resolution on Spring Boot
        function.setCamelContext(null);

        assertEquals("startup", function.apply("greeting"));
    }

    @Test
    void serverIsAskedBeforeEnvironmentWhenRefreshIsEnabled() {
        assertEquals("server", function.apply("greeting"));
        assertEquals("only-local", function.apply("local"));
    }

    @Test
    void placeholdersInServerValueAreResolved() {
        server("""
                {"greeting": "Hello ${name}"}""");

        assertEquals("Hello Camel", function.apply("greeting"));
        task.run();
        assertEquals(0, reloads);
    }

    @Test
    void changedValueReloadsOnce() {
        function.apply("greeting");
        task.run();
        assertEquals(0, reloads, "nothing has changed");

        server("""
                {"greeting": "changed"}""");
        task.run();
        task.run();

        assertEquals(1, reloads);
        assertEquals("changed", function.apply("greeting"));
    }

    @Test
    void severalChangedValuesReloadOnce() {
        server("""
                {"a": "1", "b": "1"}""");
        function.apply("a");
        function.apply("b");

        server("""
                {"a": "2", "b": "2"}""");
        task.run();

        assertEquals(1, reloads);
    }

    @Test
    void overriddenAndNumericValuesAreNotAChange() {
        server("""
                {"greeting": 2}""", """
                {"greeting": 1}""");

        assertEquals("2", function.apply("greeting"));
        task.run();

        assertEquals(0, reloads);
    }

    @Test
    void failedRequestUsesTheStartupValueUntilTheServerAnswers() {
        status = 401;

        assertEquals("startup", function.apply("greeting"));
        task.run();
        assertEquals(0, reloads);

        status = 200;
        task.run();
        assertEquals(1, reloads);
        assertEquals("server", function.apply("greeting"));
    }

    @Test
    void failedRequestKeepsTheLastValueOfTheServer() {
        server("""
                {"greeting": "Hello ${name}"}""");
        assertEquals("Hello Camel", function.apply("greeting"));

        status = 500;
        assertEquals("Hello Camel", function.apply("greeting"));

        status = 200;
        task.run();
        assertEquals(0, reloads, "the value is the same as before the failure");
    }

    @Test
    void failedReloadIsTriedAgain() {
        function.apply("greeting");
        failReloads = 2;
        server("""
                {"greeting": "changed"}""");

        for (int i = 0; i < 5; i++) {
            task.run();
        }

        assertEquals(3, reloads, "two failures, and then one that succeeds");
    }

    @Test
    void failedReloadIsNotTriedForever() {
        function.apply("greeting");
        failReloads = Integer.MAX_VALUE;
        server("""
                {"greeting": "changed"}""");

        for (int i = 0; i < 20; i++) {
            task.run();
        }
        assertEquals(SecretRotationRetryPolicy.DEFAULT_MAX_RELOAD_ATTEMPTS, reloads);

        server("""
                {"greeting": "changed again"}""");
        task.run();
        assertEquals(SecretRotationRetryPolicy.DEFAULT_MAX_RELOAD_ATTEMPTS + 1, reloads);
    }

    @Test
    void propertyAddedToTheServerReloads() {
        assertEquals("only-local", function.apply("local"));
        task.run();
        assertEquals(0, reloads);

        server("""
                {"local": "server"}""");
        task.run();

        assertEquals(1, reloads);
        assertEquals("server", function.apply("local"));
    }

    @Test
    void propertyRemovedFromTheServerDoesNotReload() {
        function.apply("greeting");
        server("{}");
        task.run();

        assertEquals(0, reloads);
    }

    @Test
    void sameApplicationAndProfilesAsSpringBootAreRequested() {
        // not as system properties, which every environment has
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.application.name", "orders", "spring.profiles.active", "prod,eu")));

        function.apply("greeting");
        assertEquals("/orders/prod,eu", requestPath);

        requestPath = null;
        task.run();
        assertEquals("/orders/prod,eu", requestPath, "the task must compare with the same configuration");
    }

    @Test
    void springCloudConfigOptionsWinOverTheApplication() {
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.application.name", "orders", "spring.profiles.active", "prod",
                        "spring.cloud.config.name", "shop", "spring.cloud.config.profile", "test",
                        "spring.cloud.config.label", "v1")));

        function.apply("greeting");

        assertEquals("/shop/test/v1", requestPath);
    }

    @Test
    void vaultOptionsWinOverTheEnvironment() {
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.profiles.active", "prod", "spring.cloud.config.label", "v1")));
        context.getVaultConfiguration().springConfig().setProfile("test");
        context.getVaultConfiguration().springConfig().setLabel("v2");
        context.getVaultConfiguration().springConfig().setToken("secret");

        function.apply("greeting");

        assertEquals("/application/test/v2", requestPath, "the default application of Spring Boot");
        assertEquals("secret", requestToken);
    }

    @Test
    void serverIsUsedWithoutEnvironment() {
        // Camel Main
        function.setEnvironment(null);
        context.getVaultConfiguration().springConfig().setRefreshEnabled(false);

        assertEquals("server", function.apply("greeting"));
        assertNull(function.apply("unknown"));
        assertEquals("/" + context.getName() + "/default", requestPath);
    }

    @Test
    void failedRequestFailsWithoutEnvironment() {
        function.setEnvironment(null);
        status = 401;

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, () -> function.apply("greeting"));
        assertEquals("Cannot retrieve any config data from Spring Config: HTTP status 401 for property greeting",
                e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://jack:s3cret@127.0.0.1:1", "http://jack:s3/cret@127.0.0.1:1", "http:/jack:s3cret@127.0.0.1:1",
            "jack:s3cret@127.0.0.1:1" })
    void failureDoesNotRevealThePassword(String uri) {
        function.setEnvironment(null);
        context.getVaultConfiguration().springConfig().setUris(uri);

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, () -> function.apply("greeting"));
        assertFalse(e.getMessage().contains("s3"), e.getMessage());
        assertFalse(e.getMessage().contains("cret"), e.getMessage());
        assertNull(e.getCause());
    }

    @Test
    void changeSeenByAPlaceholderBeforeTheTaskReloads() {
        function.apply("greeting");
        server("""
                {"greeting": "changed"}""");
        // such as a route that resolves the placeholder for each message
        function.apply("greeting");

        task.run();
        task.run();

        assertEquals(1, reloads);
    }

    @Test
    void notFoundIsReported() {
        function.setEnvironment(null);
        status = 404;

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, () -> function.apply("greeting"));
        assertTrue(e.getMessage().contains("no configuration for the application, profile and label"), e.getMessage());
    }
}
