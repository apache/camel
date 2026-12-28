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
package org.apache.camel.spi;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;

/**
 * Factory for resolving OAuth 2.0 bearer tokens using the client_credentials grant, the refresh_token grant, or the
 * token exchange grant (RFC 8693) on behalf of the caller of an exchange.
 * <p>
 * This requires camel-oauth on the classpath.
 *
 * @since 4.19
 */
public interface OAuthClientAuthenticationFactory {

    /**
     * Service factory key.
     */
    String FACTORY = "oauth-client-authentication-factory";

    /**
     * Resolves a bearer token using explicit configuration.
     * <p>
     * Acquires a token from the configured token endpoint using the grant type of the config, client_credentials by
     * default. Tokens are cached if caching is enabled in the config.
     *
     * @param  config    the OAuth client configuration
     * @return           the bearer token string
     * @throws Exception if token acquisition fails
     */
    String resolveToken(OAuthClientConfig config) throws Exception;

    /**
     * Resolves a bearer token using a named profile from Camel properties.
     * <p>
     * Properties are resolved from {@code camel.oauth.<profileName>.*}:
     * <ul>
     * <li>{@code camel.oauth.<profileName>.client-id} (required)</li>
     * <li>{@code camel.oauth.<profileName>.client-secret} (required)</li>
     * <li>{@code camel.oauth.<profileName>.token-endpoint} (required)</li>
     * <li>{@code camel.oauth.<profileName>.scope} (optional)</li>
     * <li>{@code camel.oauth.<profileName>.cache-tokens} (optional, default true)</li>
     * <li>{@code camel.oauth.<profileName>.cached-tokens-default-expiry-seconds} (optional, default 3600)</li>
     * <li>{@code camel.oauth.<profileName>.cached-tokens-expiration-margin-seconds} (optional, default 5)</li>
     * <li>{@code camel.oauth.<profileName>.grant-type} (optional, default {@code client-credentials});
     * {@code refresh-token} requires {@code camel.oauth.<profileName>.refresh-token}; a {@code token-exchange} profile
     * is refused here, as it needs the exchange: see {@link #resolveToken(Exchange, String)}</li>
     * </ul>
     *
     * @param  context     the CamelContext to resolve properties from
     * @param  profileName the named profile (e.g., "keycloak", "azure")
     * @return             the bearer token string
     * @throws Exception   if required properties are missing or token acquisition fails
     */
    String resolveToken(CamelContext context, String profileName) throws Exception;

    /**
     * Resolves a bearer token using a named profile from Camel properties, for the exchange the token is sent with.
     * <p>
     * A component that sends a token with each exchange resolves it with this method, so that the profile can act on
     * behalf of the caller of the exchange: a camel-oauth profile with {@code grant-type=token-exchange} exchanges the
     * validated token of the caller, which a validation profile with {@code retain-token=true} keeps on the exchange
     * ({@link OAuthTokenValidationResult#bearerToken()}). Such a profile fails when the exchange carries no caller
     * token.
     * <p>
     * The default implementation ignores the exchange and calls {@link #resolveToken(CamelContext, String)}.
     *
     * @param  exchange    the exchange the token is sent with
     * @param  profileName the named profile (e.g., "keycloak", "azure")
     * @return             the bearer token string
     * @throws Exception   if required properties are missing or token acquisition fails
     * @since              4.25
     */
    default String resolveToken(Exchange exchange, String profileName) throws Exception {
        return resolveToken(exchange.getContext(), profileName);
    }

    /**
     * Whether the named profile resolves a token on behalf of the caller of the exchange, as a camel-oauth profile with
     * {@code grant-type=token-exchange} does, instead of a token of the client itself.
     * <p>
     * A component that sends such a token must not keep state that is shared between callers, such as the cookies of an
     * HTTP client. The default implementation returns false.
     *
     * @param  context     the CamelContext to resolve properties from
     * @param  profileName the named profile (e.g., "keycloak", "azure")
     * @return             true if the token acts on behalf of the caller of the exchange
     * @throws Exception   if the profile configuration is invalid
     * @since              4.25
     */
    default boolean isOnBehalfOfCaller(CamelContext context, String profileName) throws Exception {
        return false;
    }

    /**
     * Resolves a bearer token using the default (unnamed) profile.
     * <p>
     * Properties are resolved from {@code camel.oauth.*} directly (backward compatible with existing single-IdP
     * configuration).
     *
     * @param  context   the CamelContext to resolve properties from
     * @return           the bearer token string
     * @throws Exception if required properties are missing or token acquisition fails
     */
    String resolveToken(CamelContext context) throws Exception;

    /**
     * Drops a token that this factory resolved from its cache, so that the next resolution requests a new one.
     * <p>
     * A component calls it when the service refuses the token before it expires, for example with HTTP 401, and then
     * resolves the token again. A token that is not cached is ignored, so callers that were refused the same token at
     * the same time do not drop the new one. The default implementation does nothing.
     *
     * @param token the bearer token that was refused
     * @since       4.25
     */
    default void invalidateToken(String token) {
    }
}
