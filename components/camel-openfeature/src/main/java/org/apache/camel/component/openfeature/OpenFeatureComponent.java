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
import org.apache.camel.RuntimeCamelException;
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
    private final Map<String, DomainState> domains = new ConcurrentHashMap<>();
    // the domains whose provider is created when the domain first evaluates a flag
    private final Set<String> pendingDomains = ConcurrentHashMap.newKeySet();
    // one wrapper per provider bean, so a bean that several domains use is still one provider of the API
    private final Map<FeatureProvider, FeatureProvider> sharedProviders
            = Collections.synchronizedMap(new IdentityHashMap<>());
    // per domain, the provider options that the endpoints of the domain set on their URIs, recorded while the
    // CamelContext is not started (it creates the endpoints again when it starts again), so the provider of a domain
    // does not depend on which endpoint starts first; removed when the last endpoint of the domain stops while the
    // CamelContext runs
    private final Map<String, Map<String, String>> domainProviderOptions = new ConcurrentHashMap<>();

    /**
     * The started endpoints of a domain, and its provider.
     */
    private static final class DomainState {
        // the provider options that each started endpoint of the domain sets on its URI
        final Map<Object, Map<String, String>> endpointOptions = new LinkedHashMap<>();
        // how each started endpoint of the domain creates the provider
        final Map<Object, ProviderSupplier> providerSuppliers = new LinkedHashMap<>();
        // the provider of the domain, null when it has none
        DomainBinding binding;
        // the last endpoint of the domain was removed while the CamelContext runs: the provider is created when the
        // domain first evaluates a flag, or when an endpoint that a route does not create starts
        boolean pending;

        Map<String, String> explicitOptions() {
            Map<String, String> answer = new LinkedHashMap<>();
            endpointOptions.values().forEach(answer::putAll);
            return answer;
        }

        void add(Object owner, Map<String, String> explicitProviderOptions, ProviderSupplier providerSupplier) {
            endpointOptions.put(owner, explicitProviderOptions);
            providerSuppliers.put(owner, providerSupplier);
        }

        boolean remove(Object owner) {
            providerSuppliers.remove(owner);
            return endpointOptions.remove(owner) != null;
        }
    }

    private static class DomainBinding {
        final FeatureProvider provider;
        final boolean owned;
        File tempFlagFile;
        // the provider options that the provider was created from
        Map<String, String> providerOptions = Map.of();
        private final AtomicBoolean shutdownCalled = new AtomicBoolean();

        DomainBinding(FeatureProvider provider, boolean owned) {
            this.provider = provider;
            this.owned = owned;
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

        for (DomainState state : domains.values()) {
            synchronized (state) {
                if (state.binding != null) {
                    state.binding.shutdown();
                    state.binding = null;
                }
            }
        }
        domains.clear();
        pendingDomains.clear();
        domainProviderOptions.clear();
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
     * @param owner                   the endpoint, which {@link #unregisterEndpoint(Object, String)} is called with
     *                                when it stops
     * @param explicitProviderOptions the provider options that the endpoint sets itself, which must have the same
     *                                values as the options that the provider of the domain was created from (or is
     *                                created from, when this endpoint creates it)
     */
    Client acquireOrRegister(
            Object owner, String domain, Map<String, String> explicitProviderOptions, ProviderSupplier providerSupplier)
            throws Exception {
        if (api == null) {
            throw new IllegalStateException("OpenFeature component is not started");
        }

        DomainState state = domains.computeIfAbsent(domain, k -> new DomainState());
        synchronized (state) {
            OpenFeatureAPI localApi = api;
            if (localApi == null) {
                throw new IllegalStateException("OpenFeature component is stopping or has been stopped");
            }

            boolean creatingRoute = isCreatingRoute();
            if (state.binding == null && state.pending && !creatingRoute && !state.providerSuppliers.isEmpty()) {
                // an endpoint that a route does not create (such as of toD) is checked against the provider of the
                // routes, as before any reload
                createProvider(localApi, domain, state, state.providerSuppliers.values().iterator().next());
            }
            if (state.binding != null) {
                checkProviderOptions(domain, state.binding.providerOptions, explicitProviderOptions);
                state.add(owner, explicitProviderOptions, providerSupplier);
                return localApi.getClient(domain);
            }

            // an endpoint created after the CamelContext started is not recorded
            checkDomainProviderOptions(domain,
                    merge(domainProviderOptions.getOrDefault(domain, Map.of()), state.explicitOptions()),
                    explicitProviderOptions);
            state.add(owner, explicitProviderOptions, providerSupplier);
            if (state.pending && creatingRoute) {
                // the routes of the domain are added again after its last endpoint was removed while the CamelContext
                // runs (route reload, or removeRoute and addRoutes): they are created one at a time, and each endpoint
                // starts at once, so the provider is created when the domain first evaluates a flag, with the options
                // of all the endpoints of the domain by then
                return localApi.getClient(domain);
            }
            try {
                createProvider(localApi, domain, state, providerSupplier);
            } catch (Exception e) {
                state.remove(owner);
                throw e;
            }
            return localApi.getClient(domain);
        }
    }

    /**
     * Creates the provider of a domain whose last endpoint was removed while the CamelContext runs, when it has none
     * yet. Called before each evaluation.
     */
    void ensureProvider(String domain) {
        if (pendingDomains.isEmpty() || !pendingDomains.contains(domain)) {
            return;
        }
        DomainState state = domains.get(domain);
        if (state == null) {
            return;
        }
        synchronized (state) {
            if (state.binding != null || state.providerSuppliers.isEmpty()) {
                return;
            }
            OpenFeatureAPI localApi = api;
            if (localApi == null) {
                throw new IllegalStateException("OpenFeature component is stopping or has been stopped");
            }
            try {
                createProvider(localApi, domain, state, state.providerSuppliers.values().iterator().next());
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeCamelException(e);
            }
        }
    }

    /**
     * Whether a route is being created in this thread: its endpoints are created and started while it is.
     */
    private boolean isCreatingRoute() {
        return getCamelContext().getCamelContextExtension().getCreateRoute() != null;
    }

    /**
     * Creates the provider of the domain with the provider options that the endpoints of the domain set applied over
     * the configuration of the endpoint, and sets it as the provider of the domain.
     */
    private void createProvider(
            OpenFeatureAPI localApi, String domain, DomainState state, ProviderSupplier providerSupplier)
            throws Exception {
        Map<String, String> options = merge(domainProviderOptions.getOrDefault(domain, Map.of()), state.explicitOptions());
        ProviderRegistration reg = providerSupplier.get(options);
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
        state.binding = binding;
        state.pending = false;
        pendingDomains.remove(domain);
    }

    private static Map<String, String> merge(Map<String, String> options, Map<String, String> overrides) {
        Map<String, String> answer = new LinkedHashMap<>(options);
        answer.putAll(overrides);
        return answer;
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
        DomainState state = domains.get(domain);
        if (state == null) {
            return null;
        }
        synchronized (state) {
            return state.binding != null ? state.binding.providerOptions : null;
        }
    }

    void unregisterEndpoint(Object owner, String domain) {
        DomainState state = domains.get(domain);
        if (state == null) {
            return;
        }
        synchronized (state) {
            if (!state.remove(owner) || !state.endpointOptions.isEmpty()) {
                return;
            }
            if (state.binding != null) {
                state.binding.shutdown();
                state.binding = null;
            }
            if (getCamelContext().isStarted()) {
                // the last endpoint of the domain is removed while the CamelContext runs (route reload, or
                // removeRoute): the endpoints added later are not recorded
                domainProviderOptions.remove(domain);
                state.pending = true;
                pendingDomains.add(domain);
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
