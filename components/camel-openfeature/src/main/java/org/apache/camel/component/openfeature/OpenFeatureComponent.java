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
package org.apache.camel.component.openfeature;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.openfeature.sdk.Client;
import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.OpenFeatureAPI;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component("openfeature")
public class OpenFeatureComponent extends DefaultComponent {

    private static final Logger LOG = LoggerFactory.getLogger(OpenFeatureComponent.class);

    @Metadata(description = "The shared configuration of the endpoints: each endpoint starts with a copy of it.")
    private OpenFeatureConfiguration configuration = new OpenFeatureConfiguration();

    private volatile OpenFeatureAPI api;
    private final Map<String, DomainBinding> domainBindings = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> domainLocks = new ConcurrentHashMap<>();
    // one wrapper per provider bean, so a bean that several domains use is still one provider of the API
    private final Map<FeatureProvider, FeatureProvider> sharedProviders
            = Collections.synchronizedMap(new IdentityHashMap<>());

    private static class DomainBinding {
        final FeatureProvider provider;
        final boolean owned;
        int refCount;
        File tempFlagFile;
        // the provider options of the endpoint that created the provider
        Map<String, String> providerOptions = Map.of();
        private final AtomicBoolean shutdownCalled = new AtomicBoolean();

        DomainBinding(FeatureProvider provider, boolean owned) {
            this.provider = provider;
            this.owned = owned;
            this.refCount = 1;
        }

        void shutdown() {
            if (!shutdownCalled.compareAndSet(false, true)) {
                return;
            }
            if (owned) {
                try {
                    provider.shutdown();
                } catch (Exception e) {
                    LOG.debug("Error shutting down owned provider: {}", e.getMessage(), e);
                }
            }

            if (tempFlagFile != null) {
                try {
                    Files.deleteIfExists(tempFlagFile.toPath());
                } catch (IOException e) {
                    LOG.debug("Error deleting temp flag file: {}", e.getMessage(), e);
                }
                tempFlagFile = null;
            }
        }
    }

    static class ProviderRegistration {
        final FeatureProvider provider;
        final boolean owned;
        File tempFlagFile;
        // the name of the provider bean, or null for a provider that the endpoint creates
        String beanName;
        // the provider options that the provider was created from
        Map<String, String> providerOptions = Map.of();

        ProviderRegistration(FeatureProvider provider, boolean owned) {
            this.provider = provider;
            this.owned = owned;
        }
    }

    @FunctionalInterface
    interface ProviderSupplier {
        ProviderRegistration get() throws Exception;
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        String domain = remaining;
        String evaluationType = null;
        int idx = remaining.indexOf('/');
        if (idx >= 0) {
            domain = remaining.substring(0, idx);
            String pathValue = remaining.substring(idx + 1);
            if (!pathValue.isBlank()) {
                evaluationType = pathValue;
            }
        }
        OpenFeatureEndpoint endpoint = new OpenFeatureEndpoint(uri, this, domain, evaluationType, configuration.copy());
        // the provider options set on this endpoint, and not inherited from the component configuration
        Set<String> explicitProviderOptions = new LinkedHashSet<>();
        for (String key : parameters.keySet()) {
            String name = OpenFeatureConfiguration.providerOptionName(key);
            if (name != null) {
                explicitProviderOptions.add(name);
            }
        }
        endpoint.setExplicitProviderOptions(explicitProviderOptions);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        api = OpenFeatureAPI.createIsolated();
    }

    @Override
    protected void doStop() throws Exception {
        if (api == null) {
            return;
        }

        OpenFeatureAPI localApi = api;
        api = null;

        for (Map.Entry<String, DomainBinding> bindingEntry : domainBindings.entrySet()) {
            Object lock = domainLocks.computeIfAbsent(bindingEntry.getKey(), k -> new Object());
            synchronized (lock) {
                bindingEntry.getValue().shutdown();
            }
        }
        domainBindings.clear();
        domainLocks.clear();
        try {
            // shuts down every provider of the API: the providers that the component does not own are registered
            // through a SharedFeatureProvider, whose shutdown does nothing
            localApi.shutdown();
        } catch (Exception e) {
            LOG.debug("Error shutting down OpenFeature API: {}", e.getMessage(), e);
        }
        sharedProviders.clear();
        super.doStop();
    }

    /**
     * Gives the client of the domain, and sets up the provider of the domain when it has none yet.
     *
     * @param explicitProviderOptions the provider options that the endpoint sets itself, which must have the same
     *                                values as the options that the provider of the domain was created from
     */
    Client acquireOrRegister(String domain, Map<String, String> explicitProviderOptions, ProviderSupplier providerSupplier)
            throws Exception {
        if (api == null) {
            throw new IllegalStateException("OpenFeature component is not started");
        }

        Object lock = domainLocks.computeIfAbsent(domain, k -> new Object());
        synchronized (lock) {
            OpenFeatureAPI localApi = api;
            if (localApi == null) {
                throw new IllegalStateException("OpenFeature component is stopping or has been stopped");
            }

            DomainBinding existing = domainBindings.get(domain);
            if (existing != null) {
                checkProviderOptions(domain, existing.providerOptions, explicitProviderOptions);
                existing.refCount++;
                return localApi.getClient(domain);
            }

            ProviderRegistration reg = providerSupplier.get();
            FeatureProvider apiProvider = reg.owned
                    ? reg.provider : sharedProviders.computeIfAbsent(reg.provider, SharedFeatureProvider::new);
            try {
                localApi.setProviderAndWait(domain, apiProvider);
            } catch (Exception e) {
                if (reg.owned) {
                    try {
                        reg.provider.shutdown();
                    } catch (Exception suppressed) {
                        e.addSuppressed(suppressed);
                    }
                }
                if (reg.tempFlagFile != null) {
                    try {
                        Files.deleteIfExists(reg.tempFlagFile.toPath());
                    } catch (IOException suppressed) {
                        e.addSuppressed(suppressed);
                    }
                }
                throw e;
            }
            DomainBinding binding = new DomainBinding(reg.provider, reg.owned);
            binding.tempFlagFile = reg.tempFlagFile;
            binding.providerOptions = reg.providerOptions;
            domainBindings.put(domain, binding);
            return localApi.getClient(domain);
        }
    }

    private static void checkProviderOptions(
            String domain, Map<String, String> createdWith, Map<String, String> explicitProviderOptions) {
        List<String> created = new ArrayList<>();
        List<String> wanted = new ArrayList<>();
        for (Map.Entry<String, String> option : explicitProviderOptions.entrySet()) {
            String name = option.getKey();
            String existingValue = createdWith.get(name);
            if (!Objects.equals(existingValue, option.getValue())) {
                created.add(name + "=" + displayValue(name, existingValue, false));
                wanted.add(name + "=" + displayValue(name, option.getValue(), true));
            }
        }
        if (!created.isEmpty()) {
            throw new IllegalArgumentException(
                    "Domain " + domain + " already uses a provider created with " + String.join(", ", created)
                                               + "; this endpoint sets " + String.join(", ", wanted)
                                               + ". Use another domain for a different provider.");
        }
    }

    private static String displayValue(String name, String value, boolean other) {
        if (value == null) {
            return "(not set)";
        }
        if ("flags".equals(name)) {
            // the inline flag definitions can be long, so they are not shown
            return other ? "(other inline flag definitions)" : "(inline flag definitions)";
        }
        return value;
    }

    void unregisterEndpoint(String domain) {
        Object lock = domainLocks.computeIfAbsent(domain, k -> new Object());
        synchronized (lock) {
            DomainBinding binding = domainBindings.get(domain);
            if (binding != null) {
                binding.refCount--;
                if (binding.refCount <= 0) {
                    domainBindings.remove(domain);
                    binding.shutdown();
                }
            }
        }
    }

    public OpenFeatureConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The shared configuration of the endpoints: each endpoint starts with a copy of it.
     */
    public void setConfiguration(OpenFeatureConfiguration configuration) {
        this.configuration = configuration;
    }
}
