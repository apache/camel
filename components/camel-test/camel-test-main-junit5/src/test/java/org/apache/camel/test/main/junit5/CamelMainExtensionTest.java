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
package org.apache.camel.test.main.junit5;

import java.util.List;
import java.util.Optional;

import org.apache.camel.BeanInject;
import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.ServiceStatus;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestInstances;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CamelMainExtensionTest {

    @Test
    void shouldCloseTheContextWhenTestInstanceInitializationFails() throws Exception {
        BrokenFixture fixture = new BrokenFixture();
        ExtensionContext context = mock(ExtensionContext.class);
        TestInstances instances = mock(TestInstances.class);
        when(instances.getAllInstances()).thenReturn(List.of(fixture));
        when(context.getRequiredTestInstances()).thenReturn(instances);
        Mockito.<Class<?>> when(context.getRequiredTestClass()).thenReturn(BrokenFixture.class);
        when(context.getTestMethod()).thenReturn(Optional.of(Fixture.class.getDeclaredMethod("ordinaryTest")));

        RuntimeCamelException error = assertThrows(RuntimeCamelException.class,
                () -> CamelMainContext.builder(context).build());
        assertEquals("The method invalidBean should not have any parameter.", error.getMessage());
        assertEquals(ServiceStatus.Stopped, fixture.context.getStatus());
    }

    @Test
    void shouldRestoreInjectionWhenReturningToTheSharedContext() throws Exception {
        Fixture fixture = new Fixture();
        ExtensionContext context = mock(ExtensionContext.class);
        ExtensionContext parent = mock(ExtensionContext.class);
        ExtensionContext.Store store = mock(ExtensionContext.Store.class);
        TestInstances instances = mock(TestInstances.class);
        when(instances.getAllInstances()).thenReturn(List.of(fixture));
        when(context.getRequiredTestInstances()).thenReturn(instances);
        Mockito.<Class<?>> when(context.getRequiredTestClass()).thenReturn(Fixture.class);
        when(context.getTestMethod()).thenReturn(Optional.of(Fixture.class.getDeclaredMethod("ordinaryTest")));
        when(context.getTestInstanceLifecycle()).thenReturn(Optional.of(TestInstance.Lifecycle.PER_CLASS));
        when(context.getParent()).thenReturn(Optional.of(parent));
        when(parent.getStore(any())).thenReturn(store);

        try (CamelMainContext shared = CamelMainContext.builder(context).build();
             DefaultCamelContext methodContext = new DefaultCamelContext()) {
            when(store.getOrComputeIfAbsent(any(), any(), Mockito.eq(CamelMainContext.class))).thenReturn(shared);
            CamelMainExtension extension = new CamelMainExtension();
            fixture.context = methodContext;
            extension.beforeEach(context);
            assertSame(methodContext, fixture.context);

            shared.markInjectionForRestore();
            extension.beforeEach(context);
            assertSame(shared.context(), fixture.context);

            fixture.context = methodContext;
            extension.beforeEach(context);
            assertSame(methodContext, fixture.context);
        }
    }

    @CamelMainTest(properties = "camel.main.routesIncludePattern=classpath:no-routes/*.xml")
    static class Fixture {
        @BeanInject
        CamelContext context;

        void ordinaryTest() {
        }
    }

    static class BrokenFixture extends Fixture {
        @ReplaceInRegistry
        String invalidBean(String value) {
            return value;
        }
    }
}
