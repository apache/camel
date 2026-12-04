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
 * changes what the issued token permits. A token is reused until it expires, less the expiration margin; a response
 * without {@code expires_in} is not cached.
 */
final class OAuthTokenExchangeResolver {

    static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";

    private static final String GRANT_TYPE = "urn:ietf:params:oauth:grant-type:token-exchange";
    private static final Logger LOG = LoggerFactory.getLogger(OAuthTokenExchangeResolver.class);

    private static final ConcurrentMap<TokenCacheKey, UserProfile> TOKEN_CACHE = new ConcurrentHashMap<>();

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

    /**
     * Resolves a token on behalf of the caller whose token is the subject token. Uses the cache if enabled.
     *
     * @param  config       the client, token endpoint, scope and cache settings of the profile
     * @param  parameters   the token exchange parameters of the profile
     * @param  subjectToken the validated token of the caller
     * @return              the issued token
     */
    String resolveToken(OAuthClientConfig config, Parameters parameters, String subjectToken) {
        if (!config.isCacheTokens()) {
            return accessToken(exchangeToken(config, parameters, subjectToken));
        }

        TokenCacheKey cacheKey = new TokenCacheKey(
                config.getTokenEndpoint(), config.getClientId(),
                OAuthClientCredentialsTokenResolver.secretFingerprint(config.getClientSecret()),
                OAuthClientCredentialsTokenResolver.secretFingerprint(subjectToken), scope(config), parameters);
        long margin = config.getCachedTokensExpirationMarginSeconds();
        UserProfile cached = TOKEN_CACHE.get(cacheKey);
        if (cached != null && cached.ttl() > margin) {
            return accessToken(cached);
        }

        // the request runs outside of the map, so a slow token endpoint delays only the callers it serves
        UserProfile issued = exchangeToken(config, parameters, subjectToken);
        String token = accessToken(issued);
        // every new subject token adds an entry: drop the expired ones so that the cache does not grow without bound
        TOKEN_CACHE.values().removeIf(UserProfile::expired);
        if (issued.ttl() > margin) {
            TOKEN_CACHE.put(cacheKey, issued);
        }
        return token;
    }

    private static UserProfile exchangeToken(OAuthClientConfig config, Parameters parameters, String subjectToken) {
        List<NameValuePair> form = new ArrayList<>();
        form.add(new BasicNameValuePair("grant_type", GRANT_TYPE));
        form.add(new BasicNameValuePair("subject_token", subjectToken));
        form.add(new BasicNameValuePair("subject_token_type", parameters.subjectTokenType()));
        addParameter(form, "audience", parameters.audience());
        addParameter(form, "resource", parameters.resource());
        addParameter(form, "scope", scope(config));
        addParameter(form, "requested_token_type", parameters.requestedTokenType());

        UserProfile profile = UserProfile.fromTokenResponse(OAuthTokenRequest.tokenRequest(
                config.getTokenEndpoint(), config.getClientId(), config.getClientSecret(), form));
        LOG.debug("Exchanged the token of the caller at {} for audience {}, ttl {}s", config.getTokenEndpoint(),
                parameters.audience(), profile.ttl());
        return profile;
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

    private static String accessToken(UserProfile profile) {
        // RFC 8693 returns the issued token in access_token, whatever its type
        return profile.accessToken()
                .orElseThrow(() -> new OAuthException("No access_token in token exchange response"));
    }

    record TokenCacheKey(
            String tokenEndpoint, String clientId, String clientSecretFingerprint, String subjectTokenFingerprint,
            String scope, Parameters parameters) {
    }
}
