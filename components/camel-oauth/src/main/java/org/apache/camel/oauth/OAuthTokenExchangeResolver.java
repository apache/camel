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

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.apache.camel.oauth.IssuedTokenCache.IssuedToken;
import org.apache.camel.spi.OAuthClientConfig;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Exchanges the validated token of the caller of an exchange for a token that acts on behalf of that caller, with the
 * OAuth 2.0 Token Exchange grant (RFC 8693). The client authenticates with HTTP Basic (client_secret_basic).
 * <p/>
 * Issued tokens are cached per subject token, so a caller is never given the token issued for another caller. The cache
 * key holds a SHA-256 fingerprint of the subject token, never the token, together with every request parameter that
 * changes what the issued token permits. The cache holds at most {@value #MAX_CACHED_TOKENS} tokens; a token is reused
 * until it expires, less the expiration margin, and only while the subject token has not expired. A response without
 * {@code expires_in} is not cached.
 */
final class OAuthTokenExchangeResolver {

    static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";
    static final String GRANT_TYPE = "urn:ietf:params:oauth:grant-type:token-exchange";
    static final int MAX_CACHED_TOKENS = 1000;

    private static final Logger LOG = LoggerFactory.getLogger(OAuthTokenExchangeResolver.class);
    // a new factory is created for each resolution, so the cache is shared
    private static final IssuedTokenCache<TokenCacheKey> SHARED_CACHE = new IssuedTokenCache<>(MAX_CACHED_TOKENS);

    private final IssuedTokenCache<TokenCacheKey> cache;

    /**
     * The parameters of a token exchange request besides the subject token and the scope.
     *
     * @param subjectTokenType   the type of the subject token
     * @param audience           the logical name of the target service, or null
     * @param resource           the URI of the target service or resource, or null
     * @param requestedTokenType the type of the requested token, or null to let the authorization server decide
     */
    record Parameters(String subjectTokenType, String audience, String resource, String requestedTokenType) {
    }

    OAuthTokenExchangeResolver() {
        this(SHARED_CACHE);
    }

    OAuthTokenExchangeResolver(IssuedTokenCache<TokenCacheKey> cache) {
        this.cache = cache;
    }

    /**
     * Resolves a token on behalf of the caller whose token is the subject token. Uses the cache if enabled.
     *
     * @param  config                the client, token endpoint, scope and cache settings of the profile
     * @param  parameters            the token exchange parameters of the profile
     * @param  subjectToken          the validated token of the caller
     * @param  subjectTokenExpiresAt when the subject token expires, in epoch seconds, or 0 when unknown
     * @return                       the issued token
     */
    String resolveToken(OAuthClientConfig config, Parameters parameters, String subjectToken, long subjectTokenExpiresAt) {
        // a caller token that expired since it was validated, as on a long-lived exchange, is not served from the
        // cache: the identity provider decides
        boolean subjectTokenExpired
                = subjectTokenExpiresAt > 0 && subjectTokenExpiresAt * 1000L <= System.currentTimeMillis();
        if (!config.isCacheTokens() || subjectTokenExpired) {
            return exchangeToken(config, parameters, subjectToken).token();
        }
        TokenCacheKey cacheKey = new TokenCacheKey(
                config.getTokenEndpoint(), config.getClientId(), SecretFingerprint.of(config.getClientSecret()),
                SecretFingerprint.of(subjectToken), scope(config), parameters);
        return cache.token(cacheKey, config.getCachedTokensExpirationMarginSeconds(),
                () -> exchangeToken(config, parameters, subjectToken));
    }

    void invalidateToken(String token) {
        cache.invalidate(token);
    }

    private static IssuedToken exchangeToken(OAuthClientConfig config, Parameters parameters, String subjectToken) {
        List<NameValuePair> form = new ArrayList<>();
        form.add(new BasicNameValuePair("grant_type", GRANT_TYPE));
        form.add(new BasicNameValuePair("subject_token", subjectToken));
        form.add(new BasicNameValuePair("subject_token_type", parameters.subjectTokenType()));
        addParameter(form, "audience", parameters.audience());
        addParameter(form, "resource", parameters.resource());
        addParameter(form, "scope", scope(config));
        addParameter(form, "requested_token_type", parameters.requestedTokenType());

        String tokenEndpoint = config.getTokenEndpoint();
        JsonObject response = OAuthTokenRequest.tokenRequest(
                tokenEndpoint, config.getClientId(), config.getClientSecret(), form);
        IssuedToken issued = new IssuedToken(bearerToken(response, tokenEndpoint), expiresAt(response, tokenEndpoint));
        LOG.debug("Exchanged the token of the caller at {} for audience {}", tokenEndpoint, parameters.audience());
        return issued;
    }

    /**
     * The issued token, which is sent as {@code Authorization: Bearer}, so the response must say it is a bearer token
     * (RFC 6749 section 7.1: a client must not use a token whose type it does not understand). RFC 8693 returns the
     * issued token in {@code access_token} whatever its type, and {@code token_type} {@code N_A} when it is not usable
     * as an access token.
     */
    private static String bearerToken(JsonObject response, String tokenEndpoint) {
        String tokenType = stringMember(response, "token_type", tokenEndpoint);
        if (tokenType == null) {
            throw new OAuthException(
                    "Token exchange response of " + tokenEndpoint + " has no token_type, which RFC 8693 requires");
        }
        // token_type is case-insensitive
        if ("N_A".equalsIgnoreCase(tokenType)) {
            throw new OAuthException(
                    "Token exchange response of " + tokenEndpoint + " has token_type " + tokenType + " (issued_token_type "
                                     + stringMember(response, "issued_token_type", tokenEndpoint)
                                     + "): the issued token is not usable as an access token, so it cannot be sent as a bearer token."
                                     + " Request an access token (requested-token-type).");
        }
        if (!"Bearer".equalsIgnoreCase(tokenType)) {
            throw new OAuthException(
                    "Token exchange response of " + tokenEndpoint + " has token_type " + tokenType
                                     + ", which cannot be sent as a bearer token");
        }
        String token = stringMember(response, "access_token", tokenEndpoint);
        if (token == null || token.isBlank()) {
            throw new OAuthException("Token exchange response of " + tokenEndpoint + " has no access_token");
        }
        return token;
    }

    private static long expiresAt(JsonObject response, String tokenEndpoint) {
        JsonElement expiresIn = response.get("expires_in");
        if (expiresIn == null) {
            return 0;
        }
        try {
            return System.currentTimeMillis() + expiresIn.getAsLong() * 1000L;
        } catch (RuntimeException e) {
            throw new OAuthException("Token exchange response of " + tokenEndpoint + " has an invalid expires_in");
        }
    }

    private static String stringMember(JsonObject response, String name, String tokenEndpoint) {
        JsonElement value = response.get(name);
        if (value == null) {
            return null;
        }
        if (!(value instanceof JsonPrimitive primitive) || !primitive.isString()) {
            throw new OAuthException("Token exchange response of " + tokenEndpoint + " has an invalid " + name);
        }
        return primitive.getAsString();
    }

    private static void addParameter(List<NameValuePair> form, String name, String value) {
        if (value != null) {
            form.add(new BasicNameValuePair(name, value));
        }
    }

    private static String scope(OAuthClientConfig config) {
        String scope = config.getScope();
        // null and blank scopes are both omitted from the request
        return scope == null || scope.isBlank() ? null : scope;
    }

    record TokenCacheKey(
            String tokenEndpoint, String clientId, String clientSecretFingerprint, String subjectTokenFingerprint,
            String scope, Parameters parameters) {
    }
}
