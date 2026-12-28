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

import java.util.Optional;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.OAuthClientAuthenticationFactory;
import org.apache.camel.spi.OAuthClientConfig;
import org.apache.camel.spi.OAuthTokenValidationResult;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.annotations.JdkService;

/**
 * Default implementation of {@link OAuthClientAuthenticationFactory} that resolves OAuth 2.0 bearer tokens using the
 * Client Credentials grant, the Refresh Token grant, or the Token Exchange grant (RFC 8693) on behalf of the caller of
 * an exchange.
 * <p/>
 * Delegates token acquisition and caching to {@link OAuthClientCredentialsTokenResolver},
 * {@link OAuthRefreshTokenResolver} and {@link OAuthTokenExchangeResolver}.
 */
@JdkService(OAuthClientAuthenticationFactory.FACTORY)
public class DefaultOAuthClientAuthenticationFactory implements OAuthClientAuthenticationFactory {

    private static final String CLIENT_CREDENTIALS = "client-credentials";
    private static final String REFRESH_TOKEN = "refresh-token";
    private static final String TOKEN_EXCHANGE = "token-exchange";
    // the names of the grants in RFC 6749 and RFC 8693
    private static final String CLIENT_CREDENTIALS_RFC_NAME = "client_credentials";
    private static final String REFRESH_TOKEN_RFC_NAME = OAuthRefreshTokenResolver.GRANT_TYPE;
    private static final String TOKEN_EXCHANGE_RFC_NAME = OAuthTokenExchangeResolver.GRANT_TYPE;

    private final OAuthClientCredentialsTokenResolver resolver = new OAuthClientCredentialsTokenResolver();
    private final OAuthRefreshTokenResolver refreshTokenResolver = new OAuthRefreshTokenResolver();
    private final OAuthTokenExchangeResolver tokenExchangeResolver = new OAuthTokenExchangeResolver();

    @Override
    public String resolveToken(OAuthClientConfig config) throws Exception {
        validateConfig(config);
        if (config.getGrantType() == OAuthClientConfig.GrantType.REFRESH_TOKEN) {
            return refreshTokenResolver.resolveToken(config);
        }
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
        // the request carries the token of the caller, so a plain HTTP token endpoint needs the opt-in that the
        // endpoints of a validation profile need
        DefaultOAuthTokenValidationFactory.validateHttps(config.getTokenEndpoint(),
                "Token endpoint of OAuth profile " + profileName,
                resolveOptionalProperty(context, prefix + "allow-insecure-http").map(Boolean::parseBoolean).orElse(false));
        OAuthTokenValidationResult caller = validatedCaller(exchange, profileName);
        return tokenExchangeResolver.resolveToken(
                config, resolveTokenExchangeParameters(context, prefix), caller.bearerToken(), caller.getExpiresAt());
    }

    @Override
    public boolean isOnBehalfOfCaller(CamelContext context, String profileName) {
        return isTokenExchange(context, "camel.oauth." + profileName + ".");
    }

    @Override
    public void invalidateToken(String token) {
        resolver.invalidateToken(token);
        refreshTokenResolver.invalidateToken(token);
        tokenExchangeResolver.invalidateToken(token);
    }

    /**
     * The validation result of the caller of the exchange, on whose behalf a token exchange profile acts, with the
     * token of the caller. Without it the token exchange fails: it never falls back to the client credentials grant,
     * nor sends a request without a token.
     */
    private static OAuthTokenValidationResult validatedCaller(Exchange exchange, String profileName) {
        Object validation = exchange.getProperty(OAuthTokenValidationResult.EXCHANGE_PROPERTY);
        if (!(validation instanceof OAuthTokenValidationResult result) || !result.isValid()) {
            throw new OAuthException(
                    "Cannot exchange the token of the caller with OAuth profile " + profileName
                                     + ": the exchange has no validated caller (exchange property "
                                     + OAuthTokenValidationResult.EXCHANGE_PROPERTY
                                     + "). Validate the caller with an OAuth profile that has retain-token=true.");
        }
        if (result.bearerToken() == null) {
            throw new OAuthException(
                    "Cannot exchange the token of the caller with OAuth profile " + profileName
                                     + ": the validation profile of the caller does not keep the token. Set retain-token=true on it.");
        }
        if (result.bearerToken().isBlank()) {
            throw new OAuthException(
                    "Cannot exchange the token of the caller with OAuth profile " + profileName
                                     + ": the validation result of the caller carries an empty token");
        }
        return result;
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
        return TOKEN_EXCHANGE.equals(resolveGrantType(context, prefix));
    }

    private String resolveGrantType(CamelContext context, String prefix) {
        // a blank value is refused too: it must not select the client's own identity in place of the caller's
        String grantType = resolveOptionalProperty(context, prefix + "grant-type").map(String::trim).orElse(CLIENT_CREDENTIALS);
        return switch (grantType) {
            case CLIENT_CREDENTIALS, CLIENT_CREDENTIALS_RFC_NAME -> CLIENT_CREDENTIALS;
            case REFRESH_TOKEN, REFRESH_TOKEN_RFC_NAME -> REFRESH_TOKEN;
            case TOKEN_EXCHANGE, TOKEN_EXCHANGE_RFC_NAME -> TOKEN_EXCHANGE;
            default -> throw new IllegalArgumentException(
                    "Unsupported OAuth property " + prefix + "grant-type=" + grantType + ", expected " + CLIENT_CREDENTIALS
                                                          + ", " + REFRESH_TOKEN + ", " + TOKEN_EXCHANGE + ", "
                                                          + CLIENT_CREDENTIALS_RFC_NAME + ", " + REFRESH_TOKEN_RFC_NAME
                                                          + " or " + TOKEN_EXCHANGE_RFC_NAME);
        };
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

        if (REFRESH_TOKEN.equals(resolveGrantType(context, prefix))) {
            config.setGrantType(OAuthClientConfig.GrantType.REFRESH_TOKEN);
            config.setRefreshToken(resolveRequiredProperty(context, prefix + "refresh-token"));
            resolveOptionalProperty(context, prefix + "allow-insecure-http")
                    .map(Boolean::parseBoolean)
                    .ifPresent(config::setAllowInsecureHttp);
        }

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

    /**
     * The value of the property, or empty when it is not set. A value with a placeholder that cannot be resolved fails:
     * read as not set, it would select another grant or request a token without its audience or scope.
     */
    private Optional<String> resolveOptionalProperty(CamelContext ctx, String key) {
        try {
            // null when the key is not set; resolveProperty returns empty for a value that cannot be resolved too
            String value = ctx.getPropertiesComponent().parseUri(
                    PropertiesComponent.PREFIX_OPTIONAL_TOKEN + key + PropertiesComponent.SUFFIX_TOKEN);
            return Optional.ofNullable(value);
        } catch (IllegalArgumentException e) {
            throw unresolvedProperty(key);
        }
    }

    private static IllegalArgumentException unresolvedProperty(String key) {
        // names the key of the profile only, without the cause: the message of Camel's placeholder parser quotes the
        // value, which can be a secret
        return new IllegalArgumentException(
                "OAuth property " + key + " has a property placeholder that cannot be resolved");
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
        if (config.getGrantType() == OAuthClientConfig.GrantType.REFRESH_TOKEN) {
            if (config.getRefreshToken() == null || config.getRefreshToken().isBlank()) {
                throw new IllegalArgumentException("OAuth refreshToken is required by the refresh token grant");
            }
            // the request carries a long-lived token, so a plain HTTP token endpoint needs the same opt-in as a token
            // exchange
            DefaultOAuthTokenValidationFactory.validateHttps(
                    config.getTokenEndpoint(), "OAuth tokenEndpoint", config.isAllowInsecureHttp());
        }
    }
}
