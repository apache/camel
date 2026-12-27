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

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Configuration for the OAuth 2.0 Client Credentials grant (the default) or Refresh Token grant.
 * <p>
 * Used by {@link OAuthClientAuthenticationFactory} to create a {@link org.apache.camel.Processor} that acquires a
 * bearer token and sets the {@code Authorization: Bearer <token>} header on the Exchange message.
 *
 * @since 4.19
 */
public class OAuthClientConfig {

    /**
     * The grant that acquires the access token.
     *
     * @since 4.25
     */
    public enum GrantType {
        CLIENT_CREDENTIALS,
        REFRESH_TOKEN
    }

    private GrantType grantType = GrantType.CLIENT_CREDENTIALS;
    private @Nullable String refreshToken;
    private @Nullable String clientId;
    private @Nullable String clientSecret;
    private @Nullable String tokenEndpoint;
    private boolean allowInsecureHttp;
    private @Nullable String scope;
    private boolean cacheTokens = true;
    private long cachedTokensDefaultExpirySeconds = 3600;
    private long cachedTokensExpirationMarginSeconds = 5;

    /**
     * The grant that acquires the access token. Default is client credentials.
     *
     * @since 4.25
     */
    public GrantType getGrantType() {
        return grantType;
    }

    /**
     * @since 4.25
     */
    public OAuthClientConfig setGrantType(GrantType grantType) {
        this.grantType = Objects.requireNonNull(grantType, "grantType");
        return this;
    }

    /**
     * The refresh token issued to the client, required by {@link GrantType#REFRESH_TOKEN}.
     *
     * @since 4.25
     */
    public @Nullable String getRefreshToken() {
        return refreshToken;
    }

    /**
     * @since 4.25
     */
    public OAuthClientConfig setRefreshToken(@Nullable String refreshToken) {
        this.refreshToken = refreshToken;
        return this;
    }

    public @Nullable String getClientId() {
        return clientId;
    }

    public OAuthClientConfig setClientId(String clientId) {
        this.clientId = Objects.requireNonNull(clientId, "clientId");
        return this;
    }

    public @Nullable String getClientSecret() {
        return clientSecret;
    }

    public OAuthClientConfig setClientSecret(String clientSecret) {
        this.clientSecret = Objects.requireNonNull(clientSecret, "clientSecret");
        return this;
    }

    public @Nullable String getTokenEndpoint() {
        return tokenEndpoint;
    }

    public OAuthClientConfig setTokenEndpoint(String tokenEndpoint) {
        this.tokenEndpoint = Objects.requireNonNull(tokenEndpoint, "tokenEndpoint");
        return this;
    }

    /**
     * Whether {@link GrantType#REFRESH_TOKEN} accepts a plain HTTP token endpoint, for local development only. Default
     * is false. The client credentials grant does not check this.
     *
     * @since 4.25
     */
    public boolean isAllowInsecureHttp() {
        return allowInsecureHttp;
    }

    /**
     * @since 4.25
     */
    public OAuthClientConfig setAllowInsecureHttp(boolean allowInsecureHttp) {
        this.allowInsecureHttp = allowInsecureHttp;
        return this;
    }

    public @Nullable String getScope() {
        return scope;
    }

    public OAuthClientConfig setScope(@Nullable String scope) {
        this.scope = scope;
        return this;
    }

    public boolean isCacheTokens() {
        return cacheTokens;
    }

    public OAuthClientConfig setCacheTokens(boolean cacheTokens) {
        this.cacheTokens = cacheTokens;
        return this;
    }

    public long getCachedTokensDefaultExpirySeconds() {
        return cachedTokensDefaultExpirySeconds;
    }

    public OAuthClientConfig setCachedTokensDefaultExpirySeconds(long cachedTokensDefaultExpirySeconds) {
        this.cachedTokensDefaultExpirySeconds = cachedTokensDefaultExpirySeconds;
        return this;
    }

    public long getCachedTokensExpirationMarginSeconds() {
        return cachedTokensExpirationMarginSeconds;
    }

    public OAuthClientConfig setCachedTokensExpirationMarginSeconds(long cachedTokensExpirationMarginSeconds) {
        this.cachedTokensExpirationMarginSeconds = cachedTokensExpirationMarginSeconds;
        return this;
    }
}
