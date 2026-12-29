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
package org.apache.camel.main.download;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Properties;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.component.platform.http.main.MainHttpServer;
import org.apache.camel.component.platform.http.main.ManagementHttpServer;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The HTTP server started implicitly for platform-http (camel.server.enabled is not set) uses the camel.server.*
 * settings.
 */
public class MainHttpServerFactoryTest {

    private DefaultCamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void shouldUseDefaultPortWithoutServerProperties() {
        MainHttpServerFactory.setupHttpServer(context, false);

        MainHttpServer server = context.hasService(MainHttpServer.class);
        assertNotNull(server);
        assertEquals(8080, server.getPort());
        assertEquals("0.0.0.0", server.getHost());
        assertEquals("/", server.getPath());
    }

    @Test
    void shouldApplyServerProperties() {
        Properties prop = new Properties();
        prop.put("camel.server.port", "9090");
        prop.put("camel.server.host", "localhost");
        prop.put("camel.server.path", "/api");
        prop.put("camel.server.max-body-size", "2048");
        context.getPropertiesComponent().setInitialProperties(prop);

        MainHttpServerFactory.setupHttpServer(context, false);

        MainHttpServer server = context.hasService(MainHttpServer.class);
        assertNotNull(server);
        assertEquals(9090, server.getPort());
        assertEquals("localhost", server.getHost());
        assertEquals("/api", server.getPath());
        assertEquals(2048L, server.getMaxBodySize());
    }

    @Test
    void shouldResolvePlaceholderInServerPort() {
        Properties prop = new Properties();
        prop.put("camel.server.port", "{{myPort}}");
        prop.put("myPort", "9191");
        context.getPropertiesComponent().setInitialProperties(prop);

        MainHttpServerFactory.setupHttpServer(context, false);

        MainHttpServer server = context.hasService(MainHttpServer.class);
        assertNotNull(server);
        assertEquals(9191, server.getPort());
    }

    @Test
    void shouldOverrideServerPropertiesWithJvmSystemProperties() {
        Properties prop = new Properties();
        prop.put("camel.server.host", "localhost");
        context.getPropertiesComponent().setInitialProperties(prop);

        System.setProperty("camel.server.host", "127.0.0.1");
        try {
            MainHttpServerFactory.setupHttpServer(context, false);
        } finally {
            System.clearProperty("camel.server.host");
        }

        MainHttpServer server = context.hasService(MainHttpServer.class);
        assertNotNull(server);
        assertEquals("127.0.0.1", server.getHost());
    }

    @Test
    void theRunSettingsOfAnotherRunDoNotChangeThePort() throws Exception {
        // another run in the same folder writes its port to .camel-jbang/camel-jbang-run.properties (CAMEL-26930)
        withRunSettings("camel.server.port=7777\n", settings -> {
            setServerPort(9090);

            MainHttpServerFactory.setupHttpServer(context, false);

            assertEquals(9090, context.hasService(MainHttpServer.class).getPort());
        });
    }

    @Test
    void thePortOfAContractFirstRestIsKeptForTheExport() throws Exception {
        // camel export runs silently with the components as stubs, where a contract-first rest-dsl only resolves
        // rest-openapi and not platform-http (CAMEL-28993)
        withRunSettings("camel.main.name=demo\n", settings -> {
            Properties prop = new Properties();
            prop.put("camel.server.port", "{{myPort}}");
            prop.put("myPort", "9191");
            context.getPropertiesComponent().setInitialProperties(prop);
            context.addService(noDownloads());

            new DependencyDownloaderComponentResolver(context, "*", true, false).resolveComponent("rest-openapi", context);

            assertEquals(List.of("camel.main.name=demo", "camel.server.port=9191"), Files.readAllLines(settings));
            assertNull(context.hasService(MainHttpServer.class));
        });
    }

    @Test
    void shouldNotStartServerWhenSilent() {
        Properties prop = new Properties();
        prop.put("camel.server.port", "9090");
        context.getPropertiesComponent().setInitialProperties(prop);

        MainHttpServerFactory.setupHttpServer(context, true);

        assertNull(context.hasService(MainHttpServer.class));
    }

    @Test
    void theRoutesAreNotServedByTheManagementServer() throws Exception {
        // camel run --observe or --console, with camel.server.port in application.properties (CAMEL-28976, CAMEL-28977)
        int port = freePort();
        setServerPort(port);
        ManagementHttpServer management = addManagementServer(0);
        MainHttpServerFactory.onPlatformHttpComponent(context, false);
        assertNull(context.hasService(MainHttpServer.class), "no route needs the HTTP server yet");

        context.addRoutes(helloRoute());
        context.start();

        MainHttpServer server = context.hasService(MainHttpServer.class);
        assertNotNull(server);
        assertEquals(port, server.getPort());
        assertEquals("Hello", get(port));
        assertFalse(management.getRouter().getRoutes().stream().anyMatch(r -> "/hello".equals(r.getPath())),
                "the route is not on the management server");
    }

    @Test
    void theRoutesAreAddedLaterWithAManagementServer() throws Exception {
        // camel run --observe --dev: a run without an HTTP route gets one when the route is reloaded
        int port = freePort();
        setServerPort(port);
        addManagementServer(0);
        MainHttpServerFactory.onPlatformHttpComponent(context, false);
        context.start();
        // the developer console asks for the port of the engine, which is the one of the management server so far
        context.getComponent("platform-http", PlatformHttpComponent.class).getEngine().getServerPort();

        context.addRoutes(helloRoute());

        assertEquals("Hello", get(port));
    }

    @Test
    void theManagementServerServesTheRoutesOnTheSamePort() throws Exception {
        // camel run --console: both servers use port 8080 by default
        int port = freePort();
        setServerPort(port);
        addManagementServer(port);
        MainHttpServerFactory.onPlatformHttpComponent(context, false);

        context.addRoutes(helloRoute());
        context.start();

        assertNull(context.hasService(MainHttpServer.class));
        assertEquals("Hello", get(port));
    }

    @Test
    void theHttpServerIsNotStartedForTheManagementServerOnly() throws Exception {
        setServerPort(freePort());
        addManagementServer(0);
        MainHttpServerFactory.onPlatformHttpComponent(context, false);

        context.getEndpoint("direct:start");
        context.start();

        assertNull(context.hasService(MainHttpServer.class));
    }

    private void setServerPort(int port) {
        Properties prop = new Properties();
        prop.put("camel.server.port", Integer.toString(port));
        context.getPropertiesComponent().setInitialProperties(prop);
    }

    private ManagementHttpServer addManagementServer(int port) throws Exception {
        ManagementHttpServer management = new ManagementHttpServer();
        management.setCamelContext(context);
        management.setPort(port);
        context.addService(management, true, true);
        return management;
    }

    private static RouteBuilder helloRoute() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/hello").setBody(constant("Hello"));
            }
        };
    }

    private static String get(int port) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/hello"))
                    .timeout(Duration.ofSeconds(20)).build();
            return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    /**
     * Runs the test with the given content of .camel-jbang/camel-jbang-run.properties, and restores the file.
     */
    private static void withRunSettings(String content, RunSettingsTest test) throws Exception {
        Path settings = Path.of(".camel-jbang", "camel-jbang-run.properties");
        Path backup = Files.exists(settings) ? Files.createTempFile("run-settings", ".properties") : null;
        if (backup != null) {
            Files.copy(settings, backup, StandardCopyOption.REPLACE_EXISTING);
        }
        boolean created = Files.notExists(settings.getParent());
        Files.createDirectories(settings.getParent());
        Files.writeString(settings, content);
        try {
            test.run(settings);
        } finally {
            if (backup != null) {
                Files.move(backup, settings, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.deleteIfExists(settings);
                if (created) {
                    Files.deleteIfExists(settings.getParent());
                }
            }
        }
    }

    @FunctionalInterface
    private interface RunSettingsTest {
        void run(Path settings) throws Exception;
    }

    private static DependencyDownloader noDownloads() {
        return (DependencyDownloader) Proxy.newProxyInstance(MainHttpServerFactoryTest.class.getClassLoader(),
                new Class<?>[] { DependencyDownloader.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "NoDownloads";
                    default -> method.getReturnType() == boolean.class ? Boolean.FALSE : null;
                });
    }
}
