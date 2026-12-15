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
package org.apache.camel.component.olingo4;

import java.util.Map;

import org.apache.camel.component.olingo4.internal.Olingo4ApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.apache.http.HttpHost;
import org.apache.http.entity.ContentType;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.impl.nio.client.HttpAsyncClientBuilder;

/**
 * Component configuration for Olingo4 component.
 */
@UriParams
@Configurer(extended = true)
@Deprecated(since = "4.18")
public class Olingo4Configuration {

    private static final String DEFAULT_CONTENT_TYPE = ContentType.APPLICATION_JSON.toString();
    private static final int DEFAULT_TIMEOUT = 30 * 1000;

    @UriPath(description = "The API to use. The component has only the DEFAULT API, which can be left out of the URI.")
    @Metadata(required = true)
    private Olingo4ApiName apiName;
    @UriPath(description = "The operation to call: read, uread, create, update, patch, merge, delete, batch or action. The consumer supports only read and uread.")
    @Metadata(required = true)
    private String methodName;
    @UriParam(description = "The base URI of the OData service, for example https://services.odata.org/TripPinRESTierService. The resource paths are relative to it.")
    private String serviceUri;
    @UriParam(defaultValue = "application/json;charset=utf-8",
              description = "The content type of the OData payloads: application/json or an XML type such as application/atom+xml. It sets the Accept header of the requests and the format of the request bodies made from a ClientEntity, and the responses of read are parsed in this format. A JSON String body is always sent as application/json, and $metadata, the service document, $count and $value use their own content types.")
    private String contentType = DEFAULT_CONTENT_TYPE;
    @UriParam(description = "HTTP headers to add to every request to the service, for example an Authorization header. They replace the headers of the same name that the component sets.")
    private Map<String, String> httpHeaders;
    @UriParam(defaultValue = "" + DEFAULT_TIMEOUT,
              description = "The timeout in milliseconds to establish the HTTP connection to the service. 0 means no timeout. Not used when httpAsyncClientBuilder is set.")
    private int connectTimeout = DEFAULT_TIMEOUT;
    @UriParam(defaultValue = "" + DEFAULT_TIMEOUT,
              description = "The socket timeout (SO_TIMEOUT) in milliseconds: the longest time to wait for data from the service between two packets. 0 means no timeout. Not used when httpAsyncClientBuilder is set.")
    private int socketTimeout = DEFAULT_TIMEOUT;
    @UriParam(description = "The HTTP proxy to send the requests through, as an org.apache.http.HttpHost. Not used when httpAsyncClientBuilder is set.")
    private HttpHost proxy;
    @UriParam(label = "security",
              description = "The SSL/TLS configuration for HTTPS connections to the service. When not set, the global SSL context parameters are used if useGlobalSslContextParameters is enabled, otherwise the default SSL context of the JVM. Not used when httpAsyncClientBuilder is set.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "advanced",
              description = "A custom Apache HttpAsyncClient builder to create the HTTP client with. When set, connectTimeout, socketTimeout, proxy and sslContextParameters are not used. Set a socket timeout on the builder, otherwise a request can wait forever for the response.")
    private HttpAsyncClientBuilder httpAsyncClientBuilder;
    @UriParam(label = "advanced",
              description = "A custom Apache HttpClient builder for a synchronous HTTP client. Currently not used: the component always creates an asynchronous client, from httpAsyncClientBuilder or from connectTimeout, socketTimeout, proxy and sslContextParameters.")
    private HttpClientBuilder httpClientBuilder;
    @UriParam(description = "Whether to leave out the results that this consumer or producer has already returned: a result counts as seen when an earlier one had the same hash code, which Olingo computes from the content. The hash codes are kept in memory. For an entity set or a collection, only the entities or values not seen before are kept; a single result seen before is dropped (the producer returns null).")
    private boolean filterAlreadySeen;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer sends one message per entity of an entity set, or per value of a collection, instead of one message with the whole result.")
    private boolean splitResult = true;

    public Olingo4ApiName getApiName() {
        return apiName;
    }

    /**
     * The API to use. The component has only the DEFAULT API, which can be left out of the URI.
     */
    public void setApiName(Olingo4ApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The operation to call: read, uread, create, update, patch, merge, delete, batch or action. The consumer supports
     * only read and uread.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getServiceUri() {
        return serviceUri;
    }

    /**
     * The base URI of the OData service, for example https://services.odata.org/TripPinRESTierService. The resource
     * paths are relative to it.
     */
    public void setServiceUri(String serviceUri) {
        this.serviceUri = serviceUri;
    }

    public String getContentType() {
        return contentType;
    }

    /**
     * The content type of the OData payloads: application/json or an XML type such as application/atom+xml. It sets the
     * Accept header of the requests and the format of the request bodies made from a ClientEntity, and the responses of
     * read are parsed in this format. A JSON String body is always sent as application/json, and $metadata, the service
     * document, $count and $value use their own content types.
     */
    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public Map<String, String> getHttpHeaders() {
        return httpHeaders;
    }

    /**
     * HTTP headers to add to every request to the service, for example an Authorization header. They replace the
     * headers of the same name that the component sets.
     */
    public void setHttpHeaders(Map<String, String> httpHeaders) {
        this.httpHeaders = httpHeaders;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * The timeout in milliseconds to establish the HTTP connection to the service. 0 means no timeout. Not used when
     * httpAsyncClientBuilder is set.
     */
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getSocketTimeout() {
        return socketTimeout;
    }

    /**
     * The socket timeout (SO_TIMEOUT) in milliseconds: the longest time to wait for data from the service between two
     * packets. 0 means no timeout. Not used when httpAsyncClientBuilder is set.
     */
    public void setSocketTimeout(int socketTimeout) {
        this.socketTimeout = socketTimeout;
    }

    public HttpHost getProxy() {
        return proxy;
    }

    /**
     * The HTTP proxy to send the requests through, as an org.apache.http.HttpHost. Not used when httpAsyncClientBuilder
     * is set.
     */
    public void setProxy(HttpHost proxy) {
        this.proxy = proxy;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL/TLS configuration for HTTPS connections to the service. When not set, the global SSL context parameters
     * are used if useGlobalSslContextParameters is enabled, otherwise the default SSL context of the JVM. Not used when
     * httpAsyncClientBuilder is set.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public HttpAsyncClientBuilder getHttpAsyncClientBuilder() {
        return httpAsyncClientBuilder;
    }

    /**
     * A custom Apache HttpAsyncClient builder to create the HTTP client with. When set, connectTimeout, socketTimeout,
     * proxy and sslContextParameters are not used. Set a socket timeout on the builder, otherwise a request can wait
     * forever for the response.
     */
    public void setHttpAsyncClientBuilder(HttpAsyncClientBuilder httpAsyncClientBuilder) {
        this.httpAsyncClientBuilder = httpAsyncClientBuilder;
    }

    public HttpClientBuilder getHttpClientBuilder() {
        return httpClientBuilder;
    }

    /**
     * A custom Apache HttpClient builder for a synchronous HTTP client. Currently not used: the component always
     * creates an asynchronous client, from httpAsyncClientBuilder or from connectTimeout, socketTimeout, proxy and
     * sslContextParameters.
     */
    public void setHttpClientBuilder(HttpClientBuilder httpClientBuilder) {
        this.httpClientBuilder = httpClientBuilder;
    }

    public boolean isFilterAlreadySeen() {
        return filterAlreadySeen;
    }

    /**
     * Whether to leave out the results that this consumer or producer has already returned: a result counts as seen
     * when an earlier one had the same hash code, which Olingo computes from the content. The hash codes are kept in
     * memory. For an entity set or a collection, only the entities or values not seen before are kept; a single result
     * seen before is dropped (the producer returns null).
     */
    public void setFilterAlreadySeen(boolean filterAlreadySeen) {
        this.filterAlreadySeen = filterAlreadySeen;
    }

    public boolean isSplitResult() {
        return splitResult;
    }

    /**
     * Whether the consumer sends one message per entity of an entity set, or per value of a collection, instead of one
     * message with the whole result.
     */
    public void setSplitResult(boolean splitResult) {
        this.splitResult = splitResult;
    }

    @Override
    public int hashCode() {
        return new HashCodeBuilder().append(serviceUri).append(contentType).append(httpHeaders).append(connectTimeout)
                .append(socketTimeout).append(proxy)
                .append(sslContextParameters).append(httpAsyncClientBuilder).append(httpClientBuilder).hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        if (obj instanceof Olingo4Configuration) {
            Olingo4Configuration other = (Olingo4Configuration) obj;
            return serviceUri == null
                    ? other.serviceUri == null
                    : serviceUri.equals(other.serviceUri) && contentType == null
                            ? other.contentType == null
                    : contentType.equals(other.contentType) && httpHeaders == null
                            ? other.httpHeaders == null
                    : httpHeaders.equals(other.httpHeaders) && connectTimeout == other.connectTimeout
                            && socketTimeout == other.socketTimeout && proxy == null
                            ? other.proxy == null
                    : proxy.equals(other.proxy) && sslContextParameters == null
                            ? other.sslContextParameters == null
                    : sslContextParameters.equals(other.sslContextParameters) && httpAsyncClientBuilder == null
                            ? other.httpAsyncClientBuilder == null
                    : httpAsyncClientBuilder.equals(other.httpAsyncClientBuilder) && httpClientBuilder == null
                            ? other.httpClientBuilder == null
                    : httpClientBuilder.equals(other.httpClientBuilder);
        }
        return false;
    }
}
