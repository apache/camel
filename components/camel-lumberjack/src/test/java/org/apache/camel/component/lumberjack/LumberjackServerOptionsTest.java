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
package org.apache.camel.component.lumberjack;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.lumberjack.io.LumberjackServer;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the workerCount, maximumPoolSize and backlog options reach the Lumberjack server, and that invalid
 * values fail the startup.
 */
public class LumberjackServerOptionsTest {

    @Test
    public void defaultValues() throws Exception {
        try (CamelContext camel = new DefaultCamelContext()) {
            LumberjackServer server = createServer(camel, "lumberjack:127.0.0.1:0");
            assertEquals(16, server.getWorkerCount());
            assertEquals(16, server.getMaximumPoolSize());
            assertEquals(100, server.getBacklog());
        }
    }

    @Test
    public void configuredValues() throws Exception {
        try (CamelContext camel = new DefaultCamelContext()) {
            LumberjackServer server = createServer(camel, "lumberjack:127.0.0.1:0?workerCount=3&maximumPoolSize=5&backlog=7");
            assertEquals(3, server.getWorkerCount());
            assertEquals(5, server.getMaximumPoolSize());
            assertEquals(7, server.getBacklog());
        }
    }

    @Test
    public void zeroWorkerCountFailsStartup() throws Exception {
        assertStartupFails("lumberjack:127.0.0.1:0?workerCount=0", "workerCount");
    }

    @Test
    public void zeroMaximumPoolSizeFailsStartup() throws Exception {
        assertStartupFails("lumberjack:127.0.0.1:0?maximumPoolSize=0", "maximumPoolSize");
    }

    @Test
    public void negativeBacklogFailsStartup() throws Exception {
        assertStartupFails("lumberjack:127.0.0.1:0?backlog=-1", "backlog");
    }

    private static LumberjackServer createServer(CamelContext camel, String uri) throws Exception {
        LumberjackEndpoint endpoint = camel.getEndpoint(uri, LumberjackEndpoint.class);
        return endpoint.createConsumer(exchange -> {
        }).getLumberjackServer();
    }

    private static void assertStartupFails(String uri, String option) throws Exception {
        try (CamelContext camel = new DefaultCamelContext()) {
            camel.addRoutes(new RouteBuilder() {
                public void configure() {
                    from(uri).to("mock:result");
                }
            });
            Exception e = assertThrows(Exception.class, camel::start);
            IllegalArgumentException cause = ObjectHelper.getException(IllegalArgumentException.class, e);
            assertNotNull(cause, () -> "Unexpected error: " + e);
            assertTrue(cause.getMessage().contains("The " + option + " must be at least 1"), cause.getMessage());
        }
    }
}
