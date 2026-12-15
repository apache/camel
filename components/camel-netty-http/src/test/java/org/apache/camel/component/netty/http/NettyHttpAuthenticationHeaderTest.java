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

import java.util.Map;

import javax.security.auth.Subject;
import javax.security.auth.login.LoginException;

import io.netty.handler.codec.http.HttpRequest;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The CamelHttpAuthentication header is only set when Camel checked the HTTP Basic login of the request.
 */
public class NettyHttpAuthenticationHeaderTest extends BaseNettyTestSupport {

    // username:password is scott:secret
    private static final String AUTH = "Basic c2NvdHQ6c2VjcmV0";

    @BindToRegistry("mySecurityConfig")
    public NettyHttpSecurityConfiguration loadSecurityConfiguration() {
        NettyHttpSecurityConfiguration security = new NettyHttpSecurityConfiguration();
        security.setRealm("foo");
        security.setSecurityAuthenticator(new MyAuthenticator());

        SecurityConstraintMapping matcher = new SecurityConstraintMapping();
        matcher.addInclusion("/*");
        matcher.addExclusion("/public/*");
        security.setSecurityConstraint(matcher);
        return security;
    }

    @BindToRegistry("myBinding")
    public NettyHttpBinding loadBinding() {
        return new HeaderSettingBinding();
    }

    @Test
    public void testHeaderSetAfterCheckedLogin() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:secure");
        mock.expectedBodiesReceived("Hello World");
        mock.message(0).header(NettyHttpConstants.HTTP_AUTHENTICATION).isEqualTo("Basic");
        mock.message(0).header("Authorization").isNull();

        String out = template.requestBodyAndHeader("netty-http:http://localhost:{{port}}/secure", "Hello World",
                "Authorization", AUTH, String.class);
        assertEquals("Bye World", out);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testHeaderNotSetWithoutSecurityConfiguration() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:open");
        mock.expectedBodiesReceived("Hello World");
        mock.message(0).header(NettyHttpConstants.HTTP_AUTHENTICATION).isNull();
        // the login is not checked, so the Authorization header is passed on as sent
        mock.message(0).header("Authorization").isEqualTo(AUTH);

        String out = template.requestBodyAndHeader("netty-http:http://localhost:{{port}}/open", "Hello World",
                "Authorization", AUTH, String.class);
        assertEquals("Bye World", out);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testHeaderNotSetOnUnrestrictedResource() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:secure");
        mock.expectedBodiesReceived("Hello Public");
        mock.message(0).header(NettyHttpConstants.HTTP_AUTHENTICATION).isNull();
        mock.message(0).header("Authorization").isEqualTo(AUTH);

        String out = template.requestBodyAndHeader("netty-http:http://localhost:{{port}}/secure/public/hello.txt",
                "Hello Public", "Authorization", AUTH, String.class);
        assertEquals("Bye World", out);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testHeaderFromBindingRemoved() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:custom");
        mock.expectedBodiesReceived("Hello World");
        mock.message(0).header(NettyHttpConstants.HTTP_AUTHENTICATION).isNull();

        String out = template.requestBodyAndHeader("netty-http:http://localhost:{{port}}/custom", "Hello World",
                "Authorization", AUTH, String.class);
        assertEquals("Bye World", out);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://0.0.0.0:{{port}}/secure?matchOnUriPrefix=true&securityConfiguration=#mySecurityConfig")
                        .to("mock:secure")
                        .transform().constant("Bye World");

                from("netty-http:http://0.0.0.0:{{port}}/open")
                        .to("mock:open")
                        .transform().constant("Bye World");

                from("netty-http:http://0.0.0.0:{{port}}/custom?nettyHttpBinding=#myBinding")
                        .to("mock:custom")
                        .transform().constant("Bye World");
            }
        };
    }

    private static final class HeaderSettingBinding extends DefaultNettyHttpBinding {

        @Override
        public void populateCamelHeaders(
                HttpRequest request, Map<String, Object> headers, Exchange exchange, NettyHttpConfiguration configuration)
                throws Exception {
            super.populateCamelHeaders(request, headers, exchange, configuration);
            headers.put(NettyHttpConstants.HTTP_AUTHENTICATION, "Basic");
        }
    }

    private static final class MyAuthenticator implements SecurityAuthenticator {

        @Override
        public void setName(String name) {
            // noop
        }

        @Override
        public String getName() {
            return null;
        }

        @Override
        public void setRoleClassNames(String names) {
            // noop
        }

        @Override
        public Subject login(HttpPrincipal principal) throws LoginException {
            if (!"scott".equals(principal.getUsername()) || !"secret".equals(principal.getPassword())) {
                throw new LoginException("Login denied");
            }
            return new Subject();
        }

        @Override
        public void logout(Subject subject) {
            // noop
        }

        @Override
        public String getUserRoles(Subject subject) {
            return null;
        }
    }
}
