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
package org.apache.camel.test.infra.common.services;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The singleton service is registered on this class and inherited by its two nested classes, so three test classes use
 * it, as the test classes of a module use the singleton of a test-infra service.
 */
class SingletonServiceTest {

    private static final AtomicInteger INITIALIZATIONS = new AtomicInteger();
    private static final AtomicInteger SHUTDOWN_HOOKS = new AtomicInteger();

    @RegisterExtension
    static SingletonService<InfrastructureService> service
            = new SingletonService<>(new CountingService(INITIALIZATIONS), "camel-test-infra-common-singleton-service-test") {
                @Override
                protected void registerShutdownHook() {
                    SHUTDOWN_HOOKS.incrementAndGet();
                }
            };

    @AfterAll
    static void initializedOnceWithOneShutdownHook() {
        assertEquals(1, INITIALIZATIONS.get(), "the service is initialized once");
        assertEquals(1, SHUTDOWN_HOOKS.get(), "one shutdown hook is registered, however many test classes use the service");
    }

    @Test
    void usesTheService() {
        assertEquals(1, INITIALIZATIONS.get());
    }

    // surefire and failsafe run one launcher execution, with a root store of its own, per test class when they reuse
    // forks: each execution initializes the singleton again, on the same instance
    @Test
    void registersOneShutdownHookAcrossLauncherExecutions() {
        AtomicInteger initializations = new AtomicInteger();
        AtomicInteger shutdownHooks = new AtomicInteger();
        SingletonService<InfrastructureService> singleton
                = new SingletonService<>(new CountingService(initializations), "another-launcher-execution") {
                    @Override
                    protected void registerShutdownHook() {
                        shutdownHooks.incrementAndGet();
                    }
                };

        singleton.doInitializeService("another-launcher-execution");
        singleton.doInitializeService("another-launcher-execution");

        assertEquals(2, initializations.get());
        assertEquals(1, shutdownHooks.get());
    }

    @Nested
    class SecondTestClass {
        @Test
        void usesTheService() {
            assertEquals(1, INITIALIZATIONS.get());
        }
    }

    @Nested
    class ThirdTestClass {
        @Test
        void usesTheService() {
            assertEquals(1, INITIALIZATIONS.get());
        }
    }

    private static final class CountingService implements InfrastructureService {
        private final AtomicInteger initializations;

        CountingService(AtomicInteger initializations) {
            this.initializations = initializations;
        }

        @Override
        public void registerProperties() {
            // NO-OP
        }

        @Override
        public void initialize() {
            initializations.incrementAndGet();
        }

        @Override
        public void shutdown() {
            // NO-OP
        }
    }
}
