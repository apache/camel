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
package org.apache.camel.component.google.vision.unit;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.google.vision.GoogleCloudVisionComponent;
import org.apache.camel.component.google.vision.GoogleCloudVisionEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GoogleCloudVisionOperationCheckTest extends CamelTestSupport {

    @Test
    public void testUnknownOperationFailsAtInit() throws Exception {
        GoogleCloudVisionEndpoint endpoint = createEndpoint("google-vision:LabelDetection");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::init);
        assertTrue(e.getMessage().contains("Unknown operation: LabelDetection"), e.getMessage());
        assertTrue(e.getMessage().contains("labelDetection"), e.getMessage());
    }

    @Test
    public void testKnownOperationInits() throws Exception {
        GoogleCloudVisionEndpoint endpoint = createEndpoint("google-vision:documentTextDetection");

        assertDoesNotThrow(endpoint::init);
    }

    @Test
    public void testOperationNotCheckedWithPojoRequest() throws Exception {
        GoogleCloudVisionEndpoint endpoint = createEndpoint("google-vision:annotate?pojoRequest=true");

        assertDoesNotThrow(endpoint::init);
    }

    @Test
    public void testUnknownOperationFailsRouteStart() throws Exception {
        try (CamelContext other = new DefaultCamelContext()) {
            other.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").to("google-vision:foo");
                }
            });

            Exception e = assertThrows(Exception.class, other::start);
            Throwable cause = e;
            while (cause.getCause() != null && !(cause instanceof IllegalArgumentException)) {
                cause = cause.getCause();
            }
            assertTrue(cause.getMessage().contains("Unknown operation: foo"), cause.getMessage());
        }
    }

    private GoogleCloudVisionEndpoint createEndpoint(String uri) throws Exception {
        GoogleCloudVisionComponent component = context.getComponent("google-vision", GoogleCloudVisionComponent.class);
        return (GoogleCloudVisionEndpoint) component.createEndpoint(uri);
    }
}
