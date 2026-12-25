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
package org.apache.camel.main;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpEngine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * camel run --openapi-ui downloads the swagger-ui webjar, an optional dependency of camel-platform-http-main, and
 * serves Swagger UI from it (CAMEL-28785).
 */
class KameletMainOpenApiUiTest {

    private static final String SWAGGER_UI_POM = "META-INF/maven/org.webjars/swagger-ui/pom.properties";

    @Test
    void openapiUiDownloadsTheSwaggerUiWebjar() throws Exception {
        // not on the classpath of the test, as with camel run: the webjar must come from the download
        assertNull(KameletMainOpenApiUiTest.class.getClassLoader().getResource(SWAGGER_UI_POM));

        KameletMain main = new KameletMain("camel.jbang");
        main.addInitialProperty("camel.jbang.openapiUi", "true");
        // the OS picks a free port, shared by the HTTP server and the management server
        main.addInitialProperty("camel.server.port", "0");
        main.addInitialProperty("camel.management.port", "0");
        main.start();
        try {
            PlatformHttpComponent component
                    = main.getCamelContext().getComponent("platform-http", PlatformHttpComponent.class);
            int port = ((VertxPlatformHttpEngine) component.getEngine()).getServerPort();

            HttpResponse<String> page = get(port, "/q/openapi");
            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains("SwaggerUIBundle"));

            HttpResponse<String> css = get(port, "/q/openapi/webjars/swagger-ui.css");
            assertEquals(200, css.statusCode());
            assertTrue(css.headers().firstValue("content-type").orElse("").startsWith("text/css"));
        } finally {
            main.stop();
        }
    }

    private static HttpResponse<String> get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .GET()
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
