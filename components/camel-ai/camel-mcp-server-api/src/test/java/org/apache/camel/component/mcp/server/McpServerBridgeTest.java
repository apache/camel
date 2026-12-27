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
package org.apache.camel.component.mcp.server;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpServerBridgeTest extends CamelTestSupport {

    private final RecordingMcpServerEngine engine = new RecordingMcpServerEngine();
    private final AtomicReference<Object> capturedPrincipal = new AtomicReference<>();
    private final AtomicReference<String> capturedPrincipalName = new AtomicReference<>();
    private final AtomicReference<List<String>> capturedPrincipalRoles = new AtomicReference<>();
    private McpServerBridge bridge;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        // a registry bean of type McpServerEngine wins over FactoryFinder discovery
        camelContext.getRegistry().bind("mcpServerEngine", engine);
        McpServerConfiguration configuration = new McpServerConfiguration();
        configuration.setTags("crm,notify");
        configuration.setToolTimeout(500);
        bridge = new McpServerBridge(configuration);
        camelContext.addService(bridge);
        return camelContext;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("ai-tool:query_db?tags=crm&description=Query the customer database"
                     + "&parameter.customerId=string&parameter.customerId.required=true"
                     + "&readOnlyHint=true&title=Query database")
                        .routeId("query-db-route")
                        .setBody(simple("customer-${header.customerId}"));

                from("ai-tool:delete_order?tags=crm&description=Delete an order"
                     + "&destructiveHint=true&idempotentHint=false")
                        .routeId("delete-order-route")
                        .setBody(constant("deleted"));

                from("ai-tool:send_email?tags=notify,crm&description=Send an email")
                        .routeId("send-email-route")
                        .setBody(constant("sent"));

                from("ai-tool:boom?tags=crm&description=Always fails")
                        .routeId("boom-route")
                        .process(e -> {
                            throw new IllegalStateException("secret internal detail");
                        });

                from("ai-tool:slow?tags=crm&description=Too slow")
                        .routeId("slow-route")
                        .delay(5000)
                        .setBody(constant("done"));

                from("ai-tool:hidden_tool?description=Untagged tool")
                        .setBody(constant("hidden"));

                from("ai-tool:other_tool?tags=untrusted&description=Other tag")
                        .setBody(constant("other"));

                from("ai-tool:whoami?tags=crm&description=Expose the MCP caller identity")
                        .routeId("whoami-route")
                        .process(exchange -> {
                            capturedPrincipal.set(exchange.getProperty(
                                    McpToolCallContext.SECURITY_PRINCIPAL_PROPERTY));
                            capturedPrincipalName.set(exchange.getProperty(
                                    McpToolCallContext.SECURITY_PRINCIPAL_NAME_PROPERTY, String.class));
                            Collection<?> roles = exchange.getProperty(
                                    McpToolCallContext.SECURITY_PRINCIPAL_ROLES_PROPERTY, Collection.class);
                            capturedPrincipalRoles.set(roles == null
                                    ? null : roles.stream().map(String.class::cast).toList());
                            exchange.getMessage().setBody("identity-captured");
                        });

                from("ai-tool:order_costs?tags=crm&description=Costs of a production order&allowedRoles=finance")
                        .routeId("order-costs-route")
                        .setBody(constant("costs=42"));

                from("ai-tool:getWeather?tags=crm&description=Get weather"
                     + "&outputSchema={\"type\":\"object\",\"properties\":{\"temperature\":{\"type\":\"number\"},\"unit\":{\"type\":\"string\"}},\"required\":[\"temperature\",\"unit\"]}")
                        .routeId("weather-route")
                        .setBody(constant("{\"temperature\":21.5,\"unit\":\"celsius\"}"));
            }
        };
    }

    @Test
    void testPublishesOnlySelectedTags() {
        assertThat(engine.tools())
                .containsKeys("query_db", "send_email", "boom", "slow")
                .doesNotContainKeys("hidden_tool", "other_tool");
        assertThat(engine.info().serverName()).isEqualTo(context.getName());

        McpServerTool tool = engine.tools().get("query_db");
        assertThat(tool.description()).isEqualTo("Query the customer database");
        assertThat(tool.inputSchemaJson()).contains("customerId");
        assertThat(tool.parameters()).containsKey("customerId");
    }

    @Test
    void testToolAnnotationsPassedThroughBridge() {
        McpServerTool readTool = engine.tools().get("query_db");
        assertThat(readTool.annotations()).isNotNull();
        assertThat(readTool.annotations().title()).isEqualTo("Query database");
        assertThat(readTool.annotations().readOnlyHint()).isTrue();

        McpServerTool destructiveTool = engine.tools().get("delete_order");
        assertThat(destructiveTool.annotations()).isNotNull();
        assertThat(destructiveTool.annotations().destructiveHint()).isTrue();
        assertThat(destructiveTool.annotations().idempotentHint()).isFalse();
    }

    @Test
    void testCallToolSuccess() {
        McpToolCallResult result = engine.tools().get("query_db").handler().call(Map.of("customerId", "42"));

        assertThat(result.isError()).isFalse();
        assertThat(result.text()).isEqualTo("customer-42");
    }

    @Test
    void testToolCallContextIsPropagatedToExchange() {
        Object callerPrincipal = new Object();
        McpToolCallContext callContext = new McpToolCallContext(
                callerPrincipal, "alice", List.of("admin", "operator"));

        McpToolCallResult result = engine.tools().get("whoami").handler().call(Map.of(), callContext);

        assertThat(result.isError()).isFalse();
        assertThat(result.text()).isEqualTo("identity-captured");
        assertThat(capturedPrincipal.get()).isSameAs(callerPrincipal);
        assertThat(capturedPrincipalName.get()).isEqualTo("alice");
        assertThat(capturedPrincipalRoles.get()).containsExactly("admin", "operator");
    }

    @Test
    void testNoCallContextStampsNoIdentity() {
        McpToolCallResult result = engine.tools().get("whoami").handler().call(Map.of());

        assertThat(result.isError()).isFalse();
        assertThat(result.text()).isEqualTo("identity-captured");
        assertThat(capturedPrincipal.get()).isNull();
        assertThat(capturedPrincipalName.get()).isNull();
        assertThat(capturedPrincipalRoles.get()).isNull();
    }

    @Test
    void testEmptyCallContextStampsNoIdentity() {
        McpToolCallResult result = engine.tools().get("whoami").handler()
                .call(Map.of(), McpToolCallContext.EMPTY);

        assertThat(result.isError()).isFalse();
        assertThat(result.text()).isEqualTo("identity-captured");
        assertThat(capturedPrincipal.get()).isNull();
        assertThat(capturedPrincipalName.get()).isNull();
        assertThat(capturedPrincipalRoles.get()).isNull();
    }

    @Test
    void testBlankPrincipalNameAndEmptyRolesAreNotStamped() {
        Object callerPrincipal = new Object();
        McpToolCallContext callContext = new McpToolCallContext(
                callerPrincipal, " ", List.of());

        McpToolCallResult result = engine.tools().get("whoami").handler().call(Map.of(), callContext);

        assertThat(result.isError()).isFalse();
        assertThat(result.text()).isEqualTo("identity-captured");
        assertThat(capturedPrincipal.get()).isSameAs(callerPrincipal);
        assertThat(capturedPrincipalName.get()).isNull();
        assertThat(capturedPrincipalRoles.get()).isNull();
    }

    @Test
    void testCallToolMissingRequiredArgument() {
        McpToolCallResult result = engine.tools().get("query_db").handler().call(Map.of());

        assertThat(result.isError()).isTrue();
        assertThat(result.text()).contains("customerId");
        assertThat(result.meta()).isNull();
    }

    @Test
    void testCallToolExecutionErrorIsSanitized() {
        McpToolCallResult result = engine.tools().get("boom").handler().call(Map.of());

        assertThat(result.isError()).isTrue();
        assertThat(result.text())
                .doesNotContain("secret internal detail")
                .isEqualTo("Tool execution failed");
        assertThat(result.meta()).isNull();
    }

    @Test
    void testCallToolTimeout() {
        McpToolCallResult result = engine.tools().get("slow").handler().call(Map.of());

        assertThat(result.isError()).isTrue();
        assertThat(result.text()).contains("timed out");
    }

    @Test
    void testCallToolRefusedByTheAuthorizationCheckIsMarkedInMeta() {
        McpToolCallContext callContext = new McpToolCallContext(null, "bob", List.of("sales"));

        McpToolCallResult result = engine.tools().get("order_costs").handler().call(Map.of(), callContext);

        assertThat(result.isError()).isTrue();
        assertThat(result.text()).isEqualTo("Access denied: not authorized to call tool 'order_costs'");
        assertThat(result.meta()).containsOnly(
                Map.entry(McpServerConstants.META_AUTHORIZATION, McpServerConstants.META_AUTHORIZATION_DENIED));
    }

    @Test
    void testCallToolAllowedByTheAuthorizationCheckHasNoMeta() {
        McpToolCallContext callContext = new McpToolCallContext(null, "alice", List.of("finance"));

        McpToolCallResult result = engine.tools().get("order_costs").handler().call(Map.of(), callContext);

        assertThat(result.isError()).isFalse();
        assertThat(result.text()).isEqualTo("costs=42");
        assertThat(result.meta()).isNull();
    }

    @Test
    void testToolRemovedAndReAddedOnRouteLifecycle() throws Exception {
        context.getRouteController().stopRoute("query-db-route");
        assertThat(engine.tools()).doesNotContainKey("query_db");
        assertThat(engine.removed()).contains("query_db");

        context.getRouteController().startRoute("query-db-route");
        assertThat(engine.tools()).containsKey("query_db");
    }

    @Test
    void testMultiTagToolRemovedOnceWhenRouteStops() throws Exception {
        // send_email is registered under two selected tags: stopping the route fires two deregistration
        // events but must remove the published tool exactly once
        context.getRouteController().stopRoute("send-email-route");

        assertThat(engine.tools()).doesNotContainKey("send_email");
        assertThat(engine.removed()).containsOnlyOnce("send_email");
    }

    @Test
    void testToolOutputSchemaPassedThroughBridge() {
        McpServerTool tool = engine.tools().get("getWeather");

        assertThat(tool.outputSchemaJson()).isNotNull().contains("\"temperature\"");
    }

    @Test
    void testCallToolReturnsStructuredContent() {
        McpToolCallResult result = engine.tools().get("getWeather").handler().call(Map.of());

        assertThat(result.isError()).isFalse();
        assertThat(result.text()).contains("\"temperature\":21.5");
        assertThat(result.structuredContent()).isNotNull();
    }

    @Test
    void testServerMetadataPassedToEngine() throws Exception {
        CamelContext metadataContext = new DefaultCamelContext();
        RecordingMcpServerEngine metadataEngine = new RecordingMcpServerEngine();
        metadataContext.getRegistry().bind("mcpServerEngine", metadataEngine);
        McpServerConfiguration configuration = new McpServerConfiguration();
        configuration.setTags("crm");
        configuration.setServerName("wanaku-camel-mcp");
        configuration.setServerTitle("Wanaku Camel MCP");
        configuration.setServerDescription("Integration tools for Wanaku");
        configuration.setServerWebsiteUrl("https://camel.apache.org/");
        configuration.setInstructions("Use these tools to operate the integration.");
        configuration.setServerIcons(List.of(new McpServerIcon(
                "https://example.com/icon.png", "image/png", List.of("48x48"), "light")));
        McpServerBridge metadataBridge = new McpServerBridge(configuration);
        metadataContext.addService(metadataBridge);
        metadataContext.start();
        metadataBridge.start();

        try {
            McpServerInfo info = metadataEngine.info();
            assertThat(info.serverName()).isEqualTo("wanaku-camel-mcp");
            assertThat(info.title()).isEqualTo("Wanaku Camel MCP");
            assertThat(info.description()).isEqualTo("Integration tools for Wanaku");
            assertThat(info.websiteUrl()).isEqualTo("https://camel.apache.org/");
            assertThat(info.instructions()).isEqualTo("Use these tools to operate the integration.");
            assertThat(info.icons()).hasSize(1);
            assertThat(info.icons().get(0).src()).isEqualTo("https://example.com/icon.png");
        } finally {
            metadataBridge.stop();
            metadataContext.stop();
        }
    }

    @Test
    void testAllowedOriginsPassedToEngine() throws Exception {
        CamelContext originContext = new DefaultCamelContext();
        RecordingMcpServerEngine originEngine = new RecordingMcpServerEngine();
        originContext.getRegistry().bind("mcpServerEngine", originEngine);
        McpServerConfiguration configuration = new McpServerConfiguration();
        configuration.setTags("crm");
        configuration.setAllowedOrigins(" https://App.Example.com:443/ ,, http://localhost:* ");
        McpServerBridge originBridge = new McpServerBridge(configuration);
        originContext.addService(originBridge);
        originContext.start();
        originBridge.start();

        try {
            assertThat(originEngine.info().allowedOrigins())
                    .containsExactly("https://app.example.com", "http://localhost:*");
        } finally {
            originBridge.stop();
            originContext.stop();
        }
    }

    @Test
    void testAllowedOriginsNotSetLeavesTheEngineDefault() {
        assertThat(engine.info().allowedOrigins()).isNull();
    }

    @Test
    void testAllowedHostsPassedToEngine() throws Exception {
        CamelContext hostContext = new DefaultCamelContext();
        RecordingMcpServerEngine hostEngine = new RecordingMcpServerEngine();
        hostContext.getRegistry().bind("mcpServerEngine", hostEngine);
        McpServerConfiguration configuration = new McpServerConfiguration();
        configuration.setTags("crm");
        configuration.setAllowedHosts(" MCP.Example.com ,, localhost:* ");
        McpServerBridge hostBridge = new McpServerBridge(configuration);
        hostContext.addService(hostBridge);
        hostContext.start();
        hostBridge.start();

        try {
            assertThat(hostEngine.info().allowedHosts()).containsExactly("mcp.example.com", "localhost:*");
        } finally {
            hostBridge.stop();
            hostContext.stop();
        }
    }

    @Test
    void testAllowedHostsNotSetDoesNotCheckTheHost() {
        assertThat(engine.info().allowedHosts()).isNull();
    }

    @Test
    void testProtocolEraDefaultsToDualWithSessions() {
        assertThat(engine.info().protocolEra()).isEqualTo(McpProtocolEra.DUAL);
        assertThat(engine.info().stateless()).isFalse();
        assertThat(engine.info().sessions()).isTrue();
    }

    @Test
    void testProtocolEraAndStatelessPassedToEngine() throws Exception {
        CamelContext eraContext = new DefaultCamelContext();
        RecordingMcpServerEngine eraEngine = new RecordingMcpServerEngine();
        eraContext.getRegistry().bind("mcpServerEngine", eraEngine);
        McpServerConfiguration configuration = new McpServerConfiguration();
        configuration.setTags("crm");
        configuration.setProtocolEra(" Legacy ");
        configuration.setStateless(true);
        McpServerBridge eraBridge = new McpServerBridge(configuration);
        eraContext.addService(eraBridge);
        eraContext.start();
        eraBridge.start();

        try {
            assertThat(eraEngine.info().protocolEra()).isEqualTo(McpProtocolEra.LEGACY);
            assertThat(eraEngine.info().stateless()).isTrue();
            assertThat(eraEngine.info().sessions()).isFalse();
        } finally {
            eraBridge.stop();
            eraContext.stop();
        }
    }

    @Test
    void testUnknownProtocolEraFailsTheStart() throws Exception {
        try (DefaultCamelContext eraContext = new DefaultCamelContext()) {
            eraContext.getRegistry().bind("mcpServerEngine", new RecordingMcpServerEngine());
            McpServerConfiguration configuration = new McpServerConfiguration();
            configuration.setTags("crm");
            configuration.setProtocolEra("2026-07-28");
            McpServerBridge eraBridge = new McpServerBridge(configuration);

            assertThatThrownBy(() -> eraContext.addService(eraBridge))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Invalid MCP protocol era '2026-07-28': expected legacy, dual or modern");
        }
    }

    @Test
    void testAllowedHostThatCanNeverMatchFailsTheStart() throws Exception {
        try (DefaultCamelContext hostContext = new DefaultCamelContext()) {
            hostContext.getRegistry().bind("mcpServerEngine", new RecordingMcpServerEngine());
            McpServerConfiguration configuration = new McpServerConfiguration();
            configuration.setTags("crm");
            configuration.setAllowedHosts("http://mcp.example.com");
            McpServerBridge hostBridge = new McpServerBridge(configuration);

            assertThatThrownBy(() -> hostContext.addService(hostBridge))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("Invalid MCP allowed host 'http://mcp.example.com'");
        }
    }

    @Test
    void testAllowedOriginThatCanNeverMatchFailsTheStart() throws Exception {
        try (DefaultCamelContext originContext = new DefaultCamelContext()) {
            originContext.getRegistry().bind("mcpServerEngine", new RecordingMcpServerEngine());
            McpServerConfiguration configuration = new McpServerConfiguration();
            configuration.setTags("crm");
            configuration.setAllowedOrigins("*");
            McpServerBridge originBridge = new McpServerBridge(configuration);

            // adding the bridge to a context that is already built initializes it, and the origins are checked then
            assertThatThrownBy(() -> originContext.addService(originBridge))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("MCP allowed origin * is not supported");
        }
    }

    @Test
    void testProgrammaticOAuthConfigurationFailsWhenTheEngineDoesNotSupportIt() throws Exception {
        try (DefaultCamelContext oauthContext = new DefaultCamelContext()) {
            oauthContext.getRegistry().bind("mcpServerEngine", new RecordingMcpServerEngine());
            McpServerConfiguration configuration = new McpServerConfiguration();
            configuration.setTags("crm");
            configuration.setOauthProfile("keycloak");
            configuration.setRequiredScopes("mcp:read");
            configuration.setResourceUri("https://mcp.example.test/mcp");
            McpServerBridge oauthBridge = new McpServerBridge(configuration);

            assertThatThrownBy(() -> oauthContext.addService(oauthBridge))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("MCP OAuth configuration is not supported by engine");
        }
    }

    @Test
    void testProgrammaticRequiredScopesNeedAnOAuthProfile() throws Exception {
        try (DefaultCamelContext oauthContext = new DefaultCamelContext()) {
            oauthContext.getRegistry().bind("mcpServerEngine", new RecordingMcpServerEngine());
            McpServerConfiguration configuration = new McpServerConfiguration();
            configuration.setTags("crm");
            configuration.setRequiredScopes("mcp:read");
            McpServerBridge oauthBridge = new McpServerBridge(configuration);

            assertThatThrownBy(() -> oauthContext.addService(oauthBridge))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("requiredScopes requires an oauthProfile");
        }
    }

    @Test
    void testProgrammaticAdvertisedScopesNeedAnOAuthProfile() throws Exception {
        try (DefaultCamelContext oauthContext = new DefaultCamelContext()) {
            oauthContext.getRegistry().bind("mcpServerEngine", new RecordingMcpServerEngine());
            McpServerConfiguration configuration = new McpServerConfiguration();
            configuration.setTags("crm");
            configuration.setAdvertisedScopes("https://mcp.example.test/mcp/mcp:read");
            McpServerBridge oauthBridge = new McpServerBridge(configuration);

            assertThatThrownBy(() -> oauthContext.addService(oauthBridge))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("advertisedScopes requires an oauthProfile");
        }
    }

    @Test
    void testProgrammaticResourceUriNeedsAnOAuthProfile() throws Exception {
        try (DefaultCamelContext oauthContext = new DefaultCamelContext()) {
            oauthContext.getRegistry().bind("mcpServerEngine", new RecordingMcpServerEngine());
            McpServerConfiguration configuration = new McpServerConfiguration();
            configuration.setTags("crm");
            configuration.setResourceUri("https://mcp.example.test/mcp");
            McpServerBridge oauthBridge = new McpServerBridge(configuration);

            assertThatThrownBy(() -> oauthContext.addService(oauthBridge))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("resourceUri requires an oauthProfile");
        }
    }

    @Test
    void testNameCollisionIsRefused() throws Exception {
        McpServerTool published = engine.tools().get("query_db");

        context.addRoutes(new RouteBuilder() {
            public void configure() {
                from("ai-tool:query_db?tags=notify&description=Colliding tool")
                        .routeId("colliding-route")
                        .setBody(constant("other"));
            }
        });

        // the colliding tool is refused: the originally published tool stays
        assertThat(engine.tools().get("query_db")).isSameAs(published);

        // and removing the colliding route does not remove the published tool
        context.getRouteController().stopRoute("colliding-route");
        assertThat(engine.tools()).containsKey("query_db");
    }
}
