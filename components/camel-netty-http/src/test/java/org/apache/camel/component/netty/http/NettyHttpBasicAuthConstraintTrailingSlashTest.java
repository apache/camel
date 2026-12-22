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
package org.apache.camel.component.netty.http;

import java.io.IOException;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.netty.http.RawHttpClient.Response;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The inclusions of a {@code securityConstraint} without a wildcard, an exact path or a regular expression, match the
 * request path with or without one trailing slash, and the empty path the same as {@code /}. The requests are written
 * on a plain socket, so the request target reaches the consumer as written.
 */
class NettyHttpBasicAuthConstraintTrailingSlashTest extends BaseNettyTestSupport {

    // username:password is scott:secret
    private static final String CREDENTIALS = "Basic c2NvdHQ6c2VjcmV0";

    @RegisterExtension
    AvailablePortFinder.Port rootPort = AvailablePortFinder.find();

    @RegisterExtension
    AvailablePortFinder.Port restPort = AvailablePortFinder.find();

    @Override
    protected void setupResources() {
        System.setProperty("java.security.auth.login.config", "src/test/resources/myjaas.config");
    }

    @Override
    protected void cleanupResources() {
        System.clearProperty("java.security.auth.login.config");
    }

    @BindToRegistry("appSecurityConfig")
    public NettyHttpSecurityConfiguration loadAppSecurityConfig() {
        return securityConfiguration("/settings", "/reports/[0-9]+");
    }

    @BindToRegistry("rootSecurityConfig")
    public NettyHttpSecurityConfiguration loadRootSecurityConfig() {
        return securityConfiguration("/");
    }

    @BindToRegistry("restSecurityConfig")
    public NettyHttpSecurityConfiguration loadRestSecurityConfig() {
        return securityConfiguration("/users/[0-9]+");
    }

    private static NettyHttpSecurityConfiguration securityConfiguration(String... inclusions) {
        NettyHttpSecurityConfiguration security = new NettyHttpSecurityConfiguration();
        security.setRealm("karaf");
        SecurityAuthenticator auth = new JAASSecurityAuthenticator();
        auth.setName("karaf");
        security.setSecurityAuthenticator(auth);

        SecurityConstraintMapping matcher = new SecurityConstraintMapping();
        for (String inclusion : inclusions) {
            matcher.addInclusion(inclusion);
        }
        security.setSecurityConstraint(matcher);

        return security;
    }

    @ParameterizedTest
    @ValueSource(strings = { "/app/settings", "/app/settings/", "/app/SETTINGS/", "/app/reports/42", "/app/reports/42/" })
    void includedPathIsChallengedWithAndWithoutTrailingSlash(String path) throws IOException {
        assertResponse(getPort(), path, null, "401", "");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/app/settings", "/app/settings/", "/app/reports/42/" })
    void includedPathIsServedWithCredentials(String path) throws IOException {
        assertResponse(getPort(), path, CREDENTIALS, "200", "app");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/app/other", "/app/other/", "/app/settings/x", "/app/reports/x/" })
    void otherPathIsServedWithoutCredentials(String path) throws IOException {
        assertResponse(getPort(), path, null, "200", "app");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/home", "/home/" })
    void rootInclusionIsChallengedWithAndWithoutTrailingSlash(String path) throws IOException {
        assertResponse(rootPort.getPort(), path, null, "401", "");
    }

    @Test
    void rootInclusionIsServedWithCredentials() throws IOException {
        assertResponse(rootPort.getPort(), "/home", CREDENTIALS, "200", "home");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/users/5", "/users/5/" })
    void restOperationIsChallengedWithAndWithoutTrailingSlash(String path) throws IOException {
        assertResponse(restPort.getPort(), path, null, "401", "");
    }

    @Test
    void restOperationIsServedWithCredentials() throws IOException {
        assertResponse(restPort.getPort(), "/users/5/", CREDENTIALS, "200", "user 5");
    }

    private static void assertResponse(int port, String requestTarget, String authorization, String status, String body)
            throws IOException {
        String request = "GET " + requestTarget + " HTTP/1.1\r\nHost: localhost\r\n"
                         + (authorization != null ? "Authorization: " + authorization + "\r\n" : "") + "\r\n";
        Response response = RawHttpClient.send(port, request);
        // the status line is HTTP/1.1 <code> <reason>, or CLOSED or NO-RESPONSE without a response
        String[] statusLine = response.status().split(" ");
        assertEquals(status, statusLine.length > 1 ? statusLine[1] : response.status(),
                () -> "status of " + requestTarget);
        assertEquals(body, response.body(), () -> "body of " + requestTarget);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://0.0.0.0:{{port}}/app?matchOnUriPrefix=true&securityConfiguration=#appSecurityConfig")
                        .transform().constant("app");

                from("netty-http:http://0.0.0.0:" + rootPort.getPort() + "/home?securityConfiguration=#rootSecurityConfig")
                        .transform().constant("home");

                restConfiguration().component("netty-http").host("0.0.0.0").port(restPort.getPort())
                        .endpointProperty("securityConfiguration", "#restSecurityConfig");

                rest("/users")
                        .get("/{id}").to("direct:user");

                from("direct:user")
                        .transform().simple("user ${header.id}");
            }
        };
    }
}
