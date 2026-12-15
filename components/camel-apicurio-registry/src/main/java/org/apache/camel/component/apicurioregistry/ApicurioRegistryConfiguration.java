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
package org.apache.camel.component.apicurioregistry;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.jsse.SSLContextParameters;

@UriParams
public class ApicurioRegistryConfiguration implements Cloneable {

    @UriParam(label = "common",
              description = "The URL of Apicurio Registry, such as http://localhost:8080. The client appends the path of"
                            + " the REST API v3 (/apis/registry/v3) unless the URL already ends with it, and adds http://"
                            + " when the URL has no scheme. Not used when the endpoint has a registryClient.")
    @Metadata(required = true)
    private String registryUrl;

    @UriParam(label = "producer",
              enums = "createArtifact,updateArtifact,deleteArtifact,getArtifactContent,getArtifactMetadata,searchArtifacts,listVersions,createGroup,testCompatibility,validate",
              description = "The operation that the producer performs. The CamelApicurioRegistryOperation header overrides it.")
    private String operation;

    @UriParam(label = "producer", defaultValue = "JSON",
              description = "The artifact type that createArtifact gives a new artifact, such as AVRO, PROTOBUF, JSON (JSON"
                            + " Schema), OPENAPI, ASYNCAPI, GRAPHQL, WSDL or XSD. The producer also uses it to choose the"
                            + " content type of PROTOBUF and GRAPHQL content when the CamelApicurioRegistryContentType header"
                            + " is not set. The CamelApicurioRegistryArtifactType header overrides it.")
    private String artifactType = "JSON";

    @UriParam(label = "security", enums = "none,basic,oidc", defaultValue = "none",
              description = "How the client authenticates to the registry: none, basic (HTTP Basic with username and password)"
                            + " or oidc (an OAuth2 access token from tokenEndpoint, obtained with the client credentials grant"
                            + " using clientId, clientSecret and scope).")
    private String authType = "none";

    @UriParam(label = "security", description = "Username for basic authentication")
    private String username;

    @UriParam(label = "security", security = "secret", description = "Password for basic authentication")
    private String password;

    @UriParam(label = "security",
              description = "The full URL of the OAuth2 token endpoint that issues the access token when authType is oidc.")
    private String tokenEndpoint;

    @UriParam(label = "security", description = "OAuth2 client ID")
    private String clientId;

    @UriParam(label = "security", security = "secret", description = "OAuth2 client secret")
    private String clientSecret;

    @UriParam(label = "security",
              description = "The OAuth2 scope to request with the access token when authType is oidc. Separate several"
                            + " scopes with spaces.")
    private String scope;

    @UriParam(label = "producer",
              description = "What createArtifact does when the artifact already exists: FAIL rejects the request (HTTP 409),"
                            + " CREATE_VERSION adds the content as a new version, and FIND_OR_CREATE_VERSION returns the"
                            + " existing version with the same content or adds a new version when there is none. The"
                            + " CamelApicurioRegistryIfExists header overrides it.",
              enums = "FAIL,CREATE_VERSION,FIND_OR_CREATE_VERSION",
              defaultValue = "FAIL")
    private String ifExists = "FAIL";

    @UriParam(label = "consumer",
              description = "Whether the consumer fetches the content of each new artifact version and sets it as the message"
                            + " body (byte[]). If false, the body is the version metadata (a SearchedVersion of the"
                            + " Apicurio Registry Java SDK). If true, DISABLED versions are skipped, because the registry"
                            + " does not return their content.",
              defaultValue = "false")
    private boolean fetchContent;

    @UriParam(label = "producer",
              description = "Whether the validate operation fails with an ApicurioRegistryValidationException when the content"
                            + " breaks a rule of the registry. If false, the exchange continues and the outcome is only in the"
                            + " CamelApicurioRegistryValidationResult and CamelApicurioRegistryValidationErrors headers. Does"
                            + " not apply to testCompatibility, which never fails on a rule violation.",
              defaultValue = "true")
    private boolean failOnValidation = true;

    @UriParam(label = "security",
              description = "To configure TLS, such as a trust store for a registry with a private CA or a client"
                            + " certificate (mTLS), using the Camel JSSE configuration. Also applies to the OAuth2"
                            + " token endpoint.")
    private SSLContextParameters sslContextParameters;

    @UriParam(label = "proxy", description = "The proxy host to use for registry (and OAuth2 token) requests")
    private String proxyHost;

    @UriParam(label = "proxy", description = "The port of the proxy set with proxyHost. If not set, Vert.x uses port 3128.")
    private Integer proxyPort;

    @UriParam(label = "proxy", description = "The username for proxy authentication")
    private String proxyUsername;

    @UriParam(label = "proxy", security = "secret", description = "The password for proxy authentication")
    private String proxyPassword;

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * To configure TLS, such as a trust store for a registry with a private CA or a client certificate (mTLS), using
     * the Camel JSSE configuration. Also applies to the OAuth2 token endpoint.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The proxy host to use for registry (and OAuth2 token) requests
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy set with proxyHost. If not set, Vert.x uses port 3128.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getProxyUsername() {
        return proxyUsername;
    }

    /**
     * The username for proxy authentication
     */
    public void setProxyUsername(String proxyUsername) {
        this.proxyUsername = proxyUsername;
    }

    public String getProxyPassword() {
        return proxyPassword;
    }

    /**
     * The password for proxy authentication
     */
    public void setProxyPassword(String proxyPassword) {
        this.proxyPassword = proxyPassword;
    }

    public String getRegistryUrl() {
        return registryUrl;
    }

    /**
     * The URL of Apicurio Registry, such as http://localhost:8080. The client appends the path of the REST API v3
     * (/apis/registry/v3) unless the URL already ends with it, and adds http:// when the URL has no scheme. Not used
     * when the endpoint has a registryClient.
     */
    public void setRegistryUrl(String registryUrl) {
        this.registryUrl = registryUrl;
    }

    public String getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelApicurioRegistryOperation header overrides it.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getArtifactType() {
        return artifactType;
    }

    /**
     * The artifact type that createArtifact gives a new artifact, such as AVRO, PROTOBUF, JSON (JSON Schema), OPENAPI,
     * ASYNCAPI, GRAPHQL, WSDL or XSD. The producer also uses it to choose the content type of PROTOBUF and GRAPHQL
     * content when the CamelApicurioRegistryContentType header is not set. The CamelApicurioRegistryArtifactType header
     * overrides it.
     */
    public void setArtifactType(String artifactType) {
        this.artifactType = artifactType;
    }

    public String getAuthType() {
        return authType;
    }

    /**
     * How the client authenticates to the registry: none, basic (HTTP Basic with username and password) or oidc (an
     * OAuth2 access token from tokenEndpoint, obtained with the client credentials grant using clientId, clientSecret
     * and scope).
     */
    public void setAuthType(String authType) {
        this.authType = authType;
    }

    public String getUsername() {
        return username;
    }

    /**
     * Username for basic authentication
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * Password for basic authentication
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getTokenEndpoint() {
        return tokenEndpoint;
    }

    /**
     * The full URL of the OAuth2 token endpoint that issues the access token when authType is oidc.
     */
    public void setTokenEndpoint(String tokenEndpoint) {
        this.tokenEndpoint = tokenEndpoint;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * OAuth2 client ID
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * OAuth2 client secret
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getScope() {
        return scope;
    }

    /**
     * The OAuth2 scope to request with the access token when authType is oidc. Separate several scopes with spaces.
     */
    public void setScope(String scope) {
        this.scope = scope;
    }

    public String getIfExists() {
        return ifExists;
    }

    /**
     * What createArtifact does when the artifact already exists: FAIL rejects the request (HTTP 409), CREATE_VERSION
     * adds the content as a new version, and FIND_OR_CREATE_VERSION returns the existing version with the same content
     * or adds a new version when there is none. The CamelApicurioRegistryIfExists header overrides it.
     */
    public void setIfExists(String ifExists) {
        this.ifExists = ifExists;
    }

    public boolean isFetchContent() {
        return fetchContent;
    }

    /**
     * Whether the consumer fetches the content of each new artifact version and sets it as the message body (byte[]).
     * If false, the body is the version metadata (a SearchedVersion of the Apicurio Registry Java SDK). If true,
     * DISABLED versions are skipped, because the registry does not return their content.
     */
    public void setFetchContent(boolean fetchContent) {
        this.fetchContent = fetchContent;
    }

    public boolean isFailOnValidation() {
        return failOnValidation;
    }

    /**
     * Whether the validate operation fails with an ApicurioRegistryValidationException when the content breaks a rule
     * of the registry. If false, the exchange continues and the outcome is only in the
     * CamelApicurioRegistryValidationResult and CamelApicurioRegistryValidationErrors headers. Does not apply to
     * testCompatibility, which never fails on a rule violation.
     */
    public void setFailOnValidation(boolean failOnValidation) {
        this.failOnValidation = failOnValidation;
    }

    public ApicurioRegistryConfiguration copy() {
        try {
            return (ApicurioRegistryConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
