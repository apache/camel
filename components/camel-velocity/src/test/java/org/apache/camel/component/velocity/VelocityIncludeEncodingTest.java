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
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.velocity.runtime.RuntimeConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A template that #parse loads from the classpath is decoded with the encoding that Velocity asks for, and a byte order
 * mark is honored, as the classpath loader of Velocity does. The parsed template is UTF-16 with a byte order mark
 * (parsed-utf16.txt, not a .vm file, as the license check of the build reads .vm files as UTF-8). The Velocity runtime
 * logs to a logger below the package of the component.
 */
public class VelocityIncludeEncodingTest extends CamelTestSupport {

    private static final String URI = "velocity:org/apache/camel/component/velocity/includeUtf16.vm";

    @Test
    public void testParsedTemplateIsDecodedByVelocity() {
        String out = template.requestBody("direct:a", "Camel", String.class);

        assertEquals("Grüße from Camel", out.trim());
    }

    @Test
    public void testVelocityLogName() throws Exception {
        template.requestBody("direct:a", "Camel", String.class);

        VelocityEndpoint endpoint = context.getEndpoint(URI, VelocityEndpoint.class);
        assertEquals("org.apache.camel.component.velocity.Velocity",
                endpoint.getVelocityEngine().getProperty(RuntimeConstants.RUNTIME_LOG_NAME));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:a").to(URI);
            }
        };
    }
}
