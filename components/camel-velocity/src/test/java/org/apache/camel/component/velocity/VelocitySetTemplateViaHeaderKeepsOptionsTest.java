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
package org.apache.camel.component.velocity;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The endpoint of the CamelVelocityResourceUri header keeps the options of the endpoint, also when an option value
 * contains the resource URI of the endpoint.
 */
public class VelocitySetTemplateViaHeaderKeepsOptionsTest extends CamelTestSupport {

    private static final String PROPERTIES_FILE = "org/apache/camel/component/velocity/letter.vm.properties";

    @Test
    public void testOptionValueWithResourceUriIsKept() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.message(0).body(String.class).contains("Regards Apache Camel Riders Bookstore");

        template.send("direct:a", exchange -> {
            exchange.getIn().setHeader("firstName", "Claus");
            exchange.getIn().setHeader("lastName", "Ibsen");
            exchange.getIn().setHeader("item", "Camel in Action");
            exchange.getIn().setHeader(VelocityConstants.VELOCITY_RESOURCE_URI,
                    "org/apache/camel/component/velocity/letter2.vm");
            exchange.getIn().setBody("PS: Next beer is on me, James");
        });

        mock.assertIsSatisfied();
    }

    @Test
    public void testFindOrCreateEndpointOnlyReplacesTheResourceUri() {
        VelocityEndpoint endpoint = context.getEndpoint(
                "velocity:org/apache/camel/component/velocity/letter.vm?allowTemplateFromHeader=true&propertiesFile="
                                                        + PROPERTIES_FILE,
                VelocityEndpoint.class);

        VelocityEndpoint other = endpoint.findOrCreateEndpoint(endpoint.getEndpointUri(),
                "org/apache/camel/component/velocity/letter2.vm");

        assertEquals("org/apache/camel/component/velocity/letter2.vm", other.getResourceUri());
        assertEquals(PROPERTIES_FILE, other.getPropertiesFile());
        assertEquals(true, other.isAllowTemplateFromHeader());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:a")
                        .to("velocity:org/apache/camel/component/velocity/letter.vm?allowTemplateFromHeader=true&propertiesFile="
                            + PROPERTIES_FILE)
                        .to("mock:result");
            }
        };
    }
}
