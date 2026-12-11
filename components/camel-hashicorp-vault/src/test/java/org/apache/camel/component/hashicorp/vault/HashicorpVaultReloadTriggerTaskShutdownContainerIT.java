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
package org.apache.camel.component.hashicorp.vault;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.component.hashicorp.vault.vault.HashicorpVaultReloadTriggerTask;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.test.infra.hashicorp.vault.services.HashicorpServiceFactory;
import org.apache.camel.test.infra.hashicorp.vault.services.HashicorpVaultService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.vault.authentication.TokenAuthentication;
import org.springframework.vault.client.VaultEndpoint;
import org.springframework.vault.core.VaultKeyValueOperationsSupport;
import org.springframework.vault.core.VaultTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies HashiCorp Vault task shutdown waits for an in-progress live KV v2 refresh. */
class HashicorpVaultReloadTriggerTaskShutdownContainerIT {

    @RegisterExtension
    static final HashicorpVaultService service = HashicorpServiceFactory.createService();

    @Test
    void shutdownWaitsForAnInFlightVaultRefresh() throws Exception {
        VaultEndpoint endpoint = VaultEndpoint.create(service.host(), service.port());
        endpoint.setScheme(service.scheme());
        VaultTemplate vault = new VaultTemplate(endpoint, new TokenAuthentication(service.token()));
        var secrets = vault.opsForKeyValue("secret", VaultKeyValueOperationsSupport.KeyValueBackend.versioned());
        secrets.put("tracked-secret", Map.of("password", "version-one"));

        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        var configuration = context.getVaultConfiguration().hashicorp();
        configuration.setHost(service.host());
        configuration.setPort(String.valueOf(service.port()));
        configuration.setScheme(service.scheme());
        configuration.setToken(service.token());
        configuration.setSecrets("tracked-secret");
        context.getRegistry().bind("blockingVaultRotationProbe", (SecretRotationAware) source -> {
            callbackEntered.countDown();
            if (!releaseCallback.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting to release the Vault refresh callback");
            }
        });
        context.start();

        HashicorpVaultReloadTriggerTask task = new HashicorpVaultReloadTriggerTask();
        task.setCamelContext(context);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            task.start();
            task.run(); // establish the KV v2 baseline
            secrets.put("tracked-secret", Map.of("password", "version-two"));

            Future<?> refresh = executor.submit(task::run);
            assertTrue(callbackEntered.await(10, TimeUnit.SECONDS),
                    "the live Vault version change must enter the refresh callback");
            CountDownLatch shutdownRequested = new CountDownLatch(1);
            Future<?> shutdown = executor.submit(() -> {
                shutdownRequested.countDown();
                task.shutdown();
                return null;
            });
            assertTrue(shutdownRequested.await(5, TimeUnit.SECONDS), "the shutdown call must be scheduled");
            assertThrows(TimeoutException.class, () -> shutdown.get(150, TimeUnit.MILLISECONDS),
                    "shutdown must wait for run() to finish before closing the Vault client");

            releaseCallback.countDown();
            refresh.get(10, TimeUnit.SECONDS);
            shutdown.get(10, TimeUnit.SECONDS);
            assertEquals(1, reload.getReloadCounter());
            assertTrue(task.getUpdates().isEmpty(), "shutdown clears the task state after the refresh completes");
        } finally {
            releaseCallback.countDown();
            executor.shutdownNow();
            task.shutdown();
            context.stop();
        }
    }
}
