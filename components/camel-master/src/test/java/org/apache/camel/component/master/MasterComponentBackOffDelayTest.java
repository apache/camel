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
package org.apache.camel.component.master;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.cluster.FileLockClusterService;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A backOffDelay of 0 or less is rejected by the scheduler of the consumer when the leadership is taken, so it must
 * fail the start of the component instead of leaving the node as the leader without a consumer.
 */
public class MasterComponentBackOffDelayTest {

    @TempDir
    Path root;

    private DefaultCamelContext context;

    @AfterEach
    void tearDown() {
        if (context != null) {
            context.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(longs = { 0, -1 })
    void testInvalidBackOffDelayFailsStartup(long backOffDelay) throws Exception {
        createContext(backOffDelay);

        Exception e = assertThrows(Exception.class, () -> context.start());
        IllegalArgumentException cause = findCause(e);
        assertTrue(cause.getMessage().contains("backOffDelay"), cause.getMessage());
        assertTrue(cause.getMessage().contains("was: " + backOffDelay), cause.getMessage());
    }

    @Test
    void testPositiveBackOffDelayStarts() throws Exception {
        createContext(1);

        assertDoesNotThrow(() -> context.start());
    }

    private void createContext(long backOffDelay) throws Exception {
        FileLockClusterService service = new FileLockClusterService();
        service.setId("node");
        service.setRoot(root.toString());
        service.setAcquireLockDelay(1, TimeUnit.SECONDS);
        service.setAcquireLockInterval(1, TimeUnit.SECONDS);

        context = new DefaultCamelContext();
        context.disableJMX();
        context.addService(service);

        // the component is initialized when it is looked up, so the option is set after its doInit
        MasterComponent master = context.getComponent("master", MasterComponent.class);
        master.setBackOffDelay(backOffDelay);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("master:ns:direct:start").routeId("master-route").to("mock:result");
            }
        });
    }

    private static IllegalArgumentException findCause(Throwable e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof IllegalArgumentException iae) {
                return iae;
            }
            t = t.getCause();
        }
        throw new AssertionError("No IllegalArgumentException in the cause chain", e);
    }
}
