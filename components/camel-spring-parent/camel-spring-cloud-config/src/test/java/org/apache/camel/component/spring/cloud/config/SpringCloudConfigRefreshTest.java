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
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.support.SecretRotationRetryPolicy;
import org.apache.camel.vault.SpringCloudConfigConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.cloud.config.client.ConfigClientProperties;
import org.springframework.cloud.config.client.ConfigServerConfigDataLocationResolver;
import org.springframework.context.ConfigurableApplicationContext;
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
    private volatile String requestAuthorization;
    private final AtomicInteger requests = new AtomicInteger();
    private int reloads;
    private int failReloads;

    @BeforeEach
    void setUp() throws Exception {
        server("""
                {"greeting": "server"}""");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            requestAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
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
        context.getVaultConfiguration().springConfig().setUris(serverUri());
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
    }

    private String serverUri() {
        return "http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort();
    }

    private static String basic(String credentials) {
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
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

    @ParameterizedTest
    @ValueSource(strings = { "startup", "${other}" })
    void failedRequestDoesNotReloadWhenTheServerHasTheStartupValue(String value) {
        status = 401;
        assertEquals("startup", function.apply("greeting"));

        status = 200;
        server("{\"greeting\": \"" + value + "\", \"other\": \"startup\"}");
        task.run();
        assertEquals(0, reloads, "the routes already use this value");

        server("""
                {"greeting": "changed"}""");
        task.run();
        assertEquals(1, reloads);
    }

    @Test
    void circularPlaceholderDoesNotStopTheCheck() {
        function.apply("greeting");
        server("""
                {"greeting": "${greeting}"}""");

        task.run();

        assertEquals(1, reloads);
    }

    @Test
    void clientThatCannotBeCreatedUsesTheEnvironment() {
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.cloud.config.tls.enabled", "true",
                        "spring.cloud.config.tls.trust-store", "file:target/does-not-exist.p12")));

        assertEquals("startup", function.apply("greeting"));
        task.run();

        assertEquals(0, requests.get());
        assertEquals(0, reloads);
        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, function::loadProperties);
        assertTrue(e.getMessage().contains("cannot create the client due to"), e.getMessage());
        assertNull(e.getCause());
    }

    @Test
    void failedRequestKeepsTheLastValueOfTheServer() {
        server("""
                {"greeting": "Hello ${name}"}""");
        assertEquals("Hello Camel", function.apply("greeting"));

        status = 500;
        task.run();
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
    void placeholdersDoNotRequestTheConfigurationEachTime() {
        for (int i = 0; i < 5; i++) {
            function.apply("greeting");
            function.apply("local");
        }
        assertEquals(1, requests.get());

        task.run();
        function.apply("greeting");
        assertEquals(2, requests.get(), "only the task asks again");
    }

    @Test
    void placeholdersDoNotWaitForAServerThatFails() {
        status = 500;
        assertEquals("startup", function.apply("greeting"));
        assertEquals("only-local", function.apply("local"));

        assertEquals(1, requests.get());
    }

    @Test
    void contextsDoNotShareTheValues() throws Exception {
        SpringCloudConfigPropertiesFunction otherFunction = new SpringCloudConfigPropertiesFunction();
        SpringCloudConfigReloadTriggerTask otherTask = new SpringCloudConfigReloadTriggerTask();
        AtomicInteger otherReloads = new AtomicInteger();
        try (DefaultCamelContext other = new DefaultCamelContext()) {
            other.getVaultConfiguration().springConfig().setRefreshEnabled(true);
            other.getVaultConfiguration().springConfig().setUris(serverUri());
            other.addService(new DefaultContextReloadStrategy() {
                @Override
                public void onReload(Object source) {
                    otherReloads.incrementAndGet();
                }
            });
            other.start();
            otherFunction.setCamelContext(other);
            otherFunction.setEnvironment(environment);
            other.getPropertiesComponent().addPropertiesFunction(otherFunction);
            otherTask.setCamelContext(other);

            function.apply("greeting");
            otherFunction.apply("greeting");
            server("""
                    {"greeting": "changed"}""");
            task.run();
            otherTask.run();
        }

        assertEquals(1, reloads);
        assertEquals(1, otherReloads.get(), "the check of the first context must not hide the change from the second");
    }

    @Test
    void propertyAddedAgainReloads() {
        function.apply("greeting");
        server("{}");
        task.run();
        // a reload for another reason would now use the startup value
        assertEquals("startup", function.apply("greeting"));

        server("""
                {"greeting": "server"}""");
        task.run();

        assertEquals(1, reloads);
        assertEquals("server", function.apply("greeting"));
    }

    @Test
    void nestedPlaceholdersAreResolvedFromTheServerFirst() {
        environment.getPropertySources().addFirst(new MapPropertySource("boot", Map.of("host", "old")));
        server("""
                {"url": "http://${host}/${added}/${name}/${missing:none}", "host": "new", "added": "${host}-2"}""");

        assertEquals("http://new/new-2/Camel/none", function.apply("url"));
    }

    @Test
    void relaxedNamesAreRefreshed() {
        server("""
                {"myApp.maxSize": "1"}""");
        assertEquals("1", function.apply("my-app.max-size"));

        server("""
                {"myApp.maxSize": "2"}""");
        task.run();

        assertEquals(1, reloads);
        assertEquals("2", function.apply("my-app.max-size"));
    }

    @Test
    void reloadStrategyThatThrowsIsNotTriedForever() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        context.removeService(context.hasService(ContextReloadStrategy.class));
        context.addService(new DefaultContextReloadStrategy() {
            @Override
            public boolean tryReload(Object source) {
                attempts.incrementAndGet();
                throw new IllegalStateException("Forced");
            }
        });
        function.apply("greeting");
        server("""
                {"greeting": "changed"}""");

        for (int i = 0; i < 20; i++) {
            task.run();
        }

        assertEquals(SecretRotationRetryPolicy.DEFAULT_MAX_RELOAD_ATTEMPTS, attempts.get());
    }

    @Test
    void environmentIsUsedWhenSpringCloudConfigIsDisabled() {
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.cloud.config.enabled", "false")));

        assertEquals("startup", function.apply("greeting"));
        task.run();

        assertEquals(0, requests.get());
        assertEquals(0, reloads);
    }

    @Test
    void springDefaultsAreTakenAsNotSet() {
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.application.name", "orders", "spring.profiles.active", "prod",
                        "spring.cloud.config.name", "application", "spring.cloud.config.profile", "default")));

        function.apply("greeting");

        assertEquals("/orders/prod", requestPath);
    }

    @Test
    void defaultProfileOfTheVaultIsTakenAsNotSet() {
        // as the starter copies the option to spring.cloud.config.profile
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.application.name", "orders", "spring.profiles.active", "prod")));
        context.getVaultConfiguration().springConfig().setProfile("default");

        function.apply("greeting");

        assertEquals("/orders/prod", requestPath);
    }

    @Test
    void credentialsOfSpringAreUsed() {
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.cloud.config.uri", serverUri(), "spring.cloud.config.username", "jack",
                        "spring.cloud.config.password", "pw", "spring.cloud.config.token", "spring-token")));

        function.apply("greeting");

        assertEquals(basic("jack:pw"), requestAuthorization);
        assertEquals("spring-token", requestToken);
    }

    @Test
    void credentialsOfSpringAreUsedForAListWithSpaces() {
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.cloud.config.uri",
                        serverUri() + ", http://localhost:8888",
                        "spring.cloud.config.username", "jack",
                        "spring.cloud.config.password", "pw")));
        context.getVaultConfiguration().springConfig().setUris(serverUri() + ", http://localhost:8888");

        function.apply("greeting");
        assertEquals(basic("jack:pw"), requestAuthorization);
    }

    @Test
    void urisAreTrimmedWithoutEnvironment() {
        function.setEnvironment(null);
        context.getVaultConfiguration().springConfig().setUris(" , " + serverUri());

        assertEquals("server", function.apply("greeting"));
    }

    @Test
    void settingsThatSpringBootResolvedAreUsedAndNotChanged() {
        // the server of spring.config.import is only in the bean
        ConfigClientProperties bean = springBean();
        context.getRegistry().bind(ConfigServerConfigDataLocationResolver.PROPERTIES_BEAN_NAME, bean);
        context.getVaultConfiguration().springConfig().setUris(new SpringCloudConfigConfiguration().getUris());
        context.getVaultConfiguration().springConfig().setLabel("v2");
        environment.getPropertySources().addFirst(new MapPropertySource(
                "boot", Map.of("spring.profiles.active", "prod")));

        assertEquals("server", function.apply("greeting"));

        assertEquals("/orders/prod/v2", requestPath);
        assertEquals(basic("jack:pw"), requestAuthorization);
        assertEquals("default", bean.getProfile());
        assertNull(bean.getLabel());
    }

    @Test
    void serverAndCredentialsOfSpringConfigImportAreUsed() {
        SpringApplication application = new SpringApplication(SpringCloudConfigRefreshTest.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (ConfigurableApplicationContext spring = application.run(
                "--spring.config.import=configserver:" + serverUri(), "--spring.application.name=orders",
                "--spring.profiles.active=prod", "--spring.cloud.config.username=jack",
                "--spring.cloud.config.password=pw")) {
            assertEquals("server", spring.getEnvironment().getProperty("greeting"));
            String name = ConfigServerConfigDataLocationResolver.PROPERTIES_BEAN_NAME;
            context.getRegistry().bind(name, spring.getBean(name));
            context.getVaultConfiguration().springConfig().setUris(new SpringCloudConfigConfiguration().getUris());
            function.setEnvironment(spring.getEnvironment());

            requestPath = null;
            requestAuthorization = null;
            server("""
                    {"greeting": "changed"}""");

            assertEquals("changed", function.apply("greeting"));
            assertEquals("/orders/prod", requestPath);
            assertEquals(basic("jack:pw"), requestAuthorization);
        }
    }

    @Test
    void credentialsOfTheVaultWinOverSpring() {
        context.getRegistry().bind(ConfigServerConfigDataLocationResolver.PROPERTIES_BEAN_NAME, springBean());
        context.getVaultConfiguration().springConfig().setUsername("camel");
        context.getVaultConfiguration().springConfig().setPassword("camel-pw");

        function.apply("greeting");

        assertEquals(basic("camel:camel-pw"), requestAuthorization);
    }

    @Test
    void credentialsOfSpringAreNotSentToAnotherServer() {
        ConfigClientProperties bean = springBean();
        bean.setUri(new String[] { "http://spring-server:8888" });
        bean.setToken("spring-token");
        bean.setHeaders(Map.of("authorization", "Bearer spring"));
        context.getRegistry().bind(ConfigServerConfigDataLocationResolver.PROPERTIES_BEAN_NAME, bean);

        assertEquals("server", function.apply("greeting"));

        assertEquals("/orders/default", requestPath);
        assertNull(requestAuthorization);
        assertNull(requestToken);
    }

    @Test
    void credentialsInTheVaultUriWinOverSpring() {
        context.getRegistry().bind(ConfigServerConfigDataLocationResolver.PROPERTIES_BEAN_NAME, springBean());
        context.getVaultConfiguration().springConfig().setUris(serverUri().replace("http://", "http://camel:uri-pw@"));

        function.apply("greeting");

        assertEquals(basic("camel:uri-pw"), requestAuthorization);
    }

    private ConfigClientProperties springBean() {
        ConfigClientProperties answer = new ConfigClientProperties(new StandardEnvironment());
        answer.setName("orders");
        answer.setUri(new String[] { serverUri() });
        answer.setUsername("jack");
        answer.setPassword("pw");
        return answer;
    }

    @Test
    void valuesAreMasked() {
        assertTrue(function.isSensitive(), "the values can be secrets, so they must not be logged");
    }

    @Test
    void notFoundIsReported() {
        function.setEnvironment(null);
        status = 404;

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class, () -> function.apply("greeting"));
        assertTrue(e.getMessage().contains("no configuration for the application, profile and label"), e.getMessage());
    }
}
