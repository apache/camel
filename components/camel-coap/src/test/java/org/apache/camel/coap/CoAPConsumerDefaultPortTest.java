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
package org.apache.camel.coap;

import org.apache.camel.builder.RouteBuilder;
import org.eclipse.californium.core.CoapClient;
import org.eclipse.californium.core.CoapResponse;
import org.eclipse.californium.core.coap.CoAP;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A consumer without a port listens on the default port of its scheme (5683 for coap), as a producer without a port
 * sends to it.
 */
@ResourceLock("coap-default-port")
public class CoAPConsumerDefaultPortTest extends CoAPTestSupport {

    @Test
    void testCoAPConsumerWithDefaultPort() throws Exception {
        CoapClient client = createClient("/greeting", CoAP.DEFAULT_COAP_PORT);
        try {
            CoapResponse response = client.get();
            assertEquals("Hello World", response.getResponseText());
        } finally {
            client.shutdown();
        }
    }

    @Test
    void testProducerWithoutPortMeetsConsumerWithoutPort() {
        assertEquals("Hello World", template.requestBody("coap:localhost/greeting", null, String.class));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("coap:localhost/greeting").setBody(constant("Hello World"));
            }
        };
    }
}
