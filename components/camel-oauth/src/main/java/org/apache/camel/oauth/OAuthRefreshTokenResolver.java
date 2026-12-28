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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.apache.camel.oauth.IssuedTokenCache.IssuedToken;
import org.apache.camel.spi.OAuthClientConfig;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Acquires bearer tokens with the OAuth 2.0 Refresh Token grant (RFC 6749 section 6), from a refresh token that was
 * issued to the client. The client authenticates with HTTP Basic (client_secret_basic).
 * <p/>
 * An authorization server can rotate the refresh token: the response has a new one, and the one of the request can be
 * used only once. The new token is then used for the next request. It is kept in memory only.
 */
final class OAuthRefreshTokenResolver {

    static final String GRANT_TYPE = "refresh_token";

    private static final Logger LOG = LoggerFactory.getLogger(OAuthRefreshTokenResolver.class);
    // a new factory is created for each resolution, so the state is shared
    private static final IssuedTokenCache<TokenCacheKey> CACHE = new IssuedTokenCache<>(1000);
    // not bounded, unlike the cache: a dropped grant would lose its rotated refresh token, and the configured one may no
    // longer be valid. It has one entry for each refresh token that was configured.
    private static final ConcurrentMap<GrantKey, Grant> GRANTS = new ConcurrentHashMap<>();

    String resolveToken(OAuthClientConfig config) {
        GrantKey grantKey = new GrantKey(
                config.getTokenEndpoint(), config.getClientId(), SecretFingerprint.of(config.getRefreshToken()));
        Grant grant = GRANTS.computeIfAbsent(grantKey, key -> new Grant(config.getRefreshToken()));
        if (!config.isCacheTokens()) {
            return grant.refresh(config).token();
        }
        TokenCacheKey cacheKey = new TokenCacheKey(
                grantKey, SecretFingerprint.of(config.getClientSecret()), scope(config));
        return CACHE.token(cacheKey, config.getCachedTokensExpirationMarginSeconds(), () -> grant.refresh(config));
    }

    void invalidateToken(String token) {
        CACHE.invalidate(token);
    }

    /**
     * The refresh token to use next. The profiles that are configured with the same refresh token share it, also when
     * they request different scopes, as a rotation applies to all of them.
     */
    private static final class Grant {

        private final Lock lock = new ReentrantLock();
        private String refreshToken;

        Grant(String refreshToken) {
            this.refreshToken = refreshToken;
        }

        IssuedToken refresh(OAuthClientConfig config) {
            // one request at a time: using a rotated refresh token twice can make the server revoke the grant
            lock.lock();
            try {
                List<NameValuePair> form = new ArrayList<>();
                form.add(new BasicNameValuePair("grant_type", GRANT_TYPE));
                form.add(new BasicNameValuePair("refresh_token", refreshToken));
                String scope = scope(config);
                if (scope != null) {
                    form.add(new BasicNameValuePair("scope", scope));
                }
                JsonObject response = OAuthTokenRequest.tokenRequest(
                        config.getTokenEndpoint(), config.getClientId(), config.getClientSecret(), form);

                // before the access token is checked: the previous refresh token may no longer be valid
                String rotated = stringMember(response, "refresh_token");
                if (rotated != null) {
                    refreshToken = rotated;
                }
                LOG.debug("Refreshed the OAuth token at {}", config.getTokenEndpoint());
                return issuedToken(response, config);
            } finally {
                lock.unlock();
            }
        }
    }

    private static IssuedToken issuedToken(JsonObject response, OAuthClientConfig config) {
        String tokenType = stringMember(response, "token_type");
        if (tokenType != null && !"Bearer".equalsIgnoreCase(tokenType)) {
            throw new OAuthException(
                    "Token response of " + config.getTokenEndpoint() + " has token_type " + tokenType
                                     + ", which cannot be sent as a bearer token");
        }
        String token = stringMember(response, "access_token");
        if (token == null) {
            throw new OAuthException("Token response of " + config.getTokenEndpoint() + " has no access_token");
        }
        long expiresIn = config.getCachedTokensDefaultExpirySeconds();
        if (response.get("expires_in") instanceof JsonPrimitive value) {
            try {
                expiresIn = value.getAsLong();
            } catch (NumberFormatException e) {
                throw new OAuthException("Token response of " + config.getTokenEndpoint() + " has an invalid expires_in");
            }
        }
        return new IssuedToken(token, System.currentTimeMillis() + expiresIn * 1000L);
    }

    private static String stringMember(JsonObject response, String name) {
        return response.get(name) instanceof JsonPrimitive value && !value.getAsString().isBlank()
                ? value.getAsString() : null;
    }

    private static String scope(OAuthClientConfig config) {
        String scope = config.getScope();
        // null and blank scopes are both omitted from the request
        return scope == null || scope.isBlank() ? null : scope;
    }

    private record GrantKey(String tokenEndpoint, String clientId, String refreshTokenFingerprint) {
    }

    private record TokenCacheKey(GrantKey grant, String clientSecretFingerprint, String scope) {
    }
}
