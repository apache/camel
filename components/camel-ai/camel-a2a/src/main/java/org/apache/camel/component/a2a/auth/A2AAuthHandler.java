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
package org.apache.camel.component.a2a.auth;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.a2a.A2AConfiguration;
import org.apache.camel.component.a2a.A2AConstants;
import org.apache.camel.component.a2a.model.AgentCard;
import org.apache.camel.component.a2a.model.SecurityRequirement;
import org.apache.camel.component.a2a.model.SecurityScheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Authentication coordinator for the A2A component. Delegates to {@link A2ASecuritySchemeHandler} implementations based
 * on the agent card's declared security schemes and security requirements.
 */
public class A2AAuthHandler {

    private static final Logger LOG = LoggerFactory.getLogger(A2AAuthHandler.class);

    private final A2AConfiguration configuration;
    private final Map<String, A2ASecuritySchemeHandler> handlers;

    public A2AAuthHandler(A2AConfiguration configuration, Map<String, A2ASecuritySchemeHandler> handlers) {
        this.configuration = configuration;
        this.handlers = handlers;
    }

    /**
     * Apply authentication headers to a producer exchange. Selects the appropriate scheme handler based on the resolved
     * card's security schemes and configuration hints.
     */
    public void applyProducerAuth(Exchange exchange, CamelContext context) {
        applyProducerAuth(exchange, context, null);
    }

    /**
     * Apply authentication headers to a producer exchange using the given card's security schemes.
     */
    public void applyProducerAuth(Exchange exchange, CamelContext context, AgentCard card) {
        resolveProducerAuth(exchange, context, card, false, () -> false);
    }

    /**
     * Resolves producer credentials without leaving secrets on the route exchange.
     */
    public ProducerAuth resolveProducerAuth(Exchange exchange, CamelContext context, AgentCard card) {
        return resolveProducerAuth(exchange, context, card, () -> false);
    }

    /** Resolves credentials for a request whose HTTPS client can supply the indicated transport credential. */
    public ProducerAuth resolveProducerAuth(
            Exchange exchange, CamelContext context, AgentCard card, BooleanSupplier mutualTls) {
        return resolveProducerAuth(exchange, context, card, true, mutualTls);
    }

    private ProducerAuth resolveProducerAuth(
            Exchange exchange, CamelContext context, AgentCard card, boolean restoreHeaders, BooleanSupplier mutualTls) {
        List<SecurityRequirement> requirements = resolveRequirements(card);
        if (requirements.isEmpty()) {
            LOG.debug("No A2A security requirements found — request will be unauthenticated");
            return ProducerAuth.empty();
        }

        // the error names why each alternative failed: a credential that is configured but cannot be acquired, such
        // as the token of an oauthProfile, is not hidden by a later alternative that has no credential configured
        List<RuntimeException> failures = new ArrayList<>();
        for (SecurityRequirement requirement : requirements) {
            Map<String, Object> originalHeaders = snapshotHeaders(exchange);
            try {
                ProducerAuth auth = applyProducerRequirement(exchange, context, card, requirement, mutualTls);
                if (restoreHeaders) {
                    restoreHeaders(exchange, originalHeaders);
                } else {
                    // the handlers of the schemes each set their own credential header: leave the combined
                    // credentials of the requirement on the message, such as the cookies of several cookie schemes
                    auth.getHeaders().forEach(exchange.getMessage()::setHeader);
                }
                return auth;
            } catch (RuntimeException e) {
                LOG.debug("An A2A security requirement of the agent card could not be satisfied: {}", e.getMessage());
                failures.add(e);
                restoreHeaders(exchange, originalHeaders);
            }
        }

        RuntimeException lastFailure = failures.isEmpty() ? null : failures.get(failures.size() - 1);
        String reasons = failures.stream().map(Throwable::getMessage).collect(Collectors.joining("; "));
        RuntimeCamelException error = new RuntimeCamelException(
                "No A2A security requirement could be satisfied" + (reasons.isEmpty() ? "" : ": " + reasons), lastFailure);
        // the cause is the last failure; the earlier ones keep their stack traces as suppressed exceptions
        failures.stream().filter(f -> f != lastFailure).forEach(error::addSuppressed);
        throw error;
    }

    /**
     * Validate credentials from an incoming consumer request. Returns a user profile on success, or null if
     * {@code validateAuth} is disabled. Throws {@link SecurityException} if validation fails.
     */
    public A2AUserProfile validateConsumerAuth(Exchange exchange, AgentCard card) {
        if (!configuration.isValidateAuth()) {
            return null;
        }

        List<SecurityRequirement> requirements = resolveRequirements(card);
        if (requirements.isEmpty()) {
            throw new SecurityException(
                    "validateAuth is enabled but agent card declares no security requirements — rejecting request (fail closed)");
        }

        SecurityException lastFailure = null;
        A2AUserProfile selected = null;
        SecurityRequirement validatedWithoutProfile = null;
        for (SecurityRequirement requirement : requirements) {
            try {
                A2AUserProfile profile = validateRequirement(exchange, card, requirement);
                // the profile that identifies the caller, such as the profile of a validated token, is preferred
                // over the profile of a shared credential, such as an API key, whatever the order of the
                // alternatives: nothing later can be preferred over it, so it is used right away
                if (profile != null && profile.identifiesCaller()) {
                    return profile;
                }
                if (profile == null) {
                    // the requirement is satisfied but its handler produced no caller profile, such as an mTLS
                    // handler that authenticates the transport without identifying the caller: keep the first such
                    // requirement so the request can be rejected naming it, rather than an unrelated later failure,
                    // when no alternative yields a usable profile
                    if (validatedWithoutProfile == null) {
                        validatedWithoutProfile = requirement;
                    }
                } else {
                    // keep the first satisfiable shared-credential profile, but keep evaluating the later
                    // alternatives in case one of them identifies the caller and should be preferred
                    selected = selectProfile(selected, profile);
                }
            } catch (SecurityException e) {
                // a token validated for a requirement that is not satisfied, such as one missing a required scope,
                // is not the credential the caller is authenticated with
                exchange.removeProperty(A2AConstants.OAUTH_TOKEN_VALIDATION_RESULT);
                lastFailure = e;
            }
        }

        if (selected != null) {
            return selected;
        }
        if (validatedWithoutProfile != null) {
            // fail closed with the real reason: a requirement validated but could not identify the caller, so name
            // its scheme rather than report an unrelated credential another alternative was missing
            throw new SecurityException(
                    "A2A security requirement [" + schemeNames(validatedWithoutProfile)
                                        + "] validated but produced no caller profile — rejecting request (fail closed)");
        }
        throw lastFailure != null
                ? lastFailure
                : new SecurityException("No security requirement could be satisfied");
    }

    /** The scheme names of a requirement, to name in an error the requirement that produced no caller profile. */
    private static String schemeNames(SecurityRequirement requirement) {
        return String.join(", ", requirement.asScopeMap().keySet());
    }

    private ProducerAuth applyProducerRequirement(
            Exchange exchange, CamelContext context, AgentCard card, SecurityRequirement requirement,
            BooleanSupplier mutualTls) {
        Map<String, List<String>> requirementSchemes = requirement.asScopeMap();
        if (requirementSchemes.isEmpty()) {
            return ProducerAuth.empty();
        }

        ProducerAuth auth = new ProducerAuth();
        for (String schemeName : requirementSchemes.keySet()) {
            SecurityScheme scheme = resolveScheme(card, schemeName);
            boolean satisfied;

            if (scheme.getMtlsSecurityScheme() != null) {
                satisfied = mutualTls.getAsBoolean();
            } else {
                A2ASecuritySchemeHandler handler = resolveHandler(schemeName, scheme);
                if (isQueryApiKey(scheme)) {
                    String apiKey = configuration.getApiKey();
                    satisfied = apiKey != null;
                    if (satisfied) {
                        auth.addQueryParameter(resolveApiKeyName(scheme), apiKey);
                    }
                } else {
                    // Only send a credential set by this handler, even when the message already has that header.
                    Set<String> credentialHeaderNames = credentialHeaderNames(scheme);
                    credentialHeaderNames.forEach(exchange.getMessage()::removeHeader);
                    handler.applyCredentials(exchange, scheme, configuration, context);
                    satisfied = copyHeaders(exchange, auth, credentialHeaderNames);
                }
            }

            if (!satisfied) {
                throw new RuntimeCamelException(
                        "No producer credentials configured for A2A security scheme " + schemeName + " of type "
                                                + scheme.getType() + " (" + credentialHint(scheme) + ")");
            }
        }
        return auth;
    }

    private A2AUserProfile validateRequirement(Exchange exchange, AgentCard card, SecurityRequirement requirement) {
        Map<String, List<String>> requirementSchemes = requirement.asScopeMap();
        if (requirementSchemes.isEmpty()) {
            throw new SecurityException("Empty security requirement cannot satisfy validateAuth=true");
        }

        A2AUserProfile selectedProfile = null;
        for (Map.Entry<String, List<String>> entry : requirementSchemes.entrySet()) {
            String schemeName = entry.getKey();
            SecurityScheme scheme = resolveScheme(card, schemeName);
            A2ASecuritySchemeHandler handler = resolveHandler(schemeName, scheme);
            A2AUserProfile profile = handler.validateCredentials(exchange, scheme, configuration);
            validateScopes(schemeName, entry.getValue(), profile);
            selectedProfile = selectProfile(selectedProfile, profile);
        }
        return selectedProfile;
    }

    private SecurityScheme resolveScheme(AgentCard card, String schemeName) {
        if (card == null || card.getSecuritySchemes() == null || !card.getSecuritySchemes().containsKey(schemeName)) {
            throw new SecurityException("A2A security requirement references missing scheme: " + schemeName);
        }
        SecurityScheme scheme = card.getSecuritySchemes().get(schemeName);
        scheme.validate();
        return scheme;
    }

    private A2ASecuritySchemeHandler resolveHandler(String schemeName, SecurityScheme scheme) {
        A2ASecuritySchemeHandler handler = handlers.get(scheme.getType());
        if (handler == null) {
            throw new SecurityException(
                    "No security scheme handler available for A2A scheme " + schemeName + " of type " + scheme.getType());
        }
        return handler;
    }

    private static void validateScopes(String schemeName, List<String> requiredScopes, A2AUserProfile profile) {
        if (requiredScopes == null || requiredScopes.isEmpty()) {
            return;
        }
        if (profile == null || profile.getScopes().isEmpty()) {
            throw new SecurityException(
                    "A2A security scheme " + schemeName + " requires scopes that cannot be verified");
        }
        if (!profile.getScopes().containsAll(requiredScopes)) {
            throw new SecurityException(
                    "A2A security scheme " + schemeName + " is missing required scopes: " + requiredScopes);
        }
    }

    /**
     * The profile of a requirement with several schemes is the one that identifies the caller, such as the profile of a
     * validated token, whatever the order of the schemes: the profile of a shared credential, such as an API key, only
     * names its scheme.
     */
    private static A2AUserProfile selectProfile(A2AUserProfile current, A2AUserProfile candidate) {
        if (current == null) {
            return candidate;
        }
        if (candidate == null) {
            return current;
        }
        if (candidate.identifiesCaller() && !current.identifiesCaller()) {
            return candidate;
        }
        if (candidate.ownerKey() != null && current.ownerKey() == null) {
            return candidate;
        }
        return current;
    }

    /**
     * Resolves and prioritizes security schemes from the card, using config hints to determine order. If
     * {@code oauthProfile} is configured, OAuth2/OIDC schemes come first. If {@code bearerToken} is configured, HTTP
     * bearer schemes come first. If {@code apiKey} is configured, API key schemes come first.
     */
    List<Map.Entry<String, SecurityScheme>> resolveSchemes(AgentCard card) {
        if (card == null || card.getSecuritySchemes() == null || card.getSecuritySchemes().isEmpty()) {
            return Collections.emptyList();
        }

        List<Map.Entry<String, SecurityScheme>> all = new ArrayList<>(card.getSecuritySchemes().entrySet());
        Set<String> preferredTypes = resolvePreferredSchemeTypes();
        if (!preferredTypes.isEmpty()) {
            all.sort((a, b) -> {
                boolean aMatch = preferredTypes.contains(a.getValue().getType());
                boolean bMatch = preferredTypes.contains(b.getValue().getType());
                if (aMatch == bMatch) {
                    return 0;
                }
                return aMatch ? -1 : 1;
            });
        }
        return all;
    }

    private List<SecurityRequirement> resolveRequirements(AgentCard card) {
        if (card == null || card.getSecuritySchemes() == null || card.getSecuritySchemes().isEmpty()) {
            return Collections.emptyList();
        }
        if (card.getSecurityRequirements() != null && !card.getSecurityRequirements().isEmpty()) {
            return card.getSecurityRequirements();
        }

        List<SecurityRequirement> requirements = new ArrayList<>();
        for (Map.Entry<String, SecurityScheme> entry : resolveSchemes(card)) {
            requirements.add(SecurityRequirement.of(entry.getKey(), List.of()));
        }
        return requirements;
    }

    private Set<String> resolvePreferredSchemeTypes() {
        if (configuration.getOauthProfile() != null) {
            return Set.of("oauth2", "openIdConnect");
        }
        if (configuration.getBearerToken() != null) {
            return Set.of("http");
        }
        if (configuration.getApiKey() != null) {
            return Set.of("apiKey");
        }
        return Set.of();
    }

    private Set<String> credentialHeaderNames(SecurityScheme scheme) {
        Set<String> headers = new LinkedHashSet<>();
        switch (scheme.getType()) {
            case "apiKey" -> {
                String location = resolveApiKeyLocation(scheme);
                if ("header".equals(location)) {
                    headers.add(resolveApiKeyName(scheme));
                } else if ("cookie".equals(location)) {
                    headers.add(A2AConstants.HEADER_COOKIE);
                }
            }
            case "http", "oauth2", "openIdConnect" -> headers.add(A2AConstants.HEADER_AUTHORIZATION);
            default -> {
            }
        }
        return headers;
    }

    /**
     * The endpoint option that provides the credential of a scheme, for the error when none is configured.
     */
    private static String credentialHint(SecurityScheme scheme) {
        return switch (scheme.getType()) {
            case "mtls" -> "use HTTPS and configure sslContextParameters with a client key";
            case "apiKey" -> "configure apiKey on the endpoint";
            case "http" -> "configure oauthProfile or bearerToken on the endpoint";
            case "oauth2", "openIdConnect" -> "configure oauthProfile on the endpoint";
            default -> "a scheme of this type sends no credential header that the producer can add to the request";
        };
    }

    private boolean isQueryApiKey(SecurityScheme scheme) {
        return "apiKey".equals(scheme.getType()) && "query".equals(resolveApiKeyLocation(scheme));
    }

    private String resolveApiKeyLocation(SecurityScheme scheme) {
        String location = scheme.getLocation();
        return location != null ? location : "header";
    }

    private String resolveApiKeyName(SecurityScheme scheme) {
        String name = scheme.getName();
        return name != null && !name.isBlank() ? name : configuration.getApiKeyHeader();
    }

    private static Map<String, Object> snapshotHeaders(Exchange exchange) {
        return new LinkedHashMap<>(exchange.getMessage().getHeaders());
    }

    private static void restoreHeaders(Exchange exchange, Map<String, Object> headers) {
        exchange.getMessage().getHeaders().clear();
        exchange.getMessage().getHeaders().putAll(headers);
    }

    private static boolean copyHeaders(Exchange exchange, ProducerAuth auth, Set<String> headerNames) {
        boolean copied = false;
        for (String headerName : headerNames) {
            String value = exchange.getMessage().getHeader(headerName, String.class);
            if (value != null) {
                auth.addHeader(headerName, value);
                copied = true;
            }
        }
        return copied;
    }

    public static final class ProducerAuth {
        private final Map<String, String> headers = new LinkedHashMap<>();
        private final Map<String, String> queryParameters = new LinkedHashMap<>();

        private static ProducerAuth empty() {
            return new ProducerAuth();
        }

        public Map<String, String> getHeaders() {
            return Collections.unmodifiableMap(headers);
        }

        public Map<String, String> getQueryParameters() {
            return Collections.unmodifiableMap(queryParameters);
        }

        private void addHeader(String name, String value) {
            if (A2AConstants.HEADER_COOKIE.equalsIgnoreCase(name)) {
                // each cookie scheme of a requirement contributes its own cookie pairs: send them all in one header
                headers.merge(A2AConstants.HEADER_COOKIE, value, (first, second) -> first + "; " + second);
            } else {
                headers.put(name, value);
            }
        }

        private void addQueryParameter(String name, String value) {
            queryParameters.put(name, value);
        }
    }
}
