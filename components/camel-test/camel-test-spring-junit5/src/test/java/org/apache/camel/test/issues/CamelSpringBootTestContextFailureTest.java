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
package org.apache.camel.test.issues;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.spring.junit5.CamelSpringBootTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestContextManager;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A test class that cannot be prepared must not prevent the CamelContext of later test classes in the same JVM from
 * being started, and must say why when there is no CamelContext (CAMEL-28638).
 */
public class CamelSpringBootTestContextFailureTest {

    @AfterEach
    public void resetFlags() {
        DefaultCamelContext.clearOptions();
        System.clearProperty("skipStartingCamelContext");
    }

    @Test
    public void testFlagsClearedWhenSpringContextFailsToLoad() throws Exception {
        TestContextManager manager = new TestContextManager(BrokenContext.class);
        manager.beforeTestClass();

        assertThrows(IllegalStateException.class, () -> manager.prepareTestInstance(new BrokenContext()));

        assertFlagsCleared();
    }

    @Test
    public void testNoCamelContext() throws Exception {
        TestContextManager manager = new TestContextManager(NoCamelContext.class);
        manager.beforeTestClass();

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> manager.prepareTestInstance(new NoCamelContext()));

        assertTrue(e.getMessage().contains("No CamelContext found"), e.getMessage());
        assertTrue(e.getMessage().contains(NoCamelContext.class.getName()), e.getMessage());
        assertTrue(e.getMessage().contains("@EnableAutoConfiguration"), e.getMessage());
        assertFlagsCleared();
    }

    private static void assertFlagsCleared() {
        assertFalse(DefaultCamelContext.isNoStart());
        assertNull(System.getProperty("skipStartingCamelContext"));
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = BrokenConfiguration.class)
    static class BrokenContext {
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = EmptyConfiguration.class)
    static class NoCamelContext {
    }

    @Configuration
    static class BrokenConfiguration {
        @Bean
        String broken() {
            throw new IllegalArgumentException("Forced");
        }
    }

    @Configuration
    static class EmptyConfiguration {
    }
}
