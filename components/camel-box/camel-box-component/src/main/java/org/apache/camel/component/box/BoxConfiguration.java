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
package org.apache.camel.component.box;

import java.util.Map;
import java.util.Objects;

import com.box.sdk.EncryptionAlgorithm;
import com.box.sdk.IAccessTokenCache;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.box.internal.BoxApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;

/**
 * Component configuration for Box component.
 */
@UriParams
@Configurer(extended = true)
public class BoxConfiguration {

    /**
     * Authentication Types for Connection
     */
    public static final String APP_ENTERPRISE_AUTHENTICATION = "APP_ENTERPRISE_AUTHENTICATION";
    public static final String APP_USER_AUTHENTICATION = "APP_USER_AUTHENTICATION";
    public static final String STANDARD_AUTHENTICATION = "STANDARD_AUTHENTICATION";

    /**
     * Encryption Algorithm Types for Server Authentication.
     */
    public static final String RSA_SHA_512 = "RSA_SHA_512";
    public static final String RSA_SHA_384 = "RSA_SHA_384";
    public static final String RSA_SHA_256 = "RSA_SHA_256";

    @UriPath(description = "The Box API to use: collaborations, comments, event-logs, events, files, folders, groups,"
                           + " search, tasks or users.")
    @Metadata(required = true)
    private BoxApiName apiName;

    @UriPath(description = "The method of the API to call, such as uploadFile of the files API.")
    @Metadata(required = true)
    private String methodName;

    @UriParam(description = "The ID of the Box enterprise whose service account the component connects as, for"
                            + " APP_ENTERPRISE_AUTHENTICATION.")
    private String enterpriseId;

    @UriParam(description = "The ID of the app user that the component connects as, for APP_USER_AUTHENTICATION.")
    private String userId;

    @UriParam(description = "The client ID of the Box application.")
    private String clientId;

    @UriParam(label = "security", security = "secret",
              description = "The ID of the public key that Box uses to verify the signature of the JWT assertion, for"
                            + " APP_USER_AUTHENTICATION and APP_ENTERPRISE_AUTHENTICATION.")
    private String publicKeyId;

    @UriParam(label = "security", security = "secret",
              description = "The path of the file with the PEM encoded private key that signs the JWT assertion, for"
                            + " APP_USER_AUTHENTICATION and APP_ENTERPRISE_AUTHENTICATION.")
    private String privateKeyFile;

    @UriParam(label = "security", security = "secret",
              description = "The password that decrypts the private key of privateKeyFile.")
    private String privateKeyPassword;

    @UriParam(label = "security", security = "secret", description = "The client secret of the Box application.")
    private String clientSecret;
    @UriParam(label = "security", security = "secret",
              description = "The login (email address) of the Box user, which the component enters in the Box login"
                            + " form for STANDARD_AUTHENTICATION.")
    private String userName;
    @UriParam(label = "security", security = "secret",
              description = "The password of the Box user, which the component enters in the Box login form for"
                            + " STANDARD_AUTHENTICATION.")
    private String userPassword;

    @UriParam(label = "advanced,security",
              description = "The cache of the access tokens of APP_USER_AUTHENTICATION and"
                            + " APP_ENTERPRISE_AUTHENTICATION. When not set, an in-memory LRU cache with maxCacheEntries"
                            + " entries is used.")
    private IAccessTokenCache accessTokenCache;

    @UriParam(label = "advanced,security", defaultValue = "100",
              description = "The maximum number of access tokens in the in-memory cache that is used when"
                            + " accessTokenCache is not set.")
    private int maxCacheEntries = 100;

    @UriParam(label = "advanced,security", defaultValue = RSA_SHA_256,
              description = "The algorithm that signs the JWT assertion of APP_USER_AUTHENTICATION and"
                            + " APP_ENTERPRISE_AUTHENTICATION.")
    private EncryptionAlgorithm encryptionAlgorithm = EncryptionAlgorithm.RSA_SHA_256;

    @UriParam(label = "authentication", defaultValue = APP_USER_AUTHENTICATION,
              description = "How the component authenticates to Box: APP_USER_AUTHENTICATION (OAuth 2.0 with a JWT"
                            + " assertion, as the app user of userId), APP_ENTERPRISE_AUTHENTICATION (OAuth 2.0 with a"
                            + " JWT assertion, as the service account of the enterprise of enterpriseId) or"
                            + " STANDARD_AUTHENTICATION (OAuth 2.0 with an authorization code, which the component gets"
                            + " by logging in to Box with userName and userPassword; it fails when the account uses"
                            + " 2-step verification).")
    private String authenticationType = APP_USER_AUTHENTICATION;

    @UriParam(label = "advanced",
              description = "The proxy for Box connections: the entry http.route.default-proxy (an HttpHost of Apache"
                            + " HttpComponents 5 or a host:port String) is the proxy of the Box API connections and of"
                            + " the requests to the Box login page of STANDARD_AUTHENTICATION, and the entry"
                            + " http.route.socks-proxy set to true makes it a SOCKS proxy.")
    private Map<String, Object> httpParams;
    @UriParam(label = "security",
              description = "To configure TLS using SSLContextParameters, for example a trust store with the certificate"
                            + " authority of a proxy in between. The Box API connections use its trust managers, and the"
                            + " login page requests of STANDARD_AUTHENTICATION use the whole SSLContext.")
    private SSLContextParameters sslContextParameters;

    public BoxApiName getApiName() {
        return apiName;
    }

    /**
     * The Box API to use: collaborations, comments, event-logs, events, files, folders, groups, search, tasks or users.
     */
    public void setApiName(BoxApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The method of the API to call, such as uploadFile of the files API.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getEnterpriseId() {
        return enterpriseId;
    }

    /**
     * The ID of the Box enterprise whose service account the component connects as, for APP_ENTERPRISE_AUTHENTICATION.
     */
    public void setEnterpriseId(String enterpriseId) {
        this.enterpriseId = enterpriseId;
    }

    public String getUserId() {
        return userId;
    }

    /**
     * The ID of the app user that the component connects as, for APP_USER_AUTHENTICATION.
     */
    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getPublicKeyId() {
        return publicKeyId;
    }

    /**
     * The ID of the public key that Box uses to verify the signature of the JWT assertion, for APP_USER_AUTHENTICATION
     * and APP_ENTERPRISE_AUTHENTICATION.
     */
    public void setPublicKeyId(String publicKeyId) {
        this.publicKeyId = publicKeyId;
    }

    public String getPrivateKeyFile() {
        return privateKeyFile;
    }

    /**
     * The path of the file with the PEM encoded private key that signs the JWT assertion, for APP_USER_AUTHENTICATION
     * and APP_ENTERPRISE_AUTHENTICATION.
     */
    public void setPrivateKeyFile(String privateKey) {
        this.privateKeyFile = privateKey;
    }

    public String getPrivateKeyPassword() {
        return privateKeyPassword;
    }

    /**
     * The password that decrypts the private key of privateKeyFile.
     */
    public void setPrivateKeyPassword(String privateKeyPassword) {
        this.privateKeyPassword = privateKeyPassword;
    }

    public int getMaxCacheEntries() {
        return maxCacheEntries;
    }

    /**
     * The maximum number of access tokens in the in-memory cache that is used when accessTokenCache is not set.
     */
    public void setMaxCacheEntries(int maxCacheEntries) {
        this.maxCacheEntries = maxCacheEntries;
    }

    /**
     * The maximum number of access tokens in the in-memory cache that is used when accessTokenCache is not set.
     */
    public void setMaxCacheEntries(String maxCacheEntries) {
        try {
            this.maxCacheEntries = Integer.decode(maxCacheEntries);
        } catch (NumberFormatException e) {
            throw new RuntimeCamelException(String.format("Invalid 'maxCacheEntries' value: %s", maxCacheEntries), e);
        }
    }

    public EncryptionAlgorithm getEncryptionAlgorithm() {
        return encryptionAlgorithm;
    }

    /**
     * The algorithm that signs the JWT assertion of APP_USER_AUTHENTICATION and APP_ENTERPRISE_AUTHENTICATION.
     */
    public void setEncryptionAlgorithm(EncryptionAlgorithm encryptionAlgorithm) {
        this.encryptionAlgorithm = encryptionAlgorithm;
    }

    /**
     * The algorithm that signs the JWT assertion of APP_USER_AUTHENTICATION and APP_ENTERPRISE_AUTHENTICATION.
     */
    public void setEncryptionAlgorithm(String encryptionAlgorithm) {
        switch (encryptionAlgorithm) {
            case RSA_SHA_256:
                this.encryptionAlgorithm = EncryptionAlgorithm.RSA_SHA_256;
                return;
            case RSA_SHA_384:
                this.encryptionAlgorithm = EncryptionAlgorithm.RSA_SHA_384;
                return;
            case RSA_SHA_512:
                this.encryptionAlgorithm = EncryptionAlgorithm.RSA_SHA_512;
                return;
            default:
                throw new RuntimeCamelException(String.format("Invalid Encryption Algorithm: %s", encryptionAlgorithm));
        }
    }

    public String getAuthenticationType() {
        return authenticationType;
    }

    /**
     * How the component authenticates to Box: APP_USER_AUTHENTICATION (OAuth 2.0 with a JWT assertion, as the app user
     * of userId), APP_ENTERPRISE_AUTHENTICATION (OAuth 2.0 with a JWT assertion, as the service account of the
     * enterprise of enterpriseId) or STANDARD_AUTHENTICATION (OAuth 2.0 with an authorization code, which the component
     * gets by logging in to Box with userName and userPassword; it fails when the account uses 2-step verification).
     */
    public void setAuthenticationType(String authenticationType) {
        switch (authenticationType) {
            case STANDARD_AUTHENTICATION:
            case APP_USER_AUTHENTICATION:
            case APP_ENTERPRISE_AUTHENTICATION:
                this.authenticationType = authenticationType;
                return;
            default:
                throw new RuntimeCamelException(String.format("Invalid Authentication Type: %s", authenticationType));
        }
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The client ID of the Box application.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The client secret of the Box application.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getUserName() {
        return userName;
    }

    /**
     * The login (email address) of the Box user, which the component enters in the Box login form for
     * STANDARD_AUTHENTICATION.
     */
    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getUserPassword() {
        return userPassword;
    }

    /**
     * The password of the Box user, which the component enters in the Box login form for STANDARD_AUTHENTICATION.
     */
    public void setUserPassword(String userPassword) {
        this.userPassword = userPassword;
    }

    public Map<String, Object> getHttpParams() {
        return httpParams;
    }

    /**
     * The proxy for Box connections: the entry http.route.default-proxy (an HttpHost of Apache HttpComponents 5 or a
     * host:port String) is the proxy of the Box API connections and of the requests to the Box login page of
     * STANDARD_AUTHENTICATION, and the entry http.route.socks-proxy set to true makes it a SOCKS proxy.
     */
    public void setHttpParams(Map<String, Object> httpParams) {
        this.httpParams = httpParams;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * To configure TLS using SSLContextParameters, for example a trust store with the certificate authority of a proxy
     * in between. The Box API connections use its trust managers, and the login page requests of
     * STANDARD_AUTHENTICATION use the whole SSLContext.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public IAccessTokenCache getAccessTokenCache() {
        return accessTokenCache;
    }

    /**
     * The cache of the access tokens of APP_USER_AUTHENTICATION and APP_ENTERPRISE_AUTHENTICATION. When not set, an
     * in-memory LRU cache with maxCacheEntries entries is used.
     */
    public void setAccessTokenCache(IAccessTokenCache accessTokenCache) {
        this.accessTokenCache = accessTokenCache;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }

        // Don't check that the classes are equal intentionally to support subclasses
        if (!(o instanceof BoxConfiguration)) {
            return false;
        }

        BoxConfiguration that = (BoxConfiguration) o;

        return maxCacheEntries == that.maxCacheEntries
                && Objects.equals(enterpriseId, that.enterpriseId)
                && Objects.equals(userId, that.userId)
                && Objects.equals(clientId, that.clientId)
                && Objects.equals(publicKeyId, that.publicKeyId)
                && Objects.equals(privateKeyFile, that.privateKeyFile)
                && Objects.equals(privateKeyPassword, that.privateKeyPassword)
                && Objects.equals(clientSecret, that.clientSecret)
                && Objects.equals(userName, that.userName)
                && Objects.equals(userPassword, that.userPassword)
                && Objects.equals(accessTokenCache, that.accessTokenCache)
                && encryptionAlgorithm == that.encryptionAlgorithm
                && Objects.equals(authenticationType, that.authenticationType)
                && Objects.equals(httpParams, that.httpParams)
                && Objects.equals(sslContextParameters, that.sslContextParameters);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                enterpriseId,
                userId,
                clientId,
                publicKeyId,
                privateKeyFile,
                privateKeyPassword,
                clientSecret,
                userName,
                userPassword,
                accessTokenCache,
                maxCacheEntries,
                encryptionAlgorithm,
                authenticationType,
                httpParams,
                sslContextParameters);
    }
}
