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
package org.apache.camel.support;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultContextReloadStrategyTryReloadTest {

    @Test
    void concurrentReloadCallersReceiveTheirOwnOutcome() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy() {
            @Override
            protected void reloadRoutes(Object source) {
                if ("failing-notification".equals(source)) {
                    throw new IllegalStateException("simulated route restart failure");
                }
            }
        };
        context.addService(reload);
        context.start();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> failed = executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to start the reload test");
                }
                return reload.tryReload("failing-notification");
            });
            Future<Boolean> succeeded = executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to start the reload test");
                }
                return reload.tryReload("successful-notification");
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS), "both reload callers must be ready");
            start.countDown();
            assertFalse(failed.get(10, TimeUnit.SECONDS), "the failing notification must receive false");
            assertTrue(succeeded.get(10, TimeUnit.SECONDS), "the successful notification must receive true");
            assertEquals(1, reload.getFailedCounter());
            assertEquals(1, reload.getReloadCounter());
        } finally {
            start.countDown();
            executor.shutdownNow();
            context.stop();
        }
    }

    @Test
    void criticalRotationFailureDoesNotExposeTheCallbackMessage() throws Exception {
        String secretMaterial = "never-log-this-secret-material";
        DefaultCamelContext context = new DefaultCamelContext();
        context.getRegistry().bind("criticalRotation", (SecretRotationAware) source -> {
            throw new SecretRotationException(secretMaterial);
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            assertFalse(reload.tryReload("provider-refresh"));
            assertEquals("Secret rotation listener failed", reload.getLastError().getMessage());
            assertFalse(reload.getLastError().toString().contains(secretMaterial));
        } finally {
            context.stop();
        }
    }

    @Test
    void ordinaryRotationFailureDoesNotRetainTheExceptionMessage() throws Exception {
        String secretMaterial = "also-never-log-this-secret";
        DefaultCamelContext context = new DefaultCamelContext();
        context.getRegistry().bind("advisoryRotation", (SecretRotationAware) source -> {
            throw new IllegalStateException(secretMaterial);
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            assertTrue(reload.tryReload("provider-refresh"));
            assertTrue(reload.getLastError() == null);
        } finally {
            context.stop();
        }
    }
}
