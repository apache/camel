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
package org.apache.camel.component.mcp.server.main;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.main.Main;
import org.apache.camel.spi.OAuthTokenValidationFactory;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Advertised scopes (CAMEL-28280): clients are told the resource-qualified scopes an authorization server such as
 * Microsoft Entra ID expects in the authorization request, while the access token is still checked against the
 * unqualified required scopes it carries.
 */
class McpServerMainOAuthAdvertisedScopesTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final String INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",
            "capabilities":{},"clientInfo":{"name":"test","version":"1"}}}""";

    private static AvailablePortFinder.Port portRef;
    private static String resourceUri;
    private static String resourceMetadataUri;
    private static Main main;

    @BeforeAll
    static void startMain() {
        portRef = AvailablePortFinder.find();
        int port = portRef.getPort();
        resourceUri = "https://localhost:" + port + "/mcp";
        resourceMetadataUri = "https://localhost:" + port + "/.well-known/oauth-protected-resource/mcp";
        main = new Main();
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-tool:oauth_echo?tags=oauth&description=Echo").setBody(constant("ok"));
            }
        });
        main.bind(OAuthTokenValidationFactory.FACTORY, new McpServerMainOAuthTest.TestOAuthTokenValidationFactory());
        main.addInitialProperty("camel.server.enabled", "true");
        main.addInitialProperty("camel.server.port", String.valueOf(port));
        main.addInitialProperty("camel.server.mcp-enabled", "true");
        main.addInitialProperty("camel.server.mcp-tags", "oauth");
        main.addInitialProperty("camel.server.mcp-oauth-profile", "mcp-test");
        main.addInitialProperty("camel.server.mcp-required-scopes", "mcp:read,mcp:write");
        main.addInitialProperty("camel.server.mcp-advertised-scopes",
                resourceUri + "/mcp:read," + resourceUri + "/mcp:write");
        main.addInitialProperty("camel.server.mcp-resource-uri", resourceUri);
        main.addInitialProperty("camel.oauth.mcp-test.base-uri", "https://id.example.test/realms/camel");
        main.addInitialProperty("camel.oauth.mcp-test.expected-audience", "mcp-server");
        main.start();
    }

    @AfterAll
    static void stopMain() {
        if (main != null) {
            main.stop();
        }
        if (portRef != null) {
            portRef.release();
        }
    }

    @Test
    void protectedResourceMetadataAdvertisesTheAdvertisedScopes() throws Exception {
        HttpResponse<String> response = HTTP.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + portRef.getPort()
                                                  + "/.well-known/oauth-protected-resource/mcp"))
                        .timeout(Duration.ofSeconds(10))
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"scopes_supported\":[\"" + resourceUri + "/mcp:read\",\"" + resourceUri + "/mcp:write\"]");
    }

    @Test
    void missingTokenChallengeAdvertisesTheAdvertisedScopes() throws Exception {
        HttpResponse<String> response = post(null);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate"))
                .hasValue("Bearer resource_metadata=\"" + resourceMetadataUri + "\", scope=\""
                          + resourceUri + "/mcp:read " + resourceUri + "/mcp:write\"");
    }

    @Test
    void insufficientScopeChallengeAdvertisesTheAdvertisedScopes() throws Exception {
        HttpResponse<String> response = post("insufficient");

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("WWW-Authenticate"))
                .hasValueSatisfying(value -> assertThat(value)
                        .contains("error=\"insufficient_scope\"")
                        .contains("scope=\"" + resourceUri + "/mcp:read " + resourceUri + "/mcp:write\""));
    }

    @Test
    void tokenWithTheRequiredScopesIsAccepted() throws Exception {
        HttpResponse<String> response = post("valid");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Mcp-Session-Id")).isPresent();
    }

    private static HttpResponse<String> post(String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + portRef.getPort() + "/mcp"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(INITIALIZE));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
