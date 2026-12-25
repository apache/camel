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
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.openfeature.contrib.providers.flagd.Config;
import dev.openfeature.contrib.providers.flagd.FlagdOptions;
import dev.openfeature.contrib.providers.flagd.FlagdProvider;
import dev.openfeature.sdk.Client;
import dev.openfeature.sdk.ErrorCode;
import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.FlagEvaluationDetails;
import dev.openfeature.sdk.MutableContext;
import dev.openfeature.sdk.MutableStructure;
import dev.openfeature.sdk.Value;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Evaluate feature flags through the OpenFeature API, with flagd or any other OpenFeature provider. */
@UriEndpoint(firstVersion = "4.23.0", scheme = "openfeature", title = "OpenFeature",
             syntax = "openfeature:domain/evaluationType",
             producerOnly = true, category = { Category.CLOUD }, headersClass = OpenFeatureConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Not read: the flag key, the targeting key and the context come from the"
                                                + " options and the CamelOpenFeature headers. With contextFromBody, a Map body"
                                                + " is the evaluation context, and any other body is ignored"),
           producerOut = @BodyType(value = { Carrier.VALUE, Carrier.TEXT }, dependsOn = "resultProperty",
                                   byOption = {
                                           @BodyType.When(option = "evaluationType", value = "boolean",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "evaluationType", value = "isEnabled",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "evaluationType", value = "variant",
                                                          carriers = Carrier.TEXT, javaType = "java.lang.String") },
                                   description = "The value of the flag: a Boolean for a boolean evaluation, which is the"
                                                 + " default when defaultValue is true or false, or else a String; the"
                                                 + " defaultValue when the flag is missing or of another type. The"
                                                 + " CamelOpenFeatureEvaluationType header overrides the evaluation type. With"
                                                 + " resultProperty the value goes to that exchange property and the body is"
                                                 + " unchanged"))
public class OpenFeatureEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(OpenFeatureEndpoint.class);
    private static final String DEFAULT_PROVIDER_BEAN = "flags";

    @UriPath
    @Metadata(required = true,
              description = "The OpenFeature domain that the provider is bound to, and whose client evaluates the flags."
                            + " The endpoints with the same domain share one provider. The provider options (provider, host,"
                            + " port, tls, certPath, deadline, flags and flagsResource) that any endpoint of the domain sets on"
                            + " its URI apply to that provider, whichever endpoint starts first (when the CamelContext starts;"
                            + " when routes are reloaded while it runs, the first endpoint that starts creates the provider),"
                            + " and an endpoint that sets no provider options uses it too. Endpoints of a domain that set the"
                            + " same provider option to different values fail, and so does an endpoint created after the"
                            + " CamelContext started that sets a provider option to another value than the provider of the"
                            + " domain was created from. Use another domain for a different provider.")
    private String domain;

    @UriPath(enums = "boolean,variant,isEnabled",
             description = "The type of flag evaluation: boolean and isEnabled both evaluate a boolean flag"
                           + " (Client.getBooleanDetails), and variant evaluates a string flag (Client.getStringDetails). It"
                           + " overrides the evaluationType option, and the CamelOpenFeatureEvaluationType header overrides"
                           + " it. When no type is set, true or false (ignoring case) in defaultValue selects a boolean"
                           + " evaluation, and any other value a string evaluation.")
    private String evaluationType;

    @UriParam
    private OpenFeatureConfiguration configuration;

    private volatile Client client;
    // the provider options set on this endpoint, and not inherited from the component configuration
    private Set<String> explicitProviderOptions = Set.of();

    public OpenFeatureEndpoint(String uri, OpenFeatureComponent component, String domain, String evaluationType,
                               OpenFeatureConfiguration configuration) {
        super(uri, component);
        this.domain = domain;
        this.evaluationType = evaluationType;
        this.configuration = configuration;
    }

    @Override
    public OpenFeatureComponent getComponent() {
        return (OpenFeatureComponent) super.getComponent();
    }

    public String getEvaluationType() {
        return evaluationType;
    }

    /**
     * The type of flag evaluation: boolean and isEnabled both evaluate a boolean flag (Client.getBooleanDetails), and
     * variant evaluates a string flag (Client.getStringDetails). It overrides the evaluationType option, and the
     * CamelOpenFeatureEvaluationType header overrides it. When no type is set, true or false (ignoring case) in
     * defaultValue selects a boolean evaluation, and any other value a string evaluation.
     */
    public void setEvaluationType(String evaluationType) {
        this.evaluationType = evaluationType;
    }

    @Override
    public Producer createProducer() {
        return new OpenFeatureProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) {
        throw new UnsupportedOperationException("OpenFeature is producer only");
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        configuration.validate();

        if (domain == null || domain.isBlank()) {
            throw new IllegalArgumentException("domain must not be blank");
        }

        client = getComponent().acquireOrRegister(domain, explicitProviderOptionValues(), this::resolveProvider);
    }

    @Override
    protected void doStop() throws Exception {
        if (client != null) {
            client = null;
            getComponent().unregisterEndpoint(domain);
        }
        super.doStop();
    }

    /**
     * Evaluate a flag from the producer path. Reads flag key, evaluation type, targeting key and context from exchange
     * headers/properties/configuration. Sets result detail headers on the exchange.
     */
    public Object evaluate(Exchange exchange) {
        String flagKey = resolveFlagKey(exchange);
        String evalType = resolveEvaluationType(exchange);
        MutableContext ctx = buildContext(exchange);
        FlagEvaluationDetails<?> details = evaluateDetails(flagKey, evalType, ctx);
        setResultHeaders(exchange, details);
        return details.getValue();
    }

    /**
     * Evaluate a flag from the language path with explicit parameters. Does not read from or write to the exchange — no
     * side effects on headers or properties.
     */
    public Object evaluate(String flagKey, String evaluationType, String targetingKey, Map<String, Object> contextMap) {
        return evaluate(flagKey, evaluationType, targetingKey, contextMap, false);
    }

    /**
     * Evaluate a flag from the language path with explicit parameters. Does not read from or write to the exchange — no
     * side effects on headers or properties.
     *
     * @param booleanFallback when the string evaluation reports that the flag is not a string flag
     *                        ({@link ErrorCode#TYPE_MISMATCH}), evaluate the flag again as a boolean, so a boolean flag
     *                        gives its value
     */
    public Object evaluate(
            String flagKey, String evaluationType, String targetingKey, Map<String, Object> contextMap,
            boolean booleanFallback) {
        MutableContext ctx = buildMutableContext(targetingKey, contextMap);
        FlagEvaluationDetails<?> details = resolveDetails(flagKey, evaluationType, ctx);
        if (booleanFallback && details.getErrorCode() == ErrorCode.TYPE_MISMATCH && !isBooleanEvaluation(evaluationType)) {
            FlagEvaluationDetails<?> booleanDetails = resolveDetails(flagKey, "boolean", ctx);
            if (booleanDetails.getErrorCode() == null) {
                details = booleanDetails;
            }
        }
        logEvaluationError(flagKey, details);
        return details.getValue();
    }

    private FlagEvaluationDetails<?> evaluateDetails(String flagKey, String evaluationType, MutableContext ctx) {
        FlagEvaluationDetails<?> details = resolveDetails(flagKey, evaluationType, ctx);
        logEvaluationError(flagKey, details);
        return details;
    }

    private FlagEvaluationDetails<?> resolveDetails(String flagKey, String evaluationType, MutableContext ctx) {
        Client c = client;
        if (c == null) {
            throw new IllegalStateException("OpenFeature endpoint is not started");
        }

        if (isBooleanEvaluation(evaluationType)) {
            boolean defaultVal = Boolean.parseBoolean(configuration.getDefaultValue());
            return c.getBooleanDetails(flagKey, defaultVal, ctx);
        }
        return c.getStringDetails(flagKey, configuration.getDefaultValue(), ctx);
    }

    private static void logEvaluationError(String flagKey, FlagEvaluationDetails<?> details) {
        if (details.getErrorCode() != null) {
            LOG.warn("OpenFeature evaluation error for flag '{}': {} - {}",
                    flagKey, details.getErrorCode(), details.getErrorMessage());
        }
    }

    @SuppressWarnings("unchecked")
    MutableContext buildContext(Exchange exchange) {
        Map<String, Object> contextMap = null;

        Object contextHeader = exchange.getMessage().getHeader(OpenFeatureConstants.EVALUATION_CONTEXT);
        if (contextHeader == null) {
            contextHeader = exchange.getProperty(OpenFeatureConstants.EVALUATION_CONTEXT);
        }
        if (contextHeader instanceof Map) {
            contextMap = (Map<String, Object>) contextHeader;
        } else if (configuration.isContextFromBody()) {
            Object body = exchange.getMessage().getBody();
            if (body instanceof Map) {
                contextMap = (Map<String, Object>) body;
            }
        }

        String targetingKey = exchange.getMessage().getHeader(OpenFeatureConstants.TARGETING_KEY, String.class);
        if (targetingKey == null) {
            targetingKey = exchange.getProperty(OpenFeatureConstants.TARGETING_KEY, String.class);
        }

        return buildMutableContext(targetingKey, contextMap);
    }

    static MutableContext buildMutableContext(String targetingKey, Map<String, Object> contextMap) {
        if (contextMap == null || contextMap.isEmpty()) {
            if (targetingKey != null) {
                return new MutableContext(targetingKey);
            }
            return new MutableContext();
        }

        Map<String, Value> attributes = new HashMap<>();
        String tk = targetingKey;
        for (Map.Entry<String, Object> entry : contextMap.entrySet()) {
            if ("targetingKey".equals(entry.getKey())) {
                if (tk == null && entry.getValue() != null) {
                    tk = String.valueOf(entry.getValue());
                }
            } else {
                attributes.put(entry.getKey(), toValue(entry.getValue()));
            }
        }

        if (tk != null) {
            return new MutableContext(tk, attributes);
        }
        return new MutableContext(attributes);
    }

    private static Value toValue(Object obj) {
        if (obj == null) {
            return new Value();
        }
        if (obj instanceof Boolean) {
            return new Value((Boolean) obj);
        }
        if (obj instanceof String) {
            return new Value((String) obj);
        }
        if (obj instanceof Integer) {
            return new Value((Integer) obj);
        }
        if (obj instanceof Long) {
            return new Value((Long) obj);
        }
        if (obj instanceof Double) {
            return new Value((Double) obj);
        }
        if (obj instanceof Number) {
            return new Value(((Number) obj).doubleValue());
        }
        if (obj instanceof Instant) {
            return new Value((Instant) obj);
        }
        if (obj instanceof Map) {
            Map<String, Value> attributes = new HashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) obj).entrySet()) {
                attributes.put(String.valueOf(entry.getKey()), toValue(entry.getValue()));
            }
            return new Value(new MutableStructure(attributes));
        }
        if (obj instanceof List) {
            List<Value> values = new ArrayList<>();
            for (Object item : (List<?>) obj) {
                values.add(toValue(item));
            }
            return new Value(values);
        }
        return new Value(String.valueOf(obj));
    }

    String resolveFlagKey(Exchange exchange) {
        String key = exchange.getMessage().getHeader(OpenFeatureConstants.FLAG_KEY, String.class);
        if (key == null) {
            key = exchange.getProperty(OpenFeatureConstants.FLAG_KEY, String.class);
        }
        if (key == null) {
            key = configuration.getFlagKey();
        }
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException(
                    "No flag key specified. Set flagKey on the endpoint or provide it via the "
                                               + OpenFeatureConstants.FLAG_KEY + " header.");
        }
        return key;
    }

    private String resolveEvaluationType(Exchange exchange) {
        String evalType = exchange.getMessage().getHeader(OpenFeatureConstants.EVALUATION_TYPE, String.class);
        if (evalType == null) {
            evalType = exchange.getProperty(OpenFeatureConstants.EVALUATION_TYPE, String.class);
        }
        if (evalType == null) {
            evalType = evaluationType;
        }
        if (evalType == null) {
            evalType = configuration.getEvaluationType();
        }
        return evalType;
    }

    private boolean isBooleanEvaluation(String evalType) {
        if ("boolean".equalsIgnoreCase(evalType) || "isEnabled".equalsIgnoreCase(evalType)) {
            return true;
        }
        if ("variant".equalsIgnoreCase(evalType)) {
            return false;
        }
        if (evalType != null && !evalType.isEmpty()) {
            throw new IllegalArgumentException(
                    "Unknown evaluationType '" + evalType + "'. Supported values: boolean, variant, isEnabled");
        }
        String dv = configuration.getDefaultValue();
        return "true".equalsIgnoreCase(dv) || "false".equalsIgnoreCase(dv);
    }

    private void setResultHeaders(Exchange exchange, FlagEvaluationDetails<?> details) {
        exchange.getMessage().removeHeader(OpenFeatureConstants.EVALUATION_VARIANT);
        exchange.getMessage().removeHeader(OpenFeatureConstants.EVALUATION_REASON);
        exchange.getMessage().removeHeader(OpenFeatureConstants.EVALUATION_ERROR_CODE);
        if (details.getVariant() != null) {
            exchange.getMessage().setHeader(OpenFeatureConstants.EVALUATION_VARIANT, details.getVariant());
        }
        if (details.getReason() != null) {
            exchange.getMessage().setHeader(OpenFeatureConstants.EVALUATION_REASON, details.getReason());
        }
        if (details.getErrorCode() != null) {
            exchange.getMessage().setHeader(OpenFeatureConstants.EVALUATION_ERROR_CODE, details.getErrorCode().name());
        }
    }

    /**
     * Creates or looks up the provider of the domain, from the configuration of this endpoint with the provider options
     * that the endpoints of the domain set on their URIs applied over it, so the provider does not depend on which
     * endpoint of the domain starts first.
     */
    private OpenFeatureComponent.ProviderRegistration resolveProvider(Map<String, String> domainProviderOptions)
            throws IOException {
        OpenFeatureConfiguration cfg = configuration.copy();
        cfg.applyProviderOptions(domainProviderOptions);
        cfg.validate();
        OpenFeatureComponent.ProviderRegistration reg = doResolveProvider(cfg);
        Map<String, String> options = cfg.providerOptions();
        // the bean name of the provider that is used, also when it is the default bean
        options.put("provider", reg.beanName);
        reg.providerOptions = options;
        return reg;
    }

    private OpenFeatureComponent.ProviderRegistration doResolveProvider(OpenFeatureConfiguration cfg) throws IOException {
        String providerRef = cfg.getProvider();
        if (providerRef != null) {
            String beanName = providerRef.startsWith("#") ? providerRef.substring(1) : providerRef;
            FeatureProvider provider = getCamelContext().getRegistry()
                    .lookupByNameAndType(beanName, FeatureProvider.class);
            if (provider == null) {
                throw new IllegalArgumentException(
                        "No FeatureProvider bean found in the registry with name: " + beanName);
            }
            OpenFeatureComponent.ProviderRegistration reg = new OpenFeatureComponent.ProviderRegistration(provider, false);
            reg.beanName = beanName;
            return reg;
        }

        FeatureProvider defaultProvider = getCamelContext().getRegistry()
                .lookupByNameAndType(DEFAULT_PROVIDER_BEAN, FeatureProvider.class);
        if (defaultProvider != null) {
            LOG.debug("Using FeatureProvider bean '{}' from registry", DEFAULT_PROVIDER_BEAN);
            OpenFeatureComponent.ProviderRegistration reg
                    = new OpenFeatureComponent.ProviderRegistration(defaultProvider, false);
            reg.beanName = DEFAULT_PROVIDER_BEAN;
            return reg;
        }

        return createFlagdProvider(cfg);
    }

    private OpenFeatureComponent.ProviderRegistration createFlagdProvider(OpenFeatureConfiguration cfg) throws IOException {
        if (cfg.getCertPath() != null && !cfg.isTls()) {
            LOG.warn("certPath is set but tls=false — certPath will be ignored");
        }

        if (cfg.getFlags() != null) {
            return createFileProviderFromContent(cfg, cfg.getFlags());
        }
        if (cfg.getFlagsResource() != null) {
            String resource = cfg.getFlagsResource();
            if (resource.startsWith("file:")) {
                return new OpenFeatureComponent.ProviderRegistration(
                        createFileProviderFromPath(cfg, resource.substring(5)), true);
            }
            String content = loadResource(resource);
            return createFileProviderFromContent(cfg, content);
        }
        if (cfg.getHost() != null) {
            FlagdOptions.FlagdOptionsBuilder builder = FlagdOptions.builder()
                    .host(cfg.getHost())
                    .port(cfg.getPort())
                    .deadline(flagdDeadline(cfg));
            if (cfg.isTls()) {
                builder.tls(true);
                if (cfg.getCertPath() != null) {
                    builder.certPath(cfg.getCertPath());
                }
            }
            return new OpenFeatureComponent.ProviderRegistration(new FlagdProvider(builder.build()), true);
        }
        throw new IllegalArgumentException(
                "No provider found for domain " + domain + ". Set a provider bean reference, register a '"
                                           + DEFAULT_PROVIDER_BEAN
                                           + "' bean of type FeatureProvider, or configure flags, flagsResource, or host for the default flagd provider.");
    }

    private static int flagdDeadline(OpenFeatureConfiguration cfg) {
        int deadline = cfg.getDeadline();
        if (deadline <= 0) {
            throw new IllegalArgumentException(
                    "deadline must be greater than 0 for the flagd provider, was: " + deadline);
        }
        return deadline;
    }

    private static FlagdProvider createFileProviderFromPath(OpenFeatureConfiguration cfg, String path) {
        FlagdOptions options = FlagdOptions.builder()
                .resolverType(Config.Resolver.FILE)
                .offlineFlagSourcePath(path)
                .deadline(flagdDeadline(cfg))
                .build();
        return new FlagdProvider(options);
    }

    private OpenFeatureComponent.ProviderRegistration createFileProviderFromContent(
            OpenFeatureConfiguration cfg, String flagContent)
            throws IOException {
        File tmp = Files.createTempFile("camel-openfeature-", ".json").toFile();
        try {
            Files.writeString(tmp.toPath(), flagContent, StandardCharsets.UTF_8);

            FlagdOptions options = FlagdOptions.builder()
                    .resolverType(Config.Resolver.FILE)
                    .offlineFlagSourcePath(tmp.getAbsolutePath())
                    .deadline(flagdDeadline(cfg))
                    .build();
            FlagdProvider provider = new FlagdProvider(options);
            OpenFeatureComponent.ProviderRegistration reg
                    = new OpenFeatureComponent.ProviderRegistration(provider, true);
            reg.tempFlagFile = tmp;
            return reg;
        } catch (Exception e) {
            Files.deleteIfExists(tmp.toPath());
            throw e;
        }
    }

    private String loadResource(String location) throws IOException {
        try (InputStream input = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), location)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public String getDomain() {
        return domain;
    }

    void setExplicitProviderOptions(Set<String> explicitProviderOptions) {
        this.explicitProviderOptions = Set.copyOf(explicitProviderOptions);
    }

    /**
     * The values of the provider options that are set on this endpoint, and not inherited from the component
     * configuration.
     */
    Map<String, String> explicitProviderOptionValues() {
        Map<String, String> answer = new LinkedHashMap<>(configuration.providerOptions());
        answer.keySet().retainAll(explicitProviderOptions);
        return answer;
    }

    /**
     * The OpenFeature domain that the provider is bound to, and whose client evaluates the flags. The endpoints with
     * the same domain share one provider. The provider options (provider, host, port, tls, certPath, deadline, flags
     * and flagsResource) that any endpoint of the domain sets on its URI apply to that provider, whichever endpoint
     * starts first (when the CamelContext starts; when routes are reloaded while it runs, the first endpoint that
     * starts creates the provider), and an endpoint that sets no provider options uses it too. Endpoints of a domain
     * that set the same provider option to different values fail, and so does an endpoint created after the
     * CamelContext started that sets a provider option to another value than the provider of the domain was created
     * from. Use another domain for a different provider.
     */
    public void setDomain(String domain) {
        this.domain = domain;
    }

    public OpenFeatureConfiguration getConfiguration() {
        return configuration;
    }

    /** The OpenFeature configuration. */
    public void setConfiguration(OpenFeatureConfiguration configuration) {
        this.configuration = configuration;
    }

    public String getResultProperty() {
        return configuration.getResultProperty();
    }

    public void setResultProperty(String resultProperty) {
        configuration.setResultProperty(resultProperty);
    }

    public String getProvider() {
        return configuration.getProvider();
    }

    public void setProvider(String provider) {
        configuration.setProvider(provider);
    }
}
