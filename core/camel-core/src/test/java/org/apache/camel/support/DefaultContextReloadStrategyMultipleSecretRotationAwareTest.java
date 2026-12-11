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

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultContextReloadStrategyMultipleSecretRotationAwareTest {

    @Test
    void oneReloadNotifiesEveryRegisteredProviderListener() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        AtomicInteger awsNotifications = new AtomicInteger();
        AtomicInteger vaultNotifications = new AtomicInteger();
        context.getRegistry().bind("awsSecretRotationListener",
                (SecretRotationAware) source -> awsNotifications.incrementAndGet());
        context.getRegistry().bind("hashicorpSecretRotationListener",
                (SecretRotationAware) source -> vaultNotifications.incrementAndGet());

        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            assertTrue(reload.tryReload("multiple-provider-rotation"));
            assertEquals(1, awsNotifications.get());
            assertEquals(1, vaultNotifications.get());
        } finally {
            context.stop();
        }
    }
}
