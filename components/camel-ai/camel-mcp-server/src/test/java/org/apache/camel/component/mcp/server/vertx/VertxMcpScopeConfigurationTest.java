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
package org.apache.camel.component.mcp.server.vertx;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Scopes are written into the WWW-Authenticate header, so a value that is not a scope-token (RFC 6749) must be rejected
 * when the transport is created.
 */
class VertxMcpScopeConfigurationTest {

    @ParameterizedTest
    @ValueSource(strings = { "https://mcp.example.test/mcp/mcp:read\"x", "mcp:read x", "mcp:read\\x" })
    void rejectsInvalidAdvertisedScope(String scope) {
        assertThatThrownBy(() -> transport("mcp:read", scope))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid character in MCP advertised OAuth scope configuration");
    }

    @ParameterizedTest
    @ValueSource(strings = { "mcp:read\"x", "mcp:read x" })
    void rejectsInvalidRequiredScope(String scope) {
        assertThatThrownBy(() -> transport(scope, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid character in MCP required OAuth scope configuration");
    }

    private static VertxMcpStreamableServerTransportProvider transport(String requiredScopes, String advertisedScopes) {
        return new VertxMcpStreamableServerTransportProvider(
                null, "/mcp", 0, 0, null, null, null, requiredScopes, null, null, false, null, advertisedScopes);
    }
}
