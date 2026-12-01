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
package org.apache.camel.http.common;

import java.io.Serializable;

import org.apache.camel.spi.Metadata;

public class HttpConfiguration implements Serializable {
    private static final long serialVersionUID = 1L;

    @Metadata(label = "producer,security",
              description = "The authentication method: Basic, Bearer or NTLM (NTLM is deprecated). Bearer sends"
                            + " authBearerToken, NTLM uses authUsername, authPassword and authDomain, and otherwise"
                            + " authUsername and authPassword are used as username and password credentials. Unless authenticationPreemptive"
                            + " is enabled, the credentials are only sent when the server asks for them with a 401"
                            + " response.")
    private String authMethod;
    @Metadata(label = "producer,security", security = "secret",
              description = "The username for Basic or NTLM authentication. It is used only together with authPassword.")
    private String authUsername;
    @Metadata(label = "producer,security", security = "secret", description = "The password for Basic or NTLM authentication.")
    private String authPassword;
    @Metadata(label = "producer,security", security = "secret",
              description = "The bearer token for Bearer authentication; it is used only when authMethod is Bearer.")
    private String authBearerToken;
    @Metadata(label = "producer,security", security = "secret",
              description = "The OAuth2 client ID. The producer gets an access token from oauth2TokenEndpoint with the"
                            + " client credentials grant, and sends it as a bearer token, only when oauth2ClientId,"
                            + " oauth2ClientSecret and oauth2TokenEndpoint are all set.")
    private String oauth2ClientId;
    @Metadata(label = "producer,security", security = "secret", description = "The OAuth2 client secret.")
    private String oauth2ClientSecret;
    @Metadata(label = "producer,security",
              description = "The URL of the OAuth2 token endpoint, which the producer calls with the client credentials grant"
                            + " to get an access token.")
    private String oauth2TokenEndpoint;
    @Metadata(label = "producer,security", description = "The OAuth2 scope, sent as the scope parameter of the token request.")
    private String oauth2Scope;
    @Metadata(label = "producer,security",
              description = "The OAuth2 resource indicator (RFC 8707), sent as the resource parameter of the token request.")
    private String oauth2ResourceIndicator;
    @Metadata(label = "producer,security",
              description = "Whether to cache the OAuth2 access tokens and reuse them until they expire. When false, the"
                            + " producer gets a new token for every request.")
    private boolean oauth2CacheTokens;
    @Metadata(label = "producer,security", defaultValue = "3600",
              description = "How long, in seconds, a cached OAuth2 token stays valid when the token response has no"
                            + " expires_in field. With 0 or less such a token is not cached.")
    private long oauth2CachedTokensDefaultExpirySeconds = 3600L;
    @Metadata(label = "producer,security", defaultValue = "5",
              description = "How many seconds before its expiry a cached OAuth2 token is no longer used and a new one is"
                            + " requested, to allow for the time a request takes to reach the server. Raise it when the"
                            + " token endpoint answers slowly or the tokens expire quickly: with a margin too small, the"
                            + " server can reject a token that expired on the way with a 4xx response.")
    private long oauth2CachedTokensExpirationMarginSeconds = 5;
    @Metadata(label = "producer,security",
              description = "Whether to send the OAuth2 client ID and client secret in the body of the token request"
                            + " (client_secret_post) instead of in an HTTP Basic Authorization header"
                            + " (client_secret_basic).")
    private boolean oauth2BodyAuthentication;
    @Metadata(label = "producer,security", description = "The domain for NTLM authentication. Setting it also selects NTLM.")
    @Deprecated
    private String authDomain;
    @Metadata(label = "producer,security",
              description = "The host that the credentials are offered to, on any port. When not set, they are only offered"
                            + " to the scheme, host and port of the endpoint URL. With NTLM it is also the workstation"
                            + " name.")
    @Deprecated
    private String authHost;
    @Metadata(label = "producer,proxy",
              description = "The host of the HTTP proxy server. The proxy is used only when proxyPort is set too.")
    private String proxyHost;
    @Metadata(label = "producer,proxy", description = "The port of the HTTP proxy server.")
    private int proxyPort;
    @Metadata(label = "producer,proxy", enums = "http,https", defaultValue = "http",
              description = "Proxy server connection protocol scheme. Defaults to http regardless of the target endpoint scheme,"
                            + " because most corporate HTTP proxies expect a plain HTTP connection on their listener port.")
    private String proxyAuthScheme;
    @Metadata(label = "producer,proxy", enums = "Basic,Bearer,NTLM",
              description = "The proxy authentication method: Basic, Bearer or NTLM (NTLM is deprecated). This option is"
                            + " not used: the proxy credentials are username and password credentials, or NTLM credentials"
                            + " when proxyAuthDomain is set.")
    private String proxyAuthMethod;
    @Metadata(label = "producer,proxy", security = "secret",
              description = "The username for authentication with the proxy server. It is used only together with"
                            + " proxyAuthPassword.")
    private String proxyAuthUsername;
    @Metadata(label = "producer,proxy", security = "secret",
              description = "The password for authentication with the proxy server.")
    private String proxyAuthPassword;
    @Metadata(label = "producer,proxy", description = "The host of the proxy server; it takes precedence over proxyHost.")
    private String proxyAuthHost;
    @Metadata(label = "producer,proxy", description = "The port of the proxy server; it takes precedence over proxyPort.")
    private int proxyAuthPort;
    @Metadata(label = "producer,proxy",
              description = "The domain for NTLM authentication with the proxy server. Setting it selects NTLM credentials.")
    @Deprecated
    private String proxyAuthDomain;

    public String getAuthMethod() {
        return authMethod;
    }

    public void setAuthMethod(String authMethod) {
        this.authMethod = authMethod;
    }

    public String getAuthUsername() {
        return authUsername;
    }

    public void setAuthUsername(String authUsername) {
        this.authUsername = authUsername;
    }

    public String getAuthPassword() {
        return authPassword;
    }

    public void setAuthPassword(String authPassword) {
        this.authPassword = authPassword;
    }

    public String getAuthBearerToken() {
        return authBearerToken;
    }

    public void setAuthBearerToken(String authBearerToken) {
        this.authBearerToken = authBearerToken;
    }

    public String getAuthDomain() {
        return authDomain;
    }

    public void setAuthDomain(String authDomain) {
        this.authDomain = authDomain;
    }

    public String getAuthHost() {
        return authHost;
    }

    public void setAuthHost(String authHost) {
        this.authHost = authHost;
    }

    public String getProxyAuthScheme() {
        return proxyAuthScheme;
    }

    public void setProxyAuthScheme(String proxyAuthScheme) {
        this.proxyAuthScheme = proxyAuthScheme;
    }

    public String getProxyAuthMethod() {
        return proxyAuthMethod;
    }

    public void setProxyAuthMethod(String proxyAuthMethod) {
        this.proxyAuthMethod = proxyAuthMethod;
    }

    public String getProxyAuthUsername() {
        return proxyAuthUsername;
    }

    public void setProxyAuthUsername(String proxyAuthUsername) {
        this.proxyAuthUsername = proxyAuthUsername;
    }

    public String getProxyAuthPassword() {
        return proxyAuthPassword;
    }

    public void setProxyAuthPassword(String proxyAuthPassword) {
        this.proxyAuthPassword = proxyAuthPassword;
    }

    public String getProxyAuthDomain() {
        return proxyAuthDomain;
    }

    public void setProxyAuthDomain(String proxyAuthDomain) {
        this.proxyAuthDomain = proxyAuthDomain;
    }

    public String getProxyAuthHost() {
        return proxyAuthHost;
    }

    public void setProxyAuthHost(String proxyAuthHost) {
        this.proxyAuthHost = proxyAuthHost;
    }

    public int getProxyAuthPort() {
        return proxyAuthPort;
    }

    public void setProxyAuthPort(int proxyAuthPort) {
        this.proxyAuthPort = proxyAuthPort;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public int getProxyPort() {
        return proxyPort;
    }

    public void setProxyPort(int proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getOauth2ClientId() {
        return this.oauth2ClientId;
    }

    public void setOauth2ClientId(String oauth2ClientId) {
        this.oauth2ClientId = oauth2ClientId;
    }

    public String getOauth2ClientSecret() {
        return this.oauth2ClientSecret;
    }

    public void setOauth2ClientSecret(String oauth2ClientSecret) {
        this.oauth2ClientSecret = oauth2ClientSecret;
    }

    public String getOauth2TokenEndpoint() {
        return this.oauth2TokenEndpoint;
    }

    public void setOauth2TokenEndpoint(String oauth2TokenEndpoint) {
        this.oauth2TokenEndpoint = oauth2TokenEndpoint;
    }

    public String getOauth2Scope() {
        return oauth2Scope;
    }

    public void setOauth2Scope(String oauth2Scope) {
        this.oauth2Scope = oauth2Scope;
    }

    public boolean isOauth2CacheTokens() {
        return oauth2CacheTokens;
    }

    public void setOauth2CacheTokens(boolean oauth2CacheTokens) {
        this.oauth2CacheTokens = oauth2CacheTokens;
    }

    public long getOauth2CachedTokensDefaultExpirySeconds() {
        return oauth2CachedTokensDefaultExpirySeconds;
    }

    public void setOauth2CachedTokensDefaultExpirySeconds(long oauth2CachedTokensDefaultExpirySeconds) {
        this.oauth2CachedTokensDefaultExpirySeconds = oauth2CachedTokensDefaultExpirySeconds;
    }

    public long getOauth2CachedTokensExpirationMarginSeconds() {
        return oauth2CachedTokensExpirationMarginSeconds;
    }

    public void setOauth2CachedTokensExpirationMarginSeconds(long oauth2CachedTokensExpirationMarginSeconds) {
        this.oauth2CachedTokensExpirationMarginSeconds = oauth2CachedTokensExpirationMarginSeconds;
    }

    /**
     * Gets oauth 2 resource indicator.
     *
     * @return the oauth 2 resource indicator
     */
    public String getOauth2ResourceIndicator() {
        return oauth2ResourceIndicator;
    }

    public void setOauth2ResourceIndicator(final String oauth2ResourceIndicator) {
        this.oauth2ResourceIndicator = oauth2ResourceIndicator;
    }

    public boolean isOauth2BodyAuthentication() {
        return oauth2BodyAuthentication;
    }

    public void setOauth2BodyAuthentication(boolean oauth2BodyAuthentication) {
        this.oauth2BodyAuthentication = oauth2BodyAuthentication;
    }
}
