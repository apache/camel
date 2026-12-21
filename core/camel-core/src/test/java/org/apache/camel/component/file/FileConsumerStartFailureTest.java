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
package org.apache.camel.component.file;

import java.io.PrintWriter;
import java.io.StringWriter;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.strategy.FileIdempotentChangedRepositoryReadLockStrategy;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A file consumer that fails to start reports the cause, not a NullPointerException on its scheduler.
 */
class FileConsumerStartFailureTest extends ContextTestSupport {

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry registry = super.createCamelRegistry();
        // an idempotent read lock without its idempotent repository fails when it starts
        registry.bind("myLock", new FileIdempotentChangedRepositoryReadLockStrategy());
        return registry;
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void startFailureKeepsCause() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(fileUri("?initialDelay=0&delay=10&exclusiveReadLockStrategy=#myLock")).routeId("files")
                        .autoStartup(false)
                        .to("mock:result");
            }
        });
        context.start();

        Exception e = assertThrows(Exception.class, () -> context.getRouteController().startRoute("files"));
        assertTrue(stackTrace(e).contains("idempotentRepository must be specified"), stackTrace(e));
        for (Throwable t = e; t != null; t = t.getCause()) {
            assertFalse(t instanceof NullPointerException, stackTrace(e));
        }
        assertNotEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("files"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "idempotent", "idempotent-changed", "idempotent-rename" })
    void idempotentReadLockWithoutRepositoryFailsEarly(String readLock) {
        context.start();

        Exception e = assertThrows(Exception.class, () -> context.getEndpoint(fileUri("?noop=true&readLock=" + readLock)));
        String trace = stackTrace(e);
        assertTrue(trace.contains("IdempotentRepository must be configured when using readLock=" + readLock), trace);
        assertTrue(trace.contains("set the idempotentRepository option"), trace);
    }

    private static String stackTrace(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
