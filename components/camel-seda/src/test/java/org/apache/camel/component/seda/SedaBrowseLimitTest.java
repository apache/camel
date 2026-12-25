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
package org.apache.camel.component.seda;

import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.BrowsableEndpoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SedaBrowseLimitTest {

    private CamelContext context;
    private ProducerTemplate template;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        template = context.createProducerTemplate();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void testBrowseLimitDoesNotLimitExchangesConfiguredInUri() {
        String uri = "seda:browse?browseLimit=1";
        context.start();

        template.sendBody(uri, "first");
        template.sendBody(uri, "second");
        template.sendBody(uri, "third");

        SedaEndpoint endpoint = context.getEndpoint(uri, SedaEndpoint.class);

        assertEquals(1, endpoint.getBrowseLimit());
        assertEquals(List.of("first", "second", "third"), bodies(endpoint));
    }

    @Test
    void testBrowseLimitRemainsAvailableThroughBrowsableEndpoint() {
        context.start();
        SedaEndpoint endpoint = context.getEndpoint("seda:browse", SedaEndpoint.class);
        BrowsableEndpoint browsableEndpoint = endpoint;

        assertEquals(100, browsableEndpoint.getBrowseLimit());
        browsableEndpoint.setBrowseLimit(1);
        assertEquals(1, browsableEndpoint.getBrowseLimit());

        template.sendBody("seda:browse", "first");
        template.sendBody("seda:browse", "second");

        assertEquals(List.of("first", "second"), bodies(endpoint));
    }

    private static List<String> bodies(SedaEndpoint endpoint) {
        return endpoint.getExchanges().stream()
                .map(exchange -> exchange.getMessage().getBody(String.class))
                .toList();
    }
}
