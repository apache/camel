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
package org.apache.camel.component.http;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.apache.hc.client5.http.classic.HttpClient;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.EntityDetails;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OAuth2ClientConfigurer extends ServiceSupport implements HttpClientConfigurer {

    private static final Logger LOG = LoggerFactory.getLogger(OAuth2ClientConfigurer.class);

    private final String clientId;
    private final String clientSecret;
    private final String tokenEndpoint;
    private final String scope;
    private final boolean cacheTokens;
    private final Long cachedTokensDefaultExpirySeconds;
    private final Long cachedTokensExpirationMarginSeconds;
    private final static ConcurrentMap<OAuth2URIAndCredentials, TokenCache> tokenCache = new ConcurrentHashMap<>();
    private final boolean useBodyAuthentication;
    private final String resourceIndicator;
    private final URI targetUri;
    private final OAuth2CachedTokensKeyResolver cachedTokensKeyResolver;
    private HttpClient httpClient;

    public OAuth2ClientConfigurer(String clientId, String clientSecret, String tokenEndpoint, String resourceIndicator,
                                  String scope, boolean cacheTokens,
                                  long cachedTokensDefaultExpirySeconds, long cachedTokensExpirationMarginSeconds,
                                  boolean useBodyAuthentication) {
        this(clientId, clientSecret, tokenEndpoint, resourceIndicator, scope, cacheTokens,
             cachedTokensDefaultExpirySeconds, cachedTokensExpirationMarginSeconds, useBodyAuthentication, null,
             OAuth2CachedTokensKey.HOST_ONLY);
    }

    /**
     * @param targetUri               the URI the endpoint addresses. The bearer token is only attached to requests for
     *                                the same authority, so that a redirect chosen by the remote server cannot collect
     *                                it. Null keeps the previous behaviour of attaching it to whatever authority the
     *                                request names.
     * @param cachedTokensKeyResolver computes which requests share a cached token (only used when caching tokens)
     */
    OAuth2ClientConfigurer(String clientId, String clientSecret, String tokenEndpoint, String resourceIndicator,
                           String scope, boolean cacheTokens,
                           long cachedTokensDefaultExpirySeconds, long cachedTokensExpirationMarginSeconds,
                           boolean useBodyAuthentication, URI targetUri,
                           OAuth2CachedTokensKeyResolver cachedTokensKeyResolver) {
        this.targetUri = targetUri;
        this.cachedTokensKeyResolver = cachedTokensKeyResolver != null
                ? cachedTokensKeyResolver : OAuth2CachedTokensKey.HOST_ONLY;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.tokenEndpoint = tokenEndpoint;
        this.resourceIndicator = resourceIndicator;
        this.scope = scope;
        this.cacheTokens = cacheTokens;
        this.cachedTokensDefaultExpirySeconds = cachedTokensDefaultExpirySeconds;
        this.cachedTokensExpirationMarginSeconds = cachedTokensExpirationMarginSeconds;
        this.useBodyAuthentication = useBodyAuthentication;
    }

    @Override
    public void configureHttpClient(HttpClientBuilder clientBuilder) {
        // Build the OAuth2 token client from the endpoint's builder so it inherits TLS settings
        // (sslContextParameters, x509HostnameVerifier), proxy configuration, timeouts, and all other
        // httpClient.* options.  Mark the connection manager as shared so the token client does not
        // consider itself the owner: when the token client closes on doStop(), it must NOT shut down the
        // endpoint's connection pool.  HttpEndpoint.doStop() closes the connection manager explicitly
        // when it is not the component's shared manager (CAMEL-27233).
        clientBuilder.setConnectionManagerShared(true);
        this.httpClient = clientBuilder.build();
        // Restore connManagerShared=false so that the endpoint's own client, built from this same
        // builder after all configurers have run (HttpEndpoint.createHttpClient()), does not suppress
        // IdleConnectionEvictor when evictIdleConnections/evictExpiredConnections was configured.
        // HttpEndpoint.createHttpClient() will set connManagerShared=true again on its own if it
        // determines that the endpoint is using the component's shared connection manager.
        clientBuilder.setConnectionManagerShared(false);

        clientBuilder.addRequestInterceptorFirst((HttpRequest request, EntityDetails entity, HttpContext context) -> {
            URI requestUri = getUriFromRequest(request);
            if (!isTargetAuthority(requestUri)) {
                // HttpClient runs protocol-level request interceptors inside ProtocolExec, which sits below
                // RedirectExec, so this runs again for every redirect hop. Without this check the bearer token is
                // re-attached to whichever authority the Location header named.
                LOG.debug("Not attaching the OAuth2 bearer token to {}, which is not the endpoint's authority {}",
                        requestUri, targetUri);
                return;
            }
            String requestKey = cacheTokens ? cachedTokensKeyResolver.resolveKey(requestUri) : null;
            if (requestKey != null) {
                OAuth2URIAndCredentials uriAndCredentials = new OAuth2URIAndCredentials(
                        requestKey, clientId, clientSecret, tokenEndpoint, scope, resourceIndicator);
                if (tokenCache.containsKey(uriAndCredentials)
                        && !tokenCache.get(uriAndCredentials).isExpiredWithMargin(cachedTokensExpirationMarginSeconds)) {
                    request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + tokenCache.get(uriAndCredentials).getToken());
                } else {
                    JsonObject accessTokenResponse = getAccessTokenResponse(httpClient);
                    String accessToken = accessTokenResponse.getString("access_token");
                    String expiresIn = accessTokenResponse.getString("expires_in");
                    if (expiresIn != null && !expiresIn.isEmpty()) {
                        tokenCache.put(uriAndCredentials, new TokenCache(accessToken, expiresIn));
                    } else if (cachedTokensDefaultExpirySeconds > 0) {
                        tokenCache.put(uriAndCredentials, new TokenCache(accessToken, cachedTokensDefaultExpirySeconds));
                    }
                    request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
                }
            } else {
                JsonObject accessTokenResponse = getAccessTokenResponse(httpClient);
                String accessToken = accessTokenResponse.getString("access_token");
                request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
            }
        });
    }

    private boolean isTargetAuthority(URI requestUri) {
        if (targetUri == null) {
            return true;
        }
        if (targetUri.getScheme() == null || targetUri.getHost() == null
                || requestUri == null || requestUri.getScheme() == null || requestUri.getHost() == null) {
            return false;
        }
        return targetUri.getScheme().equalsIgnoreCase(requestUri.getScheme())
                && targetUri.getHost().equalsIgnoreCase(requestUri.getHost())
                && effectivePort(targetUri) == effectivePort(requestUri);
    }

    /**
     * Whether the given HTTP request targets the same authority (scheme, host, effective port) as {@code endpointUri}.
     * <p>
     * Used by {@link HttpProducer} to guard against sending bearer tokens to a redirect target chosen by the remote
     * server rather than by the route author.
     */
    static boolean isTargetAuthority(HttpRequest request, URI endpointUri) {
        if (endpointUri == null) {
            return true;
        }
        try {
            URI requestUri = request.getUri();
            if (endpointUri.getScheme() == null || endpointUri.getHost() == null
                    || requestUri == null || requestUri.getScheme() == null || requestUri.getHost() == null) {
                return false;
            }
            return endpointUri.getScheme().equalsIgnoreCase(requestUri.getScheme())
                    && endpointUri.getHost().equalsIgnoreCase(requestUri.getHost())
                    && effectivePort(endpointUri) == effectivePort(requestUri);
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /**
     * The port of the URI, or the default port of its scheme (80 for http, 443 for https) when it has none, or -1 for
     * another scheme without a port.
     */
    static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        if ("http".equalsIgnoreCase(uri.getScheme())) {
            return 80;
        }
        if ("https".equalsIgnoreCase(uri.getScheme())) {
            return 443;
        }
        return -1;
    }

    private JsonObject getAccessTokenResponse(HttpClient httpClient) throws IOException {
        String bodyStr = "grant_type=client_credentials";
        if (scope != null) {
            bodyStr += "&scope=" + scope;
        }

        final HttpPost httpPost = new HttpPost(tokenEndpoint);
        if (useBodyAuthentication) {
            bodyStr += "&client_id=" + clientId;
            bodyStr += "&client_secret=" + clientSecret;
        } else {
            httpPost.addHeader(HttpHeaders.AUTHORIZATION,
                    HttpCredentialsHelper.generateBasicAuthHeader(clientId, clientSecret));
        }
        if (null != resourceIndicator) {
            bodyStr += "&resource=" + resourceIndicator;
        }
        httpPost.setEntity(new StringEntity(bodyStr, ContentType.APPLICATION_FORM_URLENCODED));

        AtomicReference<JsonObject> result = new AtomicReference<>();
        httpClient.execute(httpPost, response -> {
            try {
                String responseString = EntityUtils.toString(response.getEntity());

                if (response.getCode() == 200) {
                    result.set((JsonObject) Jsoner.deserialize(responseString));
                } else {
                    throw new HttpException(
                            "Received error response from token request with Status Code: " + response.getCode());
                }
            } catch (DeserializationException e) {
                throw new HttpException("Something went wrong when reading token request response", e);
            }
            return null;
        });
        return result.get();
    }

    private URI getUriFromRequest(HttpRequest request) {
        URI result;
        try {
            result = request.getUri();
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }
        return result;
    }

    private static class TokenCache {
        private String token;
        private Instant expirationTime;

        public TokenCache(String token, String expires_in) {
            this.token = token;
            setExpirationTimeSeconds(expires_in);
        }

        public TokenCache(String accessToken, Long seconds) {
            this.token = accessToken;
            this.expirationTime = Instant.now().plusSeconds(seconds);
        }

        public boolean isExpiredWithMargin(Long marginSeconds) {
            return Instant.now().isAfter(expirationTime.minusSeconds(marginSeconds));
        }

        public void setExpirationTimeSeconds(String expires_in) {
            this.expirationTime = Instant.now().plusSeconds(Long.parseLong(expires_in));
        }

        public String getToken() {
            return token;
        }
    }

    /**
     * Cache key for a minted token.
     * <p>
     * The request key comes from the {@link OAuth2CachedTokensKeyResolver}: by default the full request URI.
     * <p>
     * Every field that shapes the token request has to be part of it. The map is static, so it is shared by every
     * configurer instance and every CamelContext in the JVM; a key that left out the scope, the token endpoint or the
     * resource indicator would let a route configured for a narrow scope be served a broad-scope token that another
     * route cached first, which defeats the scoping the operator asked for and makes the audit trail misleading.
     */
    private record OAuth2URIAndCredentials(String requestKey, String clientId, String clientSecret, String tokenEndpoint,
            String scope, String resourceIndicator) {
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (httpClient instanceof Closeable closeable) {
            IOHelper.close(closeable);
            httpClient = null;
        }
    }
}
