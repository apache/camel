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

import org.apache.camel.component.hashicorp.vault.vault.HashicorpVaultReloadTriggerTask;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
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
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Checks version polling against a live Vault Testcontainers instance rather than an HTTP stub. */
class HashicorpVaultReloadTriggerTaskContainerIT {

    @RegisterExtension
    static final HashicorpVaultService service = HashicorpServiceFactory.createService();

    @Test
    void detectsARealKvV2VersionChangeAndReloads() throws Exception {
        VaultEndpoint endpoint = VaultEndpoint.create(service.host(), service.port());
        endpoint.setScheme("http");
        VaultTemplate vault = new VaultTemplate(endpoint, new TokenAuthentication(service.token()));
        var secrets = vault.opsForKeyValue("secret", VaultKeyValueOperationsSupport.KeyValueBackend.versioned());
        secrets.put("tracked-secret", Map.of("password", "version-one"));

        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.getVaultConfiguration().hashicorp().setHost(service.host());
        context.getVaultConfiguration().hashicorp().setPort(String.valueOf(service.port()));
        context.getVaultConfiguration().hashicorp().setScheme("http");
        context.getVaultConfiguration().hashicorp().setToken(service.token());
        context.getVaultConfiguration().hashicorp().setSecrets("tracked-secret");
        context.getRegistry().bind("vaultRotationProbe", (SecretRotationAware) source -> {
        });
        context.start();

        HashicorpVaultReloadTriggerTask task = new HashicorpVaultReloadTriggerTask();
        task.setCamelContext(context);
        try {
            task.start();
            task.run(); // establish the live Vault version observed at startup
            secrets.put("tracked-secret", Map.of("password", "version-two"));
            task.run();

            assertEquals(1, reload.getReloadCounter(), "a new KV v2 version must trigger a real context reload");
            assertEquals(1, task.getUpdates().size());
        } finally {
            task.shutdown();
            context.stop();
        }
    }

    @Test
    void criticalRefreshFailureDoesNotExposeSecretMaterial() throws Exception {
        String secretMaterial = "vault-test-secret-material-must-not-leak";
        VaultEndpoint endpoint = VaultEndpoint.create(service.host(), service.port());
        endpoint.setScheme("http");
        VaultTemplate vault = new VaultTemplate(endpoint, new TokenAuthentication(service.token()));
        var secrets = vault.opsForKeyValue("secret", VaultKeyValueOperationsSupport.KeyValueBackend.versioned());
        secrets.put("tracked-secret", Map.of("password", "version-one"));

        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.getVaultConfiguration().hashicorp().setHost(service.host());
        context.getVaultConfiguration().hashicorp().setPort(String.valueOf(service.port()));
        context.getVaultConfiguration().hashicorp().setScheme("http");
        context.getVaultConfiguration().hashicorp().setToken(service.token());
        context.getVaultConfiguration().hashicorp().setSecrets("tracked-secret");
        context.getRegistry().bind("failingRotationProbe", (SecretRotationAware) source -> {
            throw new SecretRotationException(secretMaterial);
        });
        context.start();

        HashicorpVaultReloadTriggerTask task = new HashicorpVaultReloadTriggerTask();
        task.setCamelContext(context);
        try {
            task.start();
            task.run(); // establish the observed KV v2 version before rotating it
            secrets.put("tracked-secret", Map.of("password", "version-two"));
            task.run();

            assertEquals(1, reload.getFailedCounter(), "the real Vault version change must reach a failed refresh");
            assertEquals("Secret rotation listener failed", reload.getLastError().getMessage());
            assertFalse(reload.getLastError().toString().contains(secretMaterial));
        } finally {
            task.shutdown();
            context.stop();
        }
    }
}
