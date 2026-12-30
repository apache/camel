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
package org.apache.camel.impl;

import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.RouteTopologyDumper.TopologyResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * CAMEL-29053: the endpoints of the routes are compared with their property placeholders resolved, and a remote system
 * is shown as it is written.
 */
class DefaultRouteTopologyDumperPlaceholderTest {

    @Test
    void aPlaceholderInATo() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("timer:order").routeId("order").to("{{pay}}").wireTap("{{audit}}");
                from("direct:pay").routeId("pay").log("paid");
                from("seda:audit").routeId("audit").log("audit");
            }
        }, "pay=direct:pay", "audit=seda:audit?size=10");

        assertThat(result.edges()).extracting("fromRouteId", "toRouteId", "endpoint", "connectionType", "reply")
                .containsExactly(
                        tuple("order", "pay", "direct:pay", "internal", true),
                        tuple("order", "audit", "seda:audit", "internal", false));
        assertThat(result.externalEndpoints()).isEmpty();
    }

    @Test
    void aPlaceholderInAFrom() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("{{start}}").routeId("order").to("direct:pay");
                from("{{pay}}").routeId("pay").log("paid");
            }
        }, "pay=direct:pay", "start=timer:order");

        assertThat(result.nodes()).extracting("routeId", "from", "fromScheme", "nodeType").containsExactly(
                tuple("order", "{{start}}", "timer", "trigger"), tuple("pay", "{{pay}}", "direct", "route"));
        assertThat(result.edges()).extracting("fromRouteId", "toRouteId", "endpoint")
                .containsExactly(tuple("order", "pay", "direct:pay"));
        assertThat(result.externalEndpoints()).isEmpty();
    }

    @Test
    void theValueOfARemoteSystemIsNotShown() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("{{in}}").routeId("order")
                        .to("{{payment}}?password={{missing}}")
                        .to("http:scott:tiger@host/pay")
                        .to("{{queue}}");
                from("jms:orders").routeId("ship").to("{{log}}");
            }
        }, "in=kafka:secret-in", "payment=http:scott:tiger@host/pay?a=b", "queue=jms:orders", "log=log:x");

        assertThat(result.externalEndpoints()).extracting("uri", "scheme", "direction", "routeId").containsExactly(
                tuple("{{in}}", "kafka", "in", "order"),
                // the same address twice is one system
                tuple("{{payment}}", "http", "out", "order"),
                tuple("{{log}}", "log", "out", "ship"));
        assertThat(result.edges()).extracting("fromRouteId", "toRouteId", "endpoint", "connectionType")
                .containsExactly(tuple("order", "ship", "jms:orders", "external"));
    }

    @Test
    void aSharedRemoteSystemIsShownAsTheConsumerHasIt() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").to("{{queueA}}");
                from("direct:b").routeId("b").to("{{queueB}}");
                from("{{queueA}}").routeId("ship").log("shipped");
            }
        }, "queueA=jms:orders", "queueB=jms:orders");

        assertThat(result.edges()).extracting("fromRouteId", "toRouteId", "endpoint").containsExactly(
                tuple("a", "ship", "{{queueA}}"), tuple("b", "ship", "{{queueA}}"));
        assertThat(result.externalEndpoints()).isEmpty();
    }

    @Test
    void aPlaceholderWithoutAValueIsComparedAsWritten() throws Exception {
        TopologyResult result = topology(new RouteBuilder() {
            @Override
            public void configure() {
                from("timer:order").routeId("order").to("{{pay}}").to("{{unknown}}").to("{{other:direct:other?a=b}}")
                        .to("{{remote:http:remote?a=b}}");
                from("{{pay}}").routeId("pay").log("paid");
                from("direct:other").routeId("other").log("other");
            }
        });

        assertThat(result.edges()).extracting("fromRouteId", "toRouteId", "endpoint").containsExactly(
                tuple("order", "pay", "{{pay}}"), tuple("order", "other", "direct:other"));
        assertThat(result.externalEndpoints()).extracting("uri")
                .containsExactly("{{unknown}}", "{{remote:http:remote?a=b}}");
    }

    private static TopologyResult topology(RouteBuilder routes, String... properties) throws Exception {
        // the topology is made from the model: the routes are not started, so the components are not needed
        try (CamelContext context = new DefaultCamelContext()) {
            Properties initial = new Properties();
            for (String property : properties) {
                int pos = property.indexOf('=');
                initial.setProperty(property.substring(0, pos), property.substring(pos + 1));
            }
            context.getPropertiesComponent().setInitialProperties(initial);
            context.addRoutes(routes);
            return new DefaultRouteTopologyDumper().dumpTopology(context);
        }
    }
}
