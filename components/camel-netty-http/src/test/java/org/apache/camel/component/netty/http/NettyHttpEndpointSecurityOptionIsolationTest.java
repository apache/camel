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

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.apache.camel.test.junit5.TestSupport.assertIsInstanceOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@link SecurityAuthenticator} and {@link SecurityConstraint} of a {@link NettyHttpSecurityConfiguration} are
 * shared between the component and every endpoint created from it, so a nested endpoint option that navigates into one
 * of them (under {@code securityConfiguration.securityAuthenticator.} or
 * {@code securityConfiguration.securityConstraint.}) is rejected when the endpoint is resolved; only a whole-object
 * reference, which repoints the resolving endpoint's own field, is accepted.
 */
class NettyHttpEndpointSecurityOptionIsolationTest extends BaseNettyTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        NettyHttpComponent component = context.getComponent("netty-http", NettyHttpComponent.class);

        NettyHttpSecurityConfiguration security = new NettyHttpSecurityConfiguration();
        security.setRealm("karaf");
        security.setAuthenticate(true);
        SecurityAuthenticator auth = new JAASSecurityAuthenticator();
        auth.setName("karaf");
        security.setSecurityAuthenticator(auth);
        SecurityConstraintMapping constraint = new SecurityConstraintMapping();
        constraint.addInclusion("/admin/*");
        security.setSecurityConstraint(constraint);

        component.setSecurityConfiguration(security);
        return context;
    }

    @BindToRegistry("replacementAuthenticator")
    public SecurityAuthenticator replacementAuthenticator() {
        JAASSecurityAuthenticator auth = new JAASSecurityAuthenticator();
        auth.setName("other");
        return auth;
    }

    @Test
    void nestedSecurityAuthenticatorOptionCannotRenameSharedAuthenticator() {
        NettyHttpComponent component = context.getComponent("netty-http", NettyHttpComponent.class);
        SecurityAuthenticator shared = component.getSecurityConfiguration().getSecurityAuthenticator();
        assertEquals("karaf", shared.getName());

        // the admin endpoint uses the shared authenticator instance
        NettyHttpEndpoint adminEndpoint
                = context.getEndpoint("netty-http:http://0.0.0.0:" + getPort() + "/admin", NettyHttpEndpoint.class);
        assertSame(shared, adminEndpoint.getSecurityConfiguration().getSecurityAuthenticator());

        // resolving another endpoint with a nested authenticator option must be refused instead of renaming the
        // authenticator that the admin endpoint uses
        assertNestedOptionRejected(
                "netty-http:http://0.0.0.0:" + getPort() + "/other?securityConfiguration.securityAuthenticator.name=renamed",
                "securityAuthenticator.name");

        // the shared authenticator and the admin endpoint still use the original realm name
        assertEquals("karaf", shared.getName());
        assertEquals("karaf", adminEndpoint.getSecurityConfiguration().getSecurityAuthenticator().getName());
    }

    @Test
    void nestedSecurityConstraintOptionIsRejectedAndLeavesTheSharedConstraint() {
        NettyHttpComponent component = context.getComponent("netty-http", NettyHttpComponent.class);
        SecurityConstraint shared = component.getSecurityConfiguration().getSecurityConstraint();

        // the shared constraint restricts /admin/* and excludes nothing, so /admin/sub needs credentials
        assertNotNull(shared.restricted("/admin/sub"));

        // a nested exclusions option (exclusions is a Set<String>, so a String value does bind) must be refused, not
        // applied to the shared constraint that the other endpoints enforce
        assertNestedOptionRejected(
                "netty-http:http://0.0.0.0:" + getPort()
                                   + "/other?securityConfiguration.securityConstraint.exclusions=/admin/sub",
                "securityConstraint.exclusions");

        // the exclusion was not applied: /admin/sub is still restricted on the shared constraint
        assertNotNull(shared.restricted("/admin/sub"));
    }

    @Test
    void wholeAuthenticatorReferenceReplacesOnlyTheResolvingEndpoint() {
        NettyHttpComponent component = context.getComponent("netty-http", NettyHttpComponent.class);
        SecurityAuthenticator shared = component.getSecurityConfiguration().getSecurityAuthenticator();

        NettyHttpEndpoint endpoint = context.getEndpoint("netty-http:http://0.0.0.0:" + getPort()
                                                         + "/replaced?securityConfiguration.securityAuthenticator=#replacementAuthenticator",
                NettyHttpEndpoint.class);

        // a whole-object reference repoints only this endpoint's own field
        SecurityAuthenticator replacement = endpoint.getSecurityConfiguration().getSecurityAuthenticator();
        assertEquals("other", replacement.getName());
        assertNotSame(shared, replacement);

        // the component, and therefore the other endpoints, keep the original authenticator
        assertSame(shared, component.getSecurityConfiguration().getSecurityAuthenticator());
        assertEquals("karaf", shared.getName());
    }

    @Test
    void nestedAuthenticatorOptionIsRejectedRegardlessOfOptionCase() {
        NettyHttpComponent component = context.getComponent("netty-http", NettyHttpComponent.class);
        SecurityAuthenticator shared = component.getSecurityConfiguration().getSecurityAuthenticator();

        // the property binder resolves the option name ignoring case, so a different-case nested path must also be
        // refused rather than slip through and rename the authenticator that the other endpoints share
        assertNestedOptionRejected(
                "netty-http:http://0.0.0.0:" + getPort()
                                   + "/other?securityConfiguration.securityauthenticator.name=renamed",
                "securityauthenticator.name");

        // a leading '?' marks the option optional and is stripped by the binder before the path is walked, so it must
        // be refused too instead of silently (and optionally) mutating the shared authenticator
        assertNestedOptionRejected(
                "netty-http:http://0.0.0.0:" + getPort()
                                   + "/other?securityConfiguration.?securityAuthenticator.name=renamed",
                "?securityAuthenticator.name");

        assertEquals("karaf", shared.getName());
    }

    private void assertNestedOptionRejected(String uri, String expectedKey) {
        Exception e = assertThrows(Exception.class, () -> context.getEndpoint(uri, NettyHttpEndpoint.class));
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        IllegalArgumentException iae = assertIsInstanceOf(IllegalArgumentException.class, cause);
        assertTrue(iae.getMessage().contains("securityConfiguration." + expectedKey), iae.getMessage());
        assertTrue(iae.getMessage().contains("shared with the component"), iae.getMessage());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://0.0.0.0:{{port}}/admin")
                        .transform().constant("Admin OK");
            }
        };
    }
}
