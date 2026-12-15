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
package org.apache.camel.component.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.api.EncodingEnum;
import ca.uhn.fhir.rest.api.SummaryEnum;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.IRestfulClientFactory;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import org.apache.camel.component.fhir.internal.FhirApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;

/**
 * Component configuration for FHIR component.
 */
@UriParams
@Configurer(extended = true)
public class FhirConfiguration {

    @UriPath(description = "The API to use: capabilities, create, delete, history, load-page, meta, operation, patch, read,"
                           + " search, transaction, update or validate.")
    @Metadata(required = true)
    private FhirApiName apiName;
    @UriPath(description = "The method of the API to call, such as resourceById for read or searchByUrl for search.")
    @Metadata(required = true)
    private String methodName;
    @UriParam(description = "The base URL of the FHIR server, such as http://localhost:8080/fhir. Required unless client is"
                            + " set.")
    private String serverUrl;
    @UriParam(description = "The FHIR version of the server and of the HAPI FHIR model classes, used to create the"
                            + " FhirContext. Not used when fhirContext or client is set.",
              defaultValue = "R4", javaType = "java.lang.String")
    private FhirVersionEnum fhirVersion = FhirVersionEnum.R4;
    @UriParam(description = "Whether to pretty-print the request bodies and to ask the server for pretty-printed responses"
                            + " with the _pretty=true parameter.")
    private boolean prettyPrint;
    @UriParam(description = "The encoding of the request bodies and of the responses that the client asks the server for,"
                            + " with the Accept header and, on GET requests, the _format parameter. When not set, the"
                            + " requests are encoded as JSON.",
              enums = "JSON, XML", javaType = "java.lang.String")
    private EncodingEnum encoding;
    @UriParam(description = "The user name for HTTP basic authentication. The password option is used with it."
                            + " Not used when accessToken is set.",
              label = "security", security = "secret")
    private String username;
    @UriParam(description = "The password for HTTP basic authentication, used when username is set."
                            + " Not used when accessToken is set.",
              label = "security",
              security = "secret")
    private String password;
    @UriParam(description = "The access token sent as a bearer token in the Authorization header of each request, such as"
                            + " an OAuth 2.0 access token.",
              label = "security", security = "secret")
    private String accessToken;
    @UriParam(description = "Whether to log the summary, headers and body of each request and response, with the HAPI FHIR"
                            + " LoggingInterceptor.")
    private boolean log;
    @UriParam(description = "Whether to compress the request bodies (of POST, PUT and PATCH requests) with GZIP, and set"
                            + " the Content-Encoding: gzip header.",
              label = "advanced")
    private boolean compress;
    @UriParam(description = "Asks the server to return a summary of the resources with the _summary parameter on each"
                            + " request: COUNT (only the count of matches), TEXT (only the text, id, meta and mandatory"
                            + " elements), DATA (all elements but the text), TRUE (only the elements marked as summary) or"
                            + " FALSE (all elements).",
              label = "advanced", javaType = "java.lang.String")
    private SummaryEnum summary;
    @UriParam(description = "The value of the Cookie header to add to each request, such as name=value for an HTTP session"
                            + " cookie.",
              label = "advanced")
    private String sessionCookie;
    @UriParam(description = "The HAPI FHIR FhirContext to use. A FhirContext is expensive to create, so set it to share one"
                            + " between endpoints. When set, fhirVersion is not used."
                            + " Timeout, proxy and validationMode options are applied to the shared context's client factory,"
                            + " so endpoints sharing one context also share those settings.",
              label = "advanced")
    private FhirContext fhirContext;
    @UriParam(description = "Whether to fetch and check the capability statement of the server when the endpoint creates"
                            + " its client, whatever validationMode is set to.",
              label = "advanced")
    private boolean forceConformanceCheck;
    @UriParam(description = "Whether the client fetches the capability statement (metadata) of the server and checks its"
                            + " FHIR version before the first request to that server: ONCE does it once for each server"
                            + " base URL, NEVER does not.",
              defaultValue = "ONCE", label = "advanced", javaType = "java.lang.String")
    private ServerValidationModeEnum validationMode;
    @UriParam(description = "Whether the FhirContext scans a model class for its children only when they are first"
                            + " accessed, rather than up front. This makes the startup faster."
                            + " Not applied when fhirContext is set.",
              defaultValue = "false", label = "advanced")
    private boolean deferModelScanning;
    @UriParam(description = "The timeout in milliseconds to establish the TCP connection to the server.", label = "advanced",
              defaultValue = "10000")
    private Integer connectionTimeout;
    @UriParam(description = "The socket timeout in milliseconds: the longest time to wait for data from the server.",
              label = "advanced", defaultValue = "10000")
    private Integer socketTimeout;
    @UriParam(label = "proxy", description = "The host of the HTTP proxy to connect through. Used only together with"
                                             + " proxyPort.")
    private String proxyHost;
    @UriParam(label = "proxy", description = "The port of the HTTP proxy to connect through. Used only together with"
                                             + " proxyHost.")
    private Integer proxyPort;
    @UriParam(label = "proxy", description = "The user name to authenticate to the HTTP proxy with.", security = "secret")
    private String proxyUser;
    @UriParam(label = "proxy", description = "The password to authenticate to the HTTP proxy with, used when proxyUser is"
                                             + " set.",
              security = "secret")
    private String proxyPassword;
    @UriParam(label = "advanced", description = "The HAPI FHIR IGenericClient to use. When set, the endpoint uses it as is"
                                                + " and the options that configure the client, such as serverUrl, the"
                                                + " timeouts and the authentication, are not used.")
    private IGenericClient client;
    @UriParam(label = "advanced", description = "The HAPI FHIR IRestfulClientFactory that the FhirContext uses to create"
                                                + " the HTTP client. The timeout, proxy and validationMode options are"
                                                + " applied to it.")
    private IRestfulClientFactory clientFactory;

    public String getServerUrl() {
        return serverUrl;
    }

    /**
     * The base URL of the FHIR server, such as http://localhost:8080/fhir. Required unless client is set.
     */
    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public FhirVersionEnum getFhirVersion() {
        return fhirVersion;
    }

    /**
     * The FHIR version of the server and of the HAPI FHIR model classes, used to create the FhirContext. Not used when
     * fhirContext or client is set.
     */
    public void setFhirVersion(String fhirVersion) {
        this.fhirVersion = FhirVersionEnum.valueOf(fhirVersion);
    }

    public EncodingEnum getEncoding() {
        return encoding;
    }

    /**
     * The encoding of the request bodies and of the responses that the client asks the server for, with the Accept
     * header and, on GET requests, the _format parameter. When not set, the requests are encoded as JSON.
     */
    public void setEncoding(String encoding) {
        this.encoding = EncodingEnum.valueOf(encoding);
    }

    public boolean isPrettyPrint() {
        return prettyPrint;
    }

    /**
     * Whether to pretty-print the request bodies and to ask the server for pretty-printed responses with the
     * _pretty=true parameter.
     */
    public void setPrettyPrint(boolean prettyPrint) {
        this.prettyPrint = prettyPrint;
    }

    public SummaryEnum getSummary() {
        return summary;
    }

    /**
     * Asks the server to return a summary of the resources with the _summary parameter on each request: COUNT (only the
     * count of matches), TEXT (only the text, id, meta and mandatory elements), DATA (all elements but the text), TRUE
     * (only the elements marked as summary) or FALSE (all elements).
     */
    public void setSummary(String summary) {
        this.summary = SummaryEnum.valueOf(summary);
    }

    public FhirApiName getApiName() {
        return apiName;
    }

    /**
     * The API to use: capabilities, create, delete, history, load-page, meta, operation, patch, read, search,
     * transaction, update or validate.
     */
    public void setApiName(FhirApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The method of the API to call, such as resourceById for read or searchByUrl for search.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public FhirContext getFhirContext() {
        return fhirContext;
    }

    /**
     * The HAPI FHIR FhirContext to use. A FhirContext is expensive to create, so set it to share one between endpoints.
     * When set, fhirVersion is not used. Timeout, proxy and validationMode options are applied to the shared context's
     * client factory, so endpoints sharing one context also share those settings.
     */
    public void setFhirContext(FhirContext fhirContext) {
        this.fhirContext = fhirContext;
    }

    public boolean isForceConformanceCheck() {
        return forceConformanceCheck;
    }

    /**
     * Whether to fetch and check the capability statement of the server when the endpoint creates its client, whatever
     * validationMode is set to.
     */
    public void setForceConformanceCheck(boolean forceConformanceCheck) {
        this.forceConformanceCheck = forceConformanceCheck;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name for HTTP basic authentication. The password option is used with it. Not used when accessToken is
     * set.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for HTTP basic authentication, used when username is set. Not used when accessToken is set.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The access token sent as a bearer token in the Authorization header of each request, such as an OAuth 2.0 access
     * token.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public boolean isLog() {
        return log;
    }

    /**
     * Whether to log the summary, headers and body of each request and response, with the HAPI FHIR LoggingInterceptor.
     */
    public void setLog(boolean log) {
        this.log = log;
    }

    public boolean isCompress() {
        return compress;
    }

    /**
     * Whether to compress the request bodies (of POST, PUT and PATCH requests) with GZIP, and set the Content-Encoding:
     * gzip header.
     */
    public void setCompress(boolean compress) {
        this.compress = compress;
    }

    public String getSessionCookie() {
        return sessionCookie;
    }

    /**
     * The value of the Cookie header to add to each request, such as name=value for an HTTP session cookie.
     */
    public void setSessionCookie(String sessionCookie) {
        this.sessionCookie = sessionCookie;
    }

    public ServerValidationModeEnum getValidationMode() {
        return validationMode;
    }

    /**
     * Whether the client fetches the capability statement (metadata) of the server and checks its FHIR version before
     * the first request to that server: ONCE does it once for each server base URL, NEVER does not.
     */
    public void setValidationMode(String validationMode) {
        this.validationMode = ServerValidationModeEnum.valueOf(validationMode);
    }

    public boolean isDeferModelScanning() {
        return deferModelScanning;
    }

    /**
     * Whether the FhirContext scans a model class for its children only when they are first accessed, rather than up
     * front. This makes the startup faster. Not applied when fhirContext is set.
     */
    public void setDeferModelScanning(boolean deferModelScanning) {
        this.deferModelScanning = deferModelScanning;
    }

    public Integer getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The timeout in milliseconds to establish the TCP connection to the server.
     */
    public void setConnectionTimeout(Integer connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public Integer getSocketTimeout() {
        return socketTimeout;
    }

    /**
     * The socket timeout in milliseconds: the longest time to wait for data from the server.
     */
    public void setSocketTimeout(Integer socketTimeout) {
        this.socketTimeout = socketTimeout;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host of the HTTP proxy to connect through. Used only together with proxyPort.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public String getProxyPassword() {
        return proxyPassword;
    }

    /**
     * The password to authenticate to the HTTP proxy with, used when proxyUser is set.
     */
    public void setProxyPassword(String proxyPassword) {
        this.proxyPassword = proxyPassword;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the HTTP proxy to connect through. Used only together with proxyHost.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getProxyUser() {
        return proxyUser;
    }

    /**
     * The user name to authenticate to the HTTP proxy with.
     */
    public void setProxyUser(String proxyUser) {
        this.proxyUser = proxyUser;
    }

    public IGenericClient getClient() {
        return client;
    }

    /**
     * The HAPI FHIR IGenericClient to use. When set, the endpoint uses it as is and the options that configure the
     * client, such as serverUrl, the timeouts and the authentication, are not used.
     */
    public void setClient(IGenericClient client) {
        this.client = client;
    }

    public IRestfulClientFactory getClientFactory() {
        return clientFactory;
    }

    /**
     * The HAPI FHIR IRestfulClientFactory that the FhirContext uses to create the HTTP client. The timeout, proxy and
     * validationMode options are applied to it.
     */
    public void setClientFactory(IRestfulClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    @Override
    public boolean equals(Object other) {
        if (other instanceof FhirConfiguration) {
            FhirConfiguration otherFhirConfiguration = (FhirConfiguration) other;
            return ObjectHelper.equal(prettyPrint, otherFhirConfiguration.isPrettyPrint())
                    && ObjectHelper.equal(log, otherFhirConfiguration.isLog())
                    && ObjectHelper.equal(compress, otherFhirConfiguration.isCompress())
                    && ObjectHelper.equal(forceConformanceCheck, otherFhirConfiguration.isForceConformanceCheck())
                    && ObjectHelper.equal(fhirVersion, otherFhirConfiguration.getFhirVersion())
                    && ObjectHelper.equal(deferModelScanning, otherFhirConfiguration.isDeferModelScanning())
                    && ObjectHelper.equal(encoding, otherFhirConfiguration.getEncoding())
                    && ObjectHelper.equal(username, otherFhirConfiguration.getUsername())
                    && ObjectHelper.equal(password, otherFhirConfiguration.getPassword())
                    && ObjectHelper.equal(accessToken, otherFhirConfiguration.getAccessToken())
                    && ObjectHelper.equal(summary, otherFhirConfiguration.getSummary())
                    && ObjectHelper.equal(sessionCookie, otherFhirConfiguration.getSessionCookie())
                    && ObjectHelper.equal(validationMode, otherFhirConfiguration.getValidationMode())
                    && ObjectHelper.equal(connectionTimeout, otherFhirConfiguration.getConnectionTimeout())
                    && ObjectHelper.equal(socketTimeout, otherFhirConfiguration.getSocketTimeout())
                    && ObjectHelper.equal(proxyHost, otherFhirConfiguration.getProxyHost())
                    && ObjectHelper.equal(proxyPort, otherFhirConfiguration.getProxyPort())
                    && ObjectHelper.equal(proxyUser, otherFhirConfiguration.getProxyUser())
                    && ObjectHelper.equal(proxyPassword, otherFhirConfiguration.getProxyPassword())
                    && ObjectHelper.equal(client, otherFhirConfiguration.getClient())
                    && ObjectHelper.equal(clientFactory, otherFhirConfiguration.getClientFactory())
                    && ObjectHelper.equal(serverUrl, otherFhirConfiguration.getServerUrl());
        }
        return false;
    }

    @Override
    public int hashCode() {
        int result = serverUrl != null ? serverUrl.hashCode() : 0;
        result = 31 * result + (fhirVersion != null ? fhirVersion.hashCode() : 0);
        result = 31 * result + (prettyPrint ? 1 : 0);
        result = 31 * result + (encoding != null ? encoding.hashCode() : 0);
        result = 31 * result + (username != null ? username.hashCode() : 0);
        result = 31 * result + (password != null ? password.hashCode() : 0);
        result = 31 * result + (accessToken != null ? accessToken.hashCode() : 0);
        result = 31 * result + (log ? 1 : 0);
        result = 31 * result + (compress ? 1 : 0);
        result = 31 * result + (summary != null ? summary.hashCode() : 0);
        result = 31 * result + (sessionCookie != null ? sessionCookie.hashCode() : 0);
        result = 31 * result + (forceConformanceCheck ? 1 : 0);
        result = 31 * result + (validationMode != null ? validationMode.hashCode() : 0);
        result = 31 * result + (deferModelScanning ? 1 : 0);
        result = 31 * result + (connectionTimeout != null ? connectionTimeout.hashCode() : 0);
        result = 31 * result + (socketTimeout != null ? socketTimeout.hashCode() : 0);
        result = 31 * result + (proxyHost != null ? proxyHost.hashCode() : 0);
        result = 31 * result + (proxyPort != null ? proxyPort.hashCode() : 0);
        result = 31 * result + (proxyUser != null ? proxyUser.hashCode() : 0);
        result = 31 * result + (proxyPassword != null ? proxyPassword.hashCode() : 0);
        return result;
    }
}
