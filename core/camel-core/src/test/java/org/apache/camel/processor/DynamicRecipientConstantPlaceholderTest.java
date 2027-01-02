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
package org.apache.camel.processor;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A constant recipient of {@code recipientList} / {@code routingSlip} is route text, so its property placeholders
 * ({@code {{...}}}) are resolved once, at build time. A single-valued String constant was already resolved by the
 * reifier; CAMEL-25810 brings the same build-time resolution to each String element of a multi-valued constant (a
 * varargs or a {@link List}), so for example {@code recipientList(constant("mock:{{a}}", "mock:b"))} resolves the first
 * element and leaves the second as it is.
 * <p/>
 * A recipient computed from the message (here a header) is not route text, so a {@code {{...}}} token in it is kept
 * literal - see {@link DynamicEndpointMessagePlaceholderTest}.
 */
class DynamicRecipientConstantPlaceholderTest extends ContextTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        Properties prop = new Properties();
        prop.setProperty("a", "resolved");
        context.getPropertiesComponent().setInitialProperties(prop);
        return context;
    }

    @Test
    void recipientListSingleConstantResolvesPlaceholder() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(1);

        template.sendBody("direct:rlSingle", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void recipientListVarargsConstantResolvesEachPlaceholder() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(1);
        getMockEndpoint("mock:b").expectedMessageCount(1);

        template.sendBody("direct:rlVarargs", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void recipientListListConstantResolvesEachPlaceholder() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(1);
        getMockEndpoint("mock:b").expectedMessageCount(1);

        template.sendBody("direct:rlList", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipSingleConstantResolvesPlaceholder() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(1);

        template.sendBody("direct:rsSingle", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipVarargsConstantResolvesEachPlaceholder() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(1);
        getMockEndpoint("mock:b").expectedMessageCount(1);

        template.sendBody("direct:rsVarargs", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void routingSlipListConstantResolvesEachPlaceholder() throws Exception {
        getMockEndpoint("mock:resolved").expectedMessageCount(1);
        getMockEndpoint("mock:b").expectedMessageCount(1);

        template.sendBody("direct:rsList", "Hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    void recipientListMessageComputedRecipientIsKeptLiteral() throws Exception {
        // the recipient comes from a header, not route text, so the placeholder token is kept and mock:resolved is
        // never reached
        getMockEndpoint("mock:resolved").expectedMessageCount(0);

        template.sendBodyAndHeader("direct:rlHeader", "Hello", "target", "mock:{{a}}");

        assertMockEndpointsSatisfied();
        // the message reaches an endpoint whose uri still carries the (uri-encoded) {{a}} token, so the placeholder
        // was not resolved; mock:resolved received nothing (asserted above)
        assertThat(context.getEndpoints()).extracting(Endpoint::getEndpointUri)
                .anyMatch(uri -> uri.startsWith("mock:")
                        && URLDecoder.decode(uri, StandardCharsets.UTF_8).contains("{{a}}"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:rlSingle").recipientList(constant("mock:{{a}}"));
                from("direct:rlVarargs").recipientList(constant("mock:{{a}}", "mock:b"));
                from("direct:rlList").recipientList(constant(List.of("mock:{{a}}", "mock:b")));
                from("direct:rsSingle").routingSlip(constant("mock:{{a}}"));
                from("direct:rsVarargs").routingSlip(constant("mock:{{a}}", "mock:b"));
                from("direct:rsList").routingSlip(constant(List.of("mock:{{a}}", "mock:b")));
                from("direct:rlHeader").recipientList(header("target"));
            }
        };
    }
}
