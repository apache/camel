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
import java.util.Base64;
import java.util.Map;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.apache.camel.CamelAuthorizationException;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mcp.server.McpToolCallContext;
import org.apache.camel.main.Main;
import org.apache.camel.spi.AuthorizationPolicy;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the {@code camel.server.authentication*} handlers of the main HTTP server also protect the MCP
 * endpoint: the MCP routes are registered on the same Vert.x sub-router the authentication handlers are mounted on
 * (default path {@code /*}), and the handlers are installed before the MCP routes, so every {@code /mcp} request passes
 * authentication first.
 */
class McpServerMainAuthenticationTest {

    private static final String INITIALIZE_REQUEST = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05",
            "capabilities":{},"clientInfo":{"name":"test","version":"1"}}}""";

    private static AvailablePortFinder.Port portRef;
    private static int PORT;
    private static Main main;

    @BeforeAll
    static void startMain() {
        portRef = AvailablePortFinder.find();
        PORT = portRef.getPort();
        main = new Main();
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-tool:say_hello?tags=secured&description=Say hello"
                     + "&parameter.name=string&parameter.name.required=true")
                        .setBody(simple("Hello ${header.name}"));

                from("ai-tool:whoami?tags=secured&description=Report whether the caller is authenticated")
                        .process(e -> {
                            Object principal = e.getProperty(McpToolCallContext.SECURITY_PRINCIPAL_PROPERTY);
                            e.getMessage().setBody(principal != null ? "principal-present" : "no-principal");
                        });

                from("ai-tool:whoami_name?tags=secured&description=Report the runtime-neutral caller name")
                        .process(e -> {
                            Object name = e.getProperty(McpToolCallContext.SECURITY_PRINCIPAL_NAME_PROPERTY);
                            e.getMessage().setBody(name != null ? "name=" + name : "no-name");
                        });

                from("ai-tool:whoami_roles?tags=secured&description=Report the runtime-neutral caller roles")
                        .process(e -> {
                            Object roles = e.getProperty(McpToolCallContext.SECURITY_PRINCIPAL_ROLES_PROPERTY);
                            e.getMessage().setBody(roles != null ? "roles=" + roles : "no-roles");
                        });

                from("ai-tool:blocked?tags=secured&description=Always denied&authorizationPolicy=#deny")
                        .setBody(constant("SHOULD-NOT-RUN"));
            }
        });
        main.bind("deny", new DenyAll());
        main.addInitialProperty("camel.server.enabled", "true");
        main.addInitialProperty("camel.server.port", String.valueOf(PORT));
        main.addInitialProperty("camel.server.authentication-enabled", "true");
        main.addInitialProperty("camel.server.basic-properties-file", "mcp-basic-auth.properties");
        main.addInitialProperty("camel.server.mcp-enabled", "true");
        main.addInitialProperty("camel.server.mcp-tags", "secured");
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
    void testMcpRequestsWithoutCredentialsAreRejected() throws Exception {
        HttpClient http = HttpClient.newHttpClient();

        HttpResponse<String> post = http.send(mcpRequest()
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(INITIALIZE_REQUEST))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(post.statusCode()).isEqualTo(401);

        HttpResponse<String> get = http.send(mcpRequest().GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(get.statusCode()).isEqualTo(401);

        HttpResponse<String> delete = http.send(mcpRequest().DELETE().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(delete.statusCode()).isEqualTo(401);
    }

    @Test
    void testMcpWorksWithBasicCredentials() {
        String credentials = Base64.getEncoder().encodeToString("camel:mcpPass".getBytes(UTF_8));
        McpSyncClient client = null;
        try {
            client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + PORT)
                    .addHttpRequestCustomizer((builder, method, uri, body, context) -> builder
                            .header("Authorization", "Basic " + credentials))
                    .build())
                    .requestTimeout(Duration.ofSeconds(10))
                    .initializationTimeout(Duration.ofSeconds(10))
                    .build();

            client.initialize();

            assertThat(client.listTools().tools())
                    .extracting(McpSchema.Tool::name)
                    .contains("say_hello");

            McpSchema.CallToolResult result
                    = client.callTool(
                            McpSchema.CallToolRequest.builder("say_hello").arguments(Map.of("name", "Camel")).build());
            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(result.content().toString()).contains("Hello Camel");
        } finally {
            if (client != null) {
                client.closeGracefully();
            }
        }
    }

    @Test
    void testMcpToolCallCarriesAuthenticatedPrincipalToTheToolRoute() {
        // CAMEL-24831: the authenticated caller (the Vert.x basic-auth user) must reach the tool route over MCP as the
        // CamelMcpSecurityPrincipal exchange property, so a tool route's AuthorizationPolicy can authorize on it.
        String credentials = Base64.getEncoder().encodeToString("camel:mcpPass".getBytes(UTF_8));
        McpSyncClient client = null;
        try {
            client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + PORT)
                    .addHttpRequestCustomizer((builder, method, uri, body, context) -> builder
                            .header("Authorization", "Basic " + credentials))
                    .build())
                    .requestTimeout(Duration.ofSeconds(10))
                    .initializationTimeout(Duration.ofSeconds(10))
                    .build();

            client.initialize();

            McpSchema.CallToolResult result
                    = client.callTool(McpSchema.CallToolRequest.builder("whoami").arguments(Map.of()).build());
            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(result.content().toString()).contains("principal-present");
        } finally {
            if (client != null) {
                client.closeGracefully();
            }
        }
    }

    @Test
    void testMcpToolCallCarriesRuntimeNeutralPrincipalNameToTheToolRoute() {
        // CAMEL-25405: alongside the raw principal, the runtime-neutral caller name must reach the tool route over MCP
        // as the CamelAiToolSecurityPrincipalName exchange property, so a policy can authorize on a stable name
        // without depending on the Vert.x user type. For the basic-auth user the name is the username "camel".
        String credentials = Base64.getEncoder().encodeToString("camel:mcpPass".getBytes(UTF_8));
        McpSyncClient client = null;
        try {
            client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + PORT)
                    .addHttpRequestCustomizer((builder, method, uri, body, context) -> builder
                            .header("Authorization", "Basic " + credentials))
                    .build())
                    .requestTimeout(Duration.ofSeconds(10))
                    .initializationTimeout(Duration.ofSeconds(10))
                    .build();

            client.initialize();

            McpSchema.CallToolResult result
                    = client.callTool(McpSchema.CallToolRequest.builder("whoami_name").arguments(Map.of()).build());
            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(result.content().toString()).contains("name=camel");
        } finally {
            if (client != null) {
                client.closeGracefully();
            }
        }
    }

    @Test
    void testMcpBasicAuthCallerHasNoRuntimeNeutralRoles() {
        // CAMEL-25405: roles are read from the authenticated token's claims. The camel-main basic-auth user carries
        // no roles in its principal (property-file roles live in the Vert.x authorizations, not principal()), so the
        // CamelAiToolSecurityPrincipalRoles property is not stamped for a basic-auth caller. This locks in the
        // documented limitation; positive role extraction from token claims is covered by VertxMcpPrincipalTest.
        String credentials = Base64.getEncoder().encodeToString("camel:mcpPass".getBytes(UTF_8));
        McpSyncClient client = null;
        try {
            client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + PORT)
                    .addHttpRequestCustomizer((builder, method, uri, body, context) -> builder
                            .header("Authorization", "Basic " + credentials))
                    .build())
                    .requestTimeout(Duration.ofSeconds(10))
                    .initializationTimeout(Duration.ofSeconds(10))
                    .build();

            client.initialize();

            McpSchema.CallToolResult result
                    = client.callTool(McpSchema.CallToolRequest.builder("whoami_roles").arguments(Map.of()).build());
            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(result.content().toString()).contains("no-roles");
        } finally {
            if (client != null) {
                client.closeGracefully();
            }
        }
    }

    @Test
    void testMcpToolCallDeniedByPolicyIsReturnedAsError() {
        // CAMEL-24831: a tool guarded by a deny-all authorizationPolicy, called over MCP, comes back as an error
        // (the model-relayable refusal), and the route body does not run.
        String credentials = Base64.getEncoder().encodeToString("camel:mcpPass".getBytes(UTF_8));
        McpSyncClient client = null;
        try {
            client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + PORT)
                    .addHttpRequestCustomizer((builder, method, uri, body, context) -> builder
                            .header("Authorization", "Basic " + credentials))
                    .build())
                    .requestTimeout(Duration.ofSeconds(10))
                    .initializationTimeout(Duration.ofSeconds(10))
                    .build();
            client.initialize();

            McpSchema.CallToolResult result
                    = client.callTool(McpSchema.CallToolRequest.builder("blocked").arguments(Map.of()).build());
            assertThat(result.isError()).isEqualTo(Boolean.TRUE);
            assertThat(result.content().toString()).contains("blocked");
        } finally {
            if (client != null) {
                client.closeGracefully();
            }
        }
    }

    /** Denies every call, so a tool guarded by it must come back to the MCP client as an error. */
    static final class DenyAll implements AuthorizationPolicy {
        @Override
        public void beforeWrap(Route route, NamedNode definition) {
        }

        @Override
        public Processor wrap(Route route, Processor processor) {
            return exchange -> {
                throw new CamelAuthorizationException("denied", exchange);
            };
        }
    }

    private static HttpRequest.Builder mcpRequest() {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + PORT + "/mcp"))
                .header("Accept", "application/json, text/event-stream");
    }
}
