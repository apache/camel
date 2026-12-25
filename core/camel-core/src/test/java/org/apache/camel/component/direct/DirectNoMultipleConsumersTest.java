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
package org.apache.camel.component.direct;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.*;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * MultipleConsumers option test.
 */
public class DirectNoMultipleConsumersTest extends TestSupport {

    @Test
    public void testNoMultipleConsumersTest() throws Exception {
        CamelContext container = new DefaultCamelContext(false);
        container.disableJMX();

        container.addRoutes(new RouteBuilder() {
            public void configure() {
                from("direct:in").to("mock:result");

                from("direct:in").to("mock:result");
            }
        });

        Assertions.assertThrows(FailedToStartRouteException.class, () -> container.start(),
                "Should have thrown an FailedToStartRouteException");

        container.stop();
    }

    @Test
    public void testNoMultipleConsumersNamesTheSourceOfBothRoutes() throws Exception {
        CamelContext container = new DefaultCamelContext(false);
        container.disableJMX();
        container.setSourceLocationEnabled(true);

        // both routes are added before the start, so they start together
        container.addRoutes(new RouteBuilder() {
            public void configure() {
                from("direct:in").routeId("first").to("mock:result");

                from("direct:in").routeId("second").to("mock:result");
            }
        });

        FailedToStartRouteException e = Assertions.assertThrows(FailedToStartRouteException.class,
                () -> container.start(), "Should have thrown an FailedToStartRouteException");

        Assertions.assertEquals("second", e.getRouteId());
        String failed = e.getLocation();
        Assertions.assertNotNull(failed, "The exception should know the source location of the second route");

        // the file name without its extension, and the line of each from
        String source = "DirectNoMultipleConsumersTest:([0-9]+)";
        String regex = "Failed to start route: second \\(source: " + source + "\\) because: Multiple consumers for the"
                       + " same endpoint is not allowed: direct://in, already consumed by route: first \\(source: "
                       + source + "\\)";
        Matcher matcher = Pattern.compile(regex).matcher(e.getMessage());
        Assertions.assertTrue(matcher.matches(), e.getMessage());
        Assertions.assertEquals("DirectNoMultipleConsumersTest:" + matcher.group(1), failed);
        // the from of the second route is below the from of the first route
        Assertions.assertTrue(Integer.parseInt(matcher.group(1)) > Integer.parseInt(matcher.group(2)), e.getMessage());

        container.stop();
    }
}
