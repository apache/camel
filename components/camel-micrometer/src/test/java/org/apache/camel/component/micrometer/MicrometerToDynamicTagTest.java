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
package org.apache.camel.component.micrometer;

import java.util.Map;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit5.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.micrometer.MicrometerConstants.METRICS_REGISTRY_NAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The tags of a meter in a dynamic uri (toD) are evaluated once, against the message, as with a static uri.
 */
public class MicrometerToDynamicTagTest extends CamelTestSupport {

    private final MeterRegistry registry = new SimpleMeterRegistry();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind(METRICS_REGISTRY_NAME, registry);
        return context;
    }

    @Test
    public void testTagValueFromHeader() {
        template.sendBodyAndHeaders("direct:start", "Hello",
                Map.of("region", "eu", "name", "orders"));
        template.sendBodyAndHeaders("direct:start", "Hello",
                Map.of("region", "${header.name}", "name", "orders"));

        Counter eu = registry.find("orders").tag("region", "eu").counter();
        assertNotNull(eu);
        assertEquals(1.0d, eu.count(), 0.01d);

        // the tag value is the text of the header
        Counter text = registry.find("orders").tag("region", "${header.name}").counter();
        assertNotNull(text);
        assertEquals(1.0d, text.count(), 0.01d);
    }

    @Test
    public void testMeterNameFromHeader() {
        template.sendBodyAndHeaders("direct:name", "Hello",
                Map.of("meter", "${header.other}", "other", "payments"));

        // the meter name is the text of the header
        assertNotNull(registry.find("${header.other}").counter());
    }

    @Test
    public void testMeterTypeFromHeader() {
        // the meter type is computed from the message, and the meter name is evaluated by the producer
        template.sendBodyAndHeaders("direct:type", "Hello", Map.of("type", "counter", "region", "eu"));
        template.sendBodyAndHeaders("direct:type", "Hello", Map.of("type", "summary", "region", "us", "amount", 42));

        assertNotNull(registry.find("orders.eu").counter());
        assertNotNull(registry.find("orders.us").summary());
        assertEquals(42.0d, registry.find("orders.us").summary().totalAmount(), 0.01d);
    }

    @Test
    public void testTagNotInUri() {
        Map<String, Object> headers = Map.of("name", "orders&tags.region=${header.region}", "region", "eu");
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeaders("direct:description", "Hello", headers));
        assertInstanceOf(ResolveEndpointFailedException.class, e.getCause());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").toD("micrometer:counter:orders?tags.region=${header.region}");

                from("direct:name").toD("micrometer:counter:${header.meter}");

                from("direct:type").toD("micrometer:${header.type}:orders.${header.region}?value=${header.amount}");
                from("direct:description").toD("micrometer:counter:orders?metricsDescription=${header.name}");
            }
        };
    }
}
