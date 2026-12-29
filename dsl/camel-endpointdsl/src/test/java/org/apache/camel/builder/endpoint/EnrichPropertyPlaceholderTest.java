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
package org.apache.camel.builder.endpoint;

import java.util.Properties;

import org.apache.camel.component.log.LogEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * For the enrich EIP, an Endpoint DSL builder can resolve the property placeholders in its option values itself. The
 * option is the marker of a log endpoint: each test reads it from the endpoint that the EIP created.
 */
public class EnrichPropertyPlaceholderTest extends BaseEndpointDslTest {

    public EnrichPropertyPlaceholderTest() {
        // each test adds its route after it has set the properties
        testConfiguration().withUseRouteBuilder(false);
    }

    @Test
    public void optionalPlaceholderTakesEffectWhenThePropertyHasAValue() throws Exception {
        assertMarker("{{?myMarker}}", "audit");
    }

    @Test
    public void plusSignInAPropertyValueStaysAPlusSign() throws Exception {
        assertMarker("{{myMarker}}", "a+b");
    }

    @Test
    public void percentEncodedCharacterInAPropertyValueStaysEncoded() throws Exception {
        assertMarker("{{myMarker}}", "a%20b");
    }

    private void assertMarker(String markerOption, String marker) throws Exception {
        Properties prop = new Properties();
        prop.put("myMarker", marker);
        context.getPropertiesComponent().setInitialProperties(prop);

        context.addRoutes(new EndpointRouteBuilder() {
            @Override
            public void configure() {
                from(direct("start")).enrich(log("enriched").marker(markerOption));
            }
        });
        context.start();

        template.sendBody("direct:start", "Hello World");

        // the enrich EIP creates the endpoint for the first message
        LogEndpoint endpoint = (LogEndpoint) context.getEndpoints().stream().filter(e -> e instanceof LogEndpoint)
                .findFirst().orElse(null);
        assertNotNull(endpoint, "The enrich EIP created no log endpoint");
        assertEquals(marker, endpoint.getMarker());
    }

}
