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
import java.util.LinkedHashMap;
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
    // per domain, the provider options that the endpoints of the domain set on their URIs, recorded while the
    // CamelContext is not started (it creates the endpoints again when it starts again), so the provider of a domain
    // does not depend on which endpoint starts first; removed when the last endpoint of the domain stops while the
    // CamelContext runs
    private final Map<String, Map<String, String>> domainProviderOptions = new ConcurrentHashMap<>();
    // per domain, the provider options of the endpoints of the domain when its last endpoint stopped while the
    // CamelContext runs (route reload, or removeRoute): the endpoints added again are created one at a time, and each
    // starts at once, so an endpoint that defines no provider uses them until an endpoint that does is added
    private final Map<String, Map<String, String>> removedDomainProviderOptions = new ConcurrentHashMap<>();

    private static class DomainBinding {
        final FeatureProvider provider;
        final boolean owned;
        int refCount;
        File tempFlagFile;
        // the provider options that the provider was created from
        Map<String, String> providerOptions = Map.of();
        // the provider options that the endpoints of the domain set on their URIs
        Map<String, String> explicitOptions = Map.of();
        // the provider options of the removed endpoints of the domain that the provider was created with, as no
        // endpoint of the domain defines a provider yet
        Map<String, String> removedOptions = Map.of();
        // created after the last endpoint of the domain was removed while the CamelContext runs: an endpoint added
        // later replaces the provider when it sets an option that no endpoint of the domain set to another value
        boolean afterRemoval;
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
        /**
         * @param domainProviderOptions the provider options that the endpoints of the domain set, which apply over the
         *                              configuration of the endpoint that creates the provider
         */
        ProviderRegistration get(Map<String, String> domainProviderOptions) throws Exception;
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
        // like the size of a seda queue, remember the provider options of the domain while the routes are set up, so
        // the endpoint of the domain that starts first creates the provider with them
        if (!getCamelContext().isStarted()) {
            recordProviderOptions(endpoint.getDomain(), endpoint.explicitProviderOptionValues());
        }
        return endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        api = OpenFeatureAPI.createIsolated();
    }

    /**
     * Records the provider options that an endpoint of the domain sets on its URI, and fails when another endpoint of
     * the domain sets one of them to another value.
     */
    private void recordProviderOptions(String domain, Map<String, String> options) {
        if (domain == null || domain.isBlank() || options.isEmpty()) {
            return;
        }
        domainProviderOptions.compute(domain, (key, recorded) -> {
            Map<String, String> answer = recorded != null ? new LinkedHashMap<>(recorded) : new LinkedHashMap<>();
            checkDomainProviderOptions(domain, answer, options);
            options.forEach(answer::putIfAbsent);
            return answer;
        });
    }

    /**
     * Fails when the endpoint sets a provider option that another endpoint of the domain sets to another value.
     */
    private static void checkDomainProviderOptions(
            String domain, Map<String, String> recorded, Map<String, String> explicitProviderOptions) {
        List<String> others = new ArrayList<>();
        List<String> wanted = new ArrayList<>();
        for (Map.Entry<String, String> option : explicitProviderOptions.entrySet()) {
            String name = option.getKey();
            if (recorded.containsKey(name) && !Objects.equals(recorded.get(name), option.getValue())) {
                others.add(name + "=" + displayValue(name, recorded.get(name), false));
                wanted.add(name + "=" + displayValue(name, option.getValue(), true));
            }
        }
        if (!others.isEmpty()) {
            throw new IllegalArgumentException(
                    "Domain " + domain + ": another endpoint of the domain sets " + String.join(", ", others)
                                               + ", and this endpoint sets " + String.join(", ", wanted)
                                               + ". The endpoints of a domain share one provider: use another domain"
                                               + " for a different provider.");
        }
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
        domainProviderOptions.clear();
        removedDomainProviderOptions.clear();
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
     *                                values as the options that the provider of the domain was created from (or is
     *                                created from, when this endpoint creates it)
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
            if (existing != null && !existing.afterRemoval) {
                checkProviderOptions(domain, existing.providerOptions, explicitProviderOptions);
                existing.explicitOptions = merge(existing.explicitOptions, explicitProviderOptions);
                existing.refCount++;
                return localApi.getClient(domain);
            }
            if (existing != null) {
                // the provider was created after the last endpoint of the domain was removed while the CamelContext
                // runs, from the options of the endpoints added since, and maybe the options of the removed endpoints
                checkDomainProviderOptions(domain, existing.explicitOptions, explicitProviderOptions);
                Map<String, String> explicit = merge(existing.explicitOptions, explicitProviderOptions);
                Map<String, String> removed = definesProvider(explicit) ? Map.of() : existing.removedOptions;
                if (merge(removed, explicit).equals(merge(existing.removedOptions, existing.explicitOptions))) {
                    existing.explicitOptions = explicit;
                    existing.removedOptions = removed;
                    existing.refCount++;
                    return localApi.getClient(domain);
                }
                // this endpoint sets an option that the provider was created with another value of, and that no
                // endpoint of the domain sets, or it is the first endpoint that defines the provider: replace the
                // provider, the clients of the domain use the provider of the domain at each evaluation
                DomainBinding binding = bind(localApi, domain, merge(removed, explicit), providerSupplier);
                binding.explicitOptions = explicit;
                binding.removedOptions = removed;
                binding.afterRemoval = true;
                binding.refCount = existing.refCount + 1;
                domainBindings.put(domain, binding);
                existing.shutdown();
                LOG.info("Domain {}: replaced the provider created with {} by a provider created with {}", domain,
                        displayOptions(existing.providerOptions), displayOptions(binding.providerOptions));
                return localApi.getClient(domain);
            }

            Map<String, String> recorded = domainProviderOptions.getOrDefault(domain, Map.of());
            // an endpoint created after the CamelContext started is not recorded
            checkDomainProviderOptions(domain, recorded, explicitProviderOptions);
            Map<String, String> explicit = merge(recorded, explicitProviderOptions);
            Map<String, String> removedOptions = removedDomainProviderOptions.get(domain);
            Map<String, String> removed = removedOptions == null || definesProvider(explicit) ? Map.of() : removedOptions;
            DomainBinding binding = bind(localApi, domain, merge(removed, explicit), providerSupplier);
            binding.explicitOptions = explicit;
            binding.removedOptions = removed;
            binding.afterRemoval = removedOptions != null;
            domainBindings.put(domain, binding);
            removedDomainProviderOptions.remove(domain);
            return localApi.getClient(domain);
        }
    }

    /**
     * Creates the provider with the given provider options applied over the configuration of the endpoint, and sets it
     * as the provider of the domain.
     */
    private DomainBinding bind(
            OpenFeatureAPI localApi, String domain, Map<String, String> providerOptions, ProviderSupplier providerSupplier)
            throws Exception {
        ProviderRegistration reg = providerSupplier.get(providerOptions);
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
        return binding;
    }

    private static Map<String, String> merge(Map<String, String> options, Map<String, String> overrides) {
        Map<String, String> answer = new LinkedHashMap<>(options);
        answer.putAll(overrides);
        return answer;
    }

    /**
     * Whether the provider options define the provider: a provider bean, inline flags, a flags resource or a host.
     */
    private static boolean definesProvider(Map<String, String> options) {
        return options.get("provider") != null || options.get("flags") != null || options.get("flagsResource") != null
                || options.get("host") != null;
    }

    private static String displayOptions(Map<String, String> options) {
        List<String> answer = new ArrayList<>();
        options.forEach((name, value) -> {
            if (value != null) {
                answer.add(name + "=" + displayValue(name, value, false));
            }
        });
        return String.join(", ", answer);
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

    /**
     * The provider options that the provider of the domain was created from, or null when the domain has no provider.
     */
    Map<String, String> providerOptions(String domain) {
        DomainBinding binding = domainBindings.get(domain);
        return binding != null ? binding.providerOptions : null;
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
                    if (getCamelContext().isStarted()) {
                        // the last endpoint of the domain is removed while the CamelContext runs (route reload, or
                        // removeRoute): the endpoints added later are not recorded, and each starts when it is
                        // created, so keep the options of the removed endpoints for an endpoint that defines no
                        // provider (such as the endpoint of the language) until an endpoint that does is added
                        domainProviderOptions.remove(domain);
                        Map<String, String> removed = merge(binding.removedOptions, binding.explicitOptions);
                        if (removed.isEmpty()) {
                            removedDomainProviderOptions.remove(domain);
                        } else {
                            removedDomainProviderOptions.put(domain, removed);
                        }
                    }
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
