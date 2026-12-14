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
package org.apache.camel.oaipmh;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the OAI-PMH endpoint validates its parameters during initialization and rejects invalid values with a
 * clear {@link IllegalArgumentException}.
 *
 * <p>
 * Each test creates a standalone {@link DefaultCamelContext} (no {@code CamelTestSupport}) so that the context
 * lifecycle is fully controlled and failures during {@code doInit()} are observable via {@code context.start()}.
 */
class OAIPMHEndpointValidationTest {

    @Test
    void invalidFromDateThrowsAtStartup() {
        Exception thrown = assertThrows(Exception.class, () -> {
            try (CamelContext ctx = new DefaultCamelContext()) {
                ctx.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("oaipmh://localhost:9999/oai/request?from=2020-13-45").to("mock:result");
                    }
                });
                ctx.start();
            }
        });
        assertRootCauseContains(thrown, "Invalid 'from' date format");
    }

    @Test
    void invalidUntilDateThrowsAtStartup() {
        Exception thrown = assertThrows(Exception.class, () -> {
            try (CamelContext ctx = new DefaultCamelContext()) {
                ctx.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("oaipmh://localhost:9999/oai/request?until=2021-02-30T00:00:00Z").to("mock:result");
                    }
                });
                ctx.start();
            }
        });
        assertRootCauseContains(thrown, "Invalid 'until' date format");
    }

    @Test
    void invalidVerbThrowsAtStartup() {
        Exception thrown = assertThrows(Exception.class, () -> {
            try (CamelContext ctx = new DefaultCamelContext()) {
                ctx.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("oaipmh://localhost:9999/oai/request?verb=BadVerb").to("mock:result");
                    }
                });
                ctx.start();
            }
        });
        assertRootCauseContains(thrown, "Invalid 'verb' option");
    }

    @Test
    void validParametersDoNotThrow() {
        assertDoesNotThrow(() -> {
            try (CamelContext ctx = new DefaultCamelContext()) {
                ctx.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("oaipmh://localhost:9999/oai/request"
                             + "?verb=ListRecords&from=2020-01-01&until=2020-12-31T23:59:59Z&metadataPrefix=oai_dc")
                                .to("mock:result");
                    }
                });
                ctx.start();
                ctx.stop();
            }
        });
    }

    /**
     * Walks the exception cause chain and asserts that at least one {@link IllegalArgumentException} is found whose
     * message contains the expected substring.
     */
    private static void assertRootCauseContains(Throwable thrown, String expectedSubstring) {
        Throwable current = thrown;
        while (current != null) {
            if (current instanceof IllegalArgumentException && current.getMessage() != null
                    && current.getMessage().contains(expectedSubstring)) {
                return; // found the expected IAE
            }
            current = current.getCause();
        }
        // Build a readable failure message with the full cause chain
        StringBuilder chain = new StringBuilder();
        current = thrown;
        while (current != null) {
            chain.append(current.getClass().getName()).append(": ").append(current.getMessage()).append("\n");
            current = current.getCause();
        }
        assertTrue(false,
                "Expected an IllegalArgumentException containing '" + expectedSubstring
                          + "' in the cause chain, but got:\n" + chain);
    }
}
