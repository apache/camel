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
package org.apache.camel.component.smooks;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmooksLazyStartProducerTest extends CamelTestSupport {

    @Test
    void testLazyStartProducerTrue() throws Exception {
        SmooksEndpoint endpoint = context.getEndpoint("smooks://edi-to-xml-smooks-config.xml?lazyStartProducer=true",
                SmooksEndpoint.class);
        assertTrue(endpoint.isLazyStartProducer());
    }

    @Test
    void testLazyStartProducerFalse() throws Exception {
        SmooksEndpoint endpoint = context.getEndpoint("smooks://edi-to-xml-smooks-config.xml?lazyStartProducer=false",
                SmooksEndpoint.class);
        assertFalse(endpoint.isLazyStartProducer());
    }

    @Test
    void testLazyStartProducerDefault() throws Exception {
        SmooksEndpoint endpoint = context.getEndpoint("smooks://edi-to-xml-smooks-config.xml", SmooksEndpoint.class);
        assertFalse(endpoint.isLazyStartProducer());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                // No routes needed for this test
            }
        };
    }
}
