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
package org.apache.camel.component.platform.http.plugin;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.component.platform.http.spi.PlatformHttpPluginRegistry;
import org.apache.camel.support.ResolverHelper;
import org.jolokia.json.JSONArray;
import org.jolokia.json.JSONObject;
import org.jolokia.json.JSONStructure;
import org.jolokia.json.parser.JSONParser;
import org.jolokia.server.core.config.ConfigKey;
import org.jolokia.server.core.http.HttpRequestHandler;
import org.jolokia.server.core.request.ProcessingParameters;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DefaultJolokiaPlatformHttpPluginTest extends ContextTestSupport {

    @Test
    public void jolokiaPlatformHttpPluginContextTest() throws Exception {
        PlatformHttpPluginRegistry registry = resolvePlatformHttpPluginRegistry();
        Assertions.assertNotNull(registry);
        DefaultJolokiaPlatformHttpPlugin plugin = registry
                .resolvePluginById("jolokia", DefaultJolokiaPlatformHttpPlugin.class).orElseThrow();
        Assertions.assertNotNull(plugin);
        HttpRequestHandler handler = plugin.getJolokiaRequestHandler();

        JSONStructure json = handler.handleGetRequest("", "/", new ProcessingParameters(new HashMap<>()));

        JSONParser parser = new JSONParser();
        JSONObject responseBody = (JSONObject) parser.parse(json.toJSONString());

        JSONObject value = (JSONObject) responseBody.get("value");
        String agentVersion = (String) value.get("agent");

        JSONObject request = (JSONObject) responseBody.get("request");
        String type = (String) request.get("type");

        assertEquals("version", type);
        assertNotNull(agentVersion, "There should be an agent version");
    }

    @Test
    void jolokiaPlatformHttpPluginCheckAccessTest() {
        PlatformHttpPluginRegistry registry = resolvePlatformHttpPluginRegistry();
        DefaultJolokiaPlatformHttpPlugin plugin = registry
                .resolvePluginById("jolokia", DefaultJolokiaPlatformHttpPlugin.class).orElseThrow();
        HttpRequestHandler handler = plugin.getJolokiaRequestHandler();

        assertDoesNotThrow(
                () -> handler.checkAccess("http", "localhost", new String[] { "127.0.0.1" }, null, null));
    }

    @Test
    void jolokiaPlatformHttpPluginVertxHandlerTest() throws Exception {
        PlatformHttpPluginRegistry registry = resolvePlatformHttpPluginRegistry();
        DefaultJolokiaPlatformHttpPlugin plugin = registry
                .resolvePluginById("jolokia", DefaultJolokiaPlatformHttpPlugin.class).orElseThrow();

        Vertx vertx = Vertx.vertx();
        try {
            // mount the handler as the management server of Camel Main does
            Router router = Router.router(vertx);
            Route jolokia = router.route("/observe/jolokia/*");
            jolokia.method(HttpMethod.GET).method(HttpMethod.POST).handler(BodyHandler.create(false));
            @SuppressWarnings("unchecked")
            Handler<RoutingContext> handler = (Handler<RoutingContext>) plugin.getHandler();
            jolokia.blockingHandler(handler);

            HttpServer server = vertx.createHttpServer().requestHandler(router).listen(0)
                    .toCompletionStage().toCompletableFuture().get(30, TimeUnit.SECONDS);
            String base = "http://localhost:" + server.actualPort() + "/observe/jolokia";

            try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build()) {
                // a GET request
                HttpResponse<String> response = client.send(
                        HttpRequest.newBuilder(URI.create(base + "/version")).timeout(Duration.ofSeconds(30)).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                JSONObject body = parse(response.body());
                assertEquals(200, ((Number) body.get("status")).intValue(), response.body());
                assertEquals("version", ((JSONObject) body.get("request")).get("type"));
                assertNotNull(((JSONObject) body.get("value")).get("agent"));

                // a GET request with a processing parameter, which must reach Jolokia
                response = client.send(
                        HttpRequest.newBuilder(URI.create(base + "/version?" + ConfigKey.INCLUDE_REQUEST.getKeyValue()
                                                          + "=false"))
                                .timeout(Duration.ofSeconds(30)).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                body = parse(response.body());
                assertEquals(200, ((Number) body.get("status")).intValue(), response.body());
                assertFalse(body.containsKey("request"), "The request should not be included: " + response.body());
                assertTrue(body.containsKey("value"), response.body());

                // a POST request
                response = client.send(
                        HttpRequest.newBuilder(URI.create(base + "/"))
                                .timeout(Duration.ofSeconds(30))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString("{\"type\":\"version\"}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                body = parse(response.body());
                assertEquals(200, ((Number) body.get("status")).intValue(), response.body());
                assertEquals("version", ((JSONObject) body.get("request")).get("type"));
                assertNotNull(((JSONObject) body.get("value")).get("agent"));

                // raw responses are not supported: rawResponse is ignored and the answer is the normal JSON
                response = client.send(
                        HttpRequest.newBuilder(URI.create(base + "/read/java.lang:type=Memory/HeapMemoryUsage?"
                                                          + ConfigKey.RAW_DATA.getKeyValue() + "=true"))
                                .timeout(Duration.ofSeconds(30)).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                body = parse(response.body());
                assertEquals(200, ((Number) body.get("status")).intValue(), response.body());
                JSONObject value = (JSONObject) body.get("value");
                assertFalse(value.containsKey(".error"), response.body());
                assertNotNull(value.get("used"), response.body());
                assertNotNull(value.get("max"), response.body());

                // a bulk POST request with rawResponse is answered with the bulk result
                response = client.send(
                        HttpRequest.newBuilder(URI.create(base + "/?" + ConfigKey.RAW_DATA.getKeyValue() + "=true"))
                                .timeout(Duration.ofSeconds(30))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString("[{\"type\":\"version\"}]"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode(), response.body());
                JSONArray bulk = (JSONArray) new JSONParser().parse(response.body());
                assertEquals(1, bulk.size(), response.body());
                body = (JSONObject) bulk.get(0);
                assertEquals(200, ((Number) body.get("status")).intValue(), response.body());
                assertNotNull(((JSONObject) body.get("value")).get("agent"));
            }
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(30, TimeUnit.SECONDS);
        }
    }

    private static JSONObject parse(String json) throws Exception {
        return (JSONObject) new JSONParser().parse(json);
    }

    private PlatformHttpPluginRegistry resolvePlatformHttpPluginRegistry() {
        Optional<PlatformHttpPluginRegistry> result = ResolverHelper.resolveService(
                context,
                PlatformHttpPluginRegistry.FACTORY,
                PlatformHttpPluginRegistry.class);
        return result.orElse(null);
    }
}
