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
package org.apache.camel.oauth;

import java.net.URI;
import java.util.Optional;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.OAuthClientAuthenticationFactory;
import org.apache.camel.spi.OAuthClientConfig;
import org.apache.camel.spi.OAuthTokenValidationResult;
import org.apache.camel.spi.annotations.JdkService;

/**
 * Default implementation of {@link OAuthClientAuthenticationFactory} that resolves OAuth 2.0 bearer tokens using the
 * Client Credentials grant, or the Token Exchange grant (RFC 8693) on behalf of the caller of an exchange.
 * <p/>
 * Delegates token acquisition and caching to {@link OAuthClientCredentialsTokenResolver} and
 * {@link OAuthTokenExchangeResolver}.
 */
@JdkService(OAuthClientAuthenticationFactory.FACTORY)
public class DefaultOAuthClientAuthenticationFactory implements OAuthClientAuthenticationFactory {

    private static final String CLIENT_CREDENTIALS = "client-credentials";
    private static final String TOKEN_EXCHANGE = "token-exchange";
    // the exchange property where the OAuth consumers (the HTTP consumers with an oauthProfile, the MCP server and
    // A2A) keep the validation result of the caller
    private static final String TOKEN_VALIDATION_RESULT_PROPERTY = "CamelOAuthTokenValidationResult";

    private final OAuthClientCredentialsTokenResolver resolver = new OAuthClientCredentialsTokenResolver();
    private final OAuthTokenExchangeResolver tokenExchangeResolver = new OAuthTokenExchangeResolver();

    @Override
    public String resolveToken(OAuthClientConfig config) throws Exception {
        validateConfig(config);
        return resolver.resolveToken(config);
    }

    @Override
    public String resolveToken(CamelContext context, String profileName) throws Exception {
        String prefix = "camel.oauth." + profileName + ".";
        rejectTokenExchange(context, prefix, profileName);
        OAuthClientConfig config = resolveProfileConfig(context, prefix);
        return resolveToken(config);
    }

    @Override
    public String resolveToken(CamelContext context) throws Exception {
        String prefix = "camel.oauth.";
        rejectTokenExchange(context, prefix, "default");
        OAuthClientConfig config = resolveProfileConfig(context, prefix);
        return resolveToken(config);
    }

    @Override
    public String resolveToken(Exchange exchange, String profileName) throws Exception {
        CamelContext context = exchange.getContext();
        String prefix = "camel.oauth." + profileName + ".";
        if (!isTokenExchange(context, prefix)) {
            return resolveToken(context, profileName);
        }
        OAuthClientConfig config = resolveProfileConfig(context, prefix);
        validateConfig(config);
        requireHttps(config.getTokenEndpoint(),
                resolveOptionalProperty(context, prefix + "allow-insecure-http").map(Boolean::parseBoolean).orElse(false),
                profileName);
        return tokenExchangeResolver.resolveToken(
                config, resolveTokenExchangeParameters(context, prefix), callerToken(exchange, profileName));
    }

    /**
     * The token exchange request carries the token of the caller, so a plain HTTP token endpoint needs an explicit
     * opt-in, as the endpoints of a validation profile do.
     */
    private static void requireHttps(String tokenEndpoint, boolean allowInsecureHttp, String profileName) {
        String scheme = URI.create(tokenEndpoint).getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !("http".equalsIgnoreCase(scheme) && allowInsecureHttp)) {
            throw new IllegalArgumentException(
                    "OAuth profile " + profileName + " sends the token of the caller to " + tokenEndpoint
                                               + ", which must use HTTPS; set allow-insecure-http=true only for local development");
        }
    }

    /**
     * The validated token of the caller of the exchange, on whose behalf a token exchange profile acts. Without it the
     * token exchange fails: it never falls back to the client credentials grant, nor sends a request without a token.
     */
    private static String callerToken(Exchange exchange, String profileName) {
        Object validation = exchange.getProperty(TOKEN_VALIDATION_RESULT_PROPERTY);
        if (!(validation instanceof OAuthTokenValidationResult result) || !result.isValid()) {
            throw new OAuthException(
                    "Cannot exchange the token of the caller with OAuth profile " + profileName
                                     + ": the exchange has no validated caller (exchange property "
                                     + TOKEN_VALIDATION_RESULT_PROPERTY
                                     + "). Validate the caller with an OAuth profile that has retain-token=true.");
        }
        String token = result.getBearerToken();
        if (token == null) {
            throw new OAuthException(
                    "Cannot exchange the token of the caller with OAuth profile " + profileName
                                     + ": the validation profile of the caller does not keep the token. Set retain-token=true on it.");
        }
        return token;
    }

    private OAuthTokenExchangeResolver.Parameters resolveTokenExchangeParameters(CamelContext context, String prefix) {
        return new OAuthTokenExchangeResolver.Parameters(
                resolveNonBlankProperty(context, prefix + "subject-token-type")
                        .orElse(OAuthTokenExchangeResolver.ACCESS_TOKEN_TYPE),
                resolveNonBlankProperty(context, prefix + "audience").orElse(null),
                resolveNonBlankProperty(context, prefix + "resource").orElse(null),
                resolveNonBlankProperty(context, prefix + "requested-token-type").orElse(null));
    }

    private void rejectTokenExchange(CamelContext context, String prefix, String profileName) {
        if (isTokenExchange(context, prefix)) {
            throw new IllegalArgumentException(
                    "OAuth profile " + profileName + " uses grant-type=" + TOKEN_EXCHANGE
                                               + ", which acts on behalf of the caller of an exchange: it cannot be resolved without the exchange");
        }
    }

    private boolean isTokenExchange(CamelContext context, String prefix) {
        // a blank value is refused too: it must not select the client's own identity in place of the caller's
        String grantType = resolveOptionalProperty(context, prefix + "grant-type").map(String::trim).orElse(CLIENT_CREDENTIALS);
        if (TOKEN_EXCHANGE.equals(grantType)) {
            return true;
        }
        if (CLIENT_CREDENTIALS.equals(grantType)) {
            return false;
        }
        throw new IllegalArgumentException(
                "Unsupported OAuth property " + prefix + "grant-type=" + grantType + ", expected " + CLIENT_CREDENTIALS
                                           + " or " + TOKEN_EXCHANGE);
    }

    private Optional<String> resolveNonBlankProperty(CamelContext context, String key) {
        return resolveOptionalProperty(context, key).map(String::trim).filter(value -> !value.isEmpty());
    }

    private OAuthClientConfig resolveProfileConfig(CamelContext context, String prefix) {
        OAuthClientConfig config = new OAuthClientConfig();

        // Required
        config.setClientId(resolveRequiredProperty(context, prefix + "client-id"));
        config.setClientSecret(resolveRequiredProperty(context, prefix + "client-secret"));
        config.setTokenEndpoint(resolveRequiredProperty(context, prefix + "token-endpoint"));

        // Optional
        resolveOptionalProperty(context, prefix + "scope")
                .ifPresent(config::setScope);
        resolveOptionalProperty(context, prefix + "cache-tokens")
                .map(Boolean::parseBoolean)
                .ifPresent(config::setCacheTokens);
        resolveOptionalProperty(context, prefix + "cached-tokens-default-expiry-seconds")
                .map(Long::parseLong)
                .ifPresent(config::setCachedTokensDefaultExpirySeconds);
        resolveOptionalProperty(context, prefix + "cached-tokens-expiration-margin-seconds")
                .map(Long::parseLong)
                .ifPresent(config::setCachedTokensExpirationMarginSeconds);

        return config;
    }

    private String resolveRequiredProperty(CamelContext ctx, String key) {
        return resolveOptionalProperty(ctx, key)
                .orElseThrow(() -> new IllegalArgumentException("Required OAuth property not found: " + key));
    }

    private Optional<String> resolveOptionalProperty(CamelContext ctx, String key) {
        return ctx.getPropertiesComponent().resolveProperty(key);
    }

    private void validateConfig(OAuthClientConfig config) {
        if (config.getClientId() == null || config.getClientId().isBlank()) {
            throw new IllegalArgumentException("OAuth clientId is required");
        }
        if (config.getClientSecret() == null || config.getClientSecret().isBlank()) {
            throw new IllegalArgumentException("OAuth clientSecret is required");
        }
        if (config.getTokenEndpoint() == null || config.getTokenEndpoint().isBlank()) {
            throw new IllegalArgumentException("OAuth tokenEndpoint is required");
        }
    }
}
