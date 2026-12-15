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
 * The inclusions of a {@code securityConstraint} match the request path relative to the context path of the consumer,
 * which starts with a slash also when the context path ends with a slash, as {@code /} and {@code /api/} do. The
 * requests are written on a plain socket, so the request target reaches the consumer as written.
 */
class NettyHttpBasicAuthConstraintContextPathSlashTest extends BaseNettyTestSupport {

    // username:password is scott:secret
    private static final String CREDENTIALS = "Basic c2NvdHQ6c2VjcmV0";

    @RegisterExtension
    AvailablePortFinder.Port apiPort = AvailablePortFinder.find();

    @RegisterExtension
    AvailablePortFinder.Port catchAllPort = AvailablePortFinder.find();

    @Override
    protected void setupResources() {
        System.setProperty("java.security.auth.login.config", "src/test/resources/myjaas.config");
    }

    @Override
    protected void cleanupResources() {
        System.clearProperty("java.security.auth.login.config");
    }

    @BindToRegistry("adminSecurityConfig")
    public NettyHttpSecurityConfiguration loadAdminSecurityConfig() {
        return securityConfiguration("/admin/*");
    }

    @BindToRegistry("catchAllSecurityConfig")
    public NettyHttpSecurityConfiguration loadCatchAllSecurityConfig() {
        return securityConfiguration("/*");
    }

    private static NettyHttpSecurityConfiguration securityConfiguration(String inclusion) {
        NettyHttpSecurityConfiguration security = new NettyHttpSecurityConfiguration();
        security.setRealm("karaf");
        SecurityAuthenticator auth = new JAASSecurityAuthenticator();
        auth.setName("karaf");
        security.setSecurityAuthenticator(auth);

        SecurityConstraintMapping matcher = new SecurityConstraintMapping();
        matcher.addInclusion(inclusion);
        security.setSecurityConstraint(matcher);

        return security;
    }

    @Test
    void restrictedPathBelowRootContextPathIsChallenged() throws IOException {
        assertResponse(getPort(), "/admin/x", null, "401", "");
    }

    @Test
    void restrictedPathBelowRootContextPathIsServedWithCredentials() throws IOException {
        assertResponse(getPort(), "/admin/x", CREDENTIALS, "200", "root");
    }

    @Test
    void otherPathBelowRootContextPathIsServed() throws IOException {
        assertResponse(getPort(), "/x", null, "200", "root");
    }

    @Test
    void restrictedPathBelowContextPathEndingWithSlashIsChallenged() throws IOException {
        assertResponse(apiPort.getPort(), "/api/admin/x", null, "401", "");
    }

    @Test
    void restrictedPathInOtherLetterCaseIsChallenged() throws IOException {
        assertResponse(apiPort.getPort(), "/API/admin/x", null, "401", "");
    }

    @Test
    void absoluteFormTargetOfRestrictedPathIsChallenged() throws IOException {
        assertResponse(apiPort.getPort(), "http://localhost:" + apiPort.getPort() + "/api/admin/x", null, "401", "");
    }

    @Test
    void restrictedPathBelowContextPathEndingWithSlashIsServedWithCredentials() throws IOException {
        assertResponse(apiPort.getPort(), "/api/admin/x", CREDENTIALS, "200", "api");
    }

    @Test
    void otherPathBelowContextPathEndingWithSlashIsServed() throws IOException {
        assertResponse(apiPort.getPort(), "/api/x", null, "200", "api");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/", "/x", "/admin/x", "/api", "/api/x", "/apix", "/apix/secret" })
    void catchAllInclusionRestrictsEveryPath(String path) throws IOException {
        assertResponse(catchAllPort.getPort(), path, null, "401", "");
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
                from("netty-http:http://0.0.0.0:{{port}}/?matchOnUriPrefix=true&securityConfiguration=#adminSecurityConfig")
                        .transform().constant("root");

                from("netty-http:http://0.0.0.0:" + apiPort.getPort()
                     + "/api/?matchOnUriPrefix=true&securityConfiguration=#adminSecurityConfig")
                        .transform().constant("api");

                from("netty-http:http://0.0.0.0:" + catchAllPort.getPort()
                     + "/?matchOnUriPrefix=true&securityConfiguration=#catchAllSecurityConfig")
                        .transform().constant("root");

                from("netty-http:http://0.0.0.0:" + catchAllPort.getPort()
                     + "/api/?matchOnUriPrefix=true&securityConfiguration=#catchAllSecurityConfig")
                        .transform().constant("api");
            }
        };
    }
}
