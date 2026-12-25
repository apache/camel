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
package org.apache.camel.component.platform.http.main;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Swagger UI with the webjar in the application context class loader only, as with camel run, where the webjar is
 * downloaded into a class loader that the class loader of camel-platform-http-main does not see (CAMEL-28785).
 */
class OpenApiUiApplicationClassLoaderTest {

    private static final String VERSION = "0.0.1-test";

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    @TempDir
    Path webjarDir;

    private URLClassLoader applicationClassLoader;
    private CamelContext camelContext;
    private ManagementHttpServer server;

    @BeforeEach
    void setUp() throws Exception {
        Path pom = webjarDir.resolve(OpenApiUiSupport.SWAGGER_UI_POM_PROPERTIES);
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, "groupId=org.webjars\nartifactId=swagger-ui\nversion=" + VERSION + "\n");
        Path assets = webjarDir.resolve("META-INF/resources/webjars/swagger-ui/" + VERSION);
        Files.createDirectories(assets);
        Files.writeString(assets.resolve("swagger-ui.css"), "/* the test webjar */");
        Files.writeString(assets.resolve("swagger-ui-bundle.js"), "var testBundle = true;");

        // no parent: the class loader sees the test webjar only, not the real webjar of the test classpath
        applicationClassLoader = new URLClassLoader(new URL[] { webjarDir.toUri().toURL() }, null);

        camelContext = new DefaultCamelContext();
        camelContext.setApplicationContextClassLoader(applicationClassLoader);
        camelContext.start();

        server = new ManagementHttpServer();
        server.setCamelContext(camelContext);
        server.setHost("0.0.0.0");
        server.setPort(port.getPort());
        server.setPath("/");
        server.setOpenapiUiEnabled(true);
        server.start();
    }

    @AfterEach
    void tearDown() throws IOException {
        if (server != null) {
            server.stop();
        }
        if (camelContext != null) {
            camelContext.stop();
        }
        if (applicationClassLoader != null) {
            applicationClassLoader.close();
        }
    }

    @Test
    void resolvesTheWebjarOfTheApplicationClassLoader() {
        OpenApiUiSupport.SwaggerUiWebjar webjar = OpenApiUiSupport.resolveSwaggerUiWebjar(camelContext);

        assertThat(webjar.version()).isEqualTo(VERSION);
        assertThat(webjar.classLoader()).isSameAs(applicationClassLoader);
    }

    @Test
    void servesThePage() throws Exception {
        HttpResponse<String> response = get(OpenApiUiSupport.OPENAPI_UI_PATH);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("SwaggerUIBundle");
    }

    @Test
    void servesTheAssetsOfTheApplicationClassLoader() throws Exception {
        HttpResponse<String> css = get(OpenApiUiSupport.OPENAPI_UI_PATH + "/webjars/swagger-ui.css");
        assertThat(css.statusCode()).isEqualTo(200);
        assertThat(css.headers().firstValue("content-type").orElse("")).startsWith("text/css");
        assertThat(css.body()).isEqualTo("/* the test webjar */");

        HttpResponse<String> js = get(OpenApiUiSupport.OPENAPI_UI_PATH + "/webjars/swagger-ui-bundle.js");
        assertThat(js.statusCode()).isEqualTo(200);
        assertThat(js.headers().firstValue("content-type").orElse("")).contains("javascript");
        assertThat(js.body()).isEqualTo("var testBundle = true;");
    }

    @Test
    void unknownAssetIsNotFound() throws Exception {
        assertThat(get(OpenApiUiSupport.OPENAPI_UI_PATH + "/webjars/nope.js").statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port.getPort() + path))
                .GET()
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
