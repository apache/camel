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
package org.apache.camel.component.clickup.util;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.component.clickup.ClickUpComponent;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.component.webhook.WebhookComponent;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * A support test class for ClickUp tests.
 */
public class ClickUpTestSupport extends CamelTestSupport {

    protected static final Long WORKSPACE_ID = 12345L;
    protected static final String AUTHORIZATION_TOKEN = "mock-authorization-token";
    protected static final String WEBHOOK_SECRET = "mock-webhook-secret";

    @RegisterExtension
    protected static AvailablePortFinder.Port port = AvailablePortFinder.find();

    private ClickUpMockRoutes mockRoutes;

    /**
     * Retrieves a response from a JSON file on classpath.
     *
     * @param  fileName the filename in the classpath
     * @param  clazz    the target class
     * @param  <T>      the type of the returned object
     * @return          the object representation of the JSON file
     */
    public static <T> T getJSONResource(String fileName, Class<T> clazz) {
        ObjectMapper mapper = JsonMapper.builder().build();
        try (InputStream stream = ClickUpTestSupport.class.getClassLoader().getResourceAsStream(fileName)) {
            return mapper.readValue(stream, clazz);
        } catch (IOException | JacksonException e) {
            throw new IllegalArgumentException("Unable to load file " + fileName, e);
        }
    }

    /**
     * Waits until the ClickUp mock API health endpoint responds with HTTP 200.
     */
    protected void waitForClickUpMockAPI() {
        Awaitility.await()
                .atMost(5, TimeUnit.SECONDS)
                .until(() -> {
                    HttpClient client = HttpClient.newBuilder().build();
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:" + port + "/clickup-api-mock/health")).GET().build();
                    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    return response.statusCode() == 200;
                });
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        final CamelContext context = super.createCamelContext();
        final ClickUpComponent component = new ClickUpComponent();

        context.addComponent("clickup", component);
        startHttpServer(context, getWebhookPort());

        return context;
    }

    /**
     * The port of the HTTP server of the webhook: any free port, as the mock API runs on the port of the test.
     */
    protected int getWebhookPort() {
        return 0;
    }

    /**
     * Starts an HTTP server for the platform-http routes of the context, and uses it for the webhooks.
     *
     * @param port the port to listen on, or 0 for any free port
     */
    public static void startHttpServer(CamelContext context, int port) throws Exception {
        VertxPlatformHttpServerConfiguration conf = new VertxPlatformHttpServerConfiguration();
        conf.setBindPort(port);
        context.addService(new VertxPlatformHttpServer(conf));
        context.getComponent("webhook", WebhookComponent.class).getConfiguration().setWebhookComponentName("platform-http");
    }

    protected ClickUpMockRoutes getMockRoutes() {
        if (mockRoutes == null) {
            mockRoutes = createMockRoutes();
        }
        return mockRoutes;
    }

    protected ClickUpMockRoutes createMockRoutes() {
        throw new UnsupportedOperationException();
    }

}
