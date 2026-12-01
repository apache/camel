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
package org.apache.camel.component.olingo2;

import java.util.Map;

import org.apache.camel.component.olingo2.internal.Olingo2ApiName;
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
import org.apache.olingo.odata2.api.ep.EntityProviderReadProperties;
import org.apache.olingo.odata2.api.ep.EntityProviderWriteProperties;

/**
 * Component configuration for Olingo2 component.
 */
@UriParams
@Configurer(extended = true)
@Deprecated(since = "4.18")
public class Olingo2Configuration {

    private static final String DEFAULT_CONTENT_TYPE = ContentType.APPLICATION_JSON.toString();
    private static final int DEFAULT_TIMEOUT = 30 * 1000;

    @UriPath(description = "The API to use. The only API is DEFAULT, which can be left out of the URI, as in"
                           + " olingo2:read/Manufacturers.")
    @Metadata(required = true)
    private Olingo2ApiName apiName;
    @UriPath(description = "The operation to call: read, uread, create, update, patch, merge, delete or batch. A consumer"
                           + " supports only read and uread. A path after the operation in the URI, as in"
                           + " olingo2:read/Manufacturers, sets the resourcePath option.")
    @Metadata(required = true)
    private String methodName;
    @UriParam(description = "The base URI of the OData 2.0 service, such as http://services.odata.org/OData/OData.svc. The"
                            + " resource paths are relative to it. It must be set, on the endpoint or on the component.")
    private String serviceUri;
    @UriParam(description = "The content type of the entries, feeds, properties and links in the requests and the"
                            + " responses, sent in the Content-Type and Accept headers: application/json for JSON, or"
                            + " application/atom+xml for Atom (XML). The service document, $metadata, $value and $count"
                            + " use their own content type.",
              defaultValue = "application/json;charset=utf-8")
    private String contentType = DEFAULT_CONTENT_TYPE;
    @UriParam(description = "The HTTP headers to add to each request, as a Map of header names to values, such as an"
                            + " Authorization header. A header of the same name in endpointHttpHeaders overrides it.")
    private Map<String, String> httpHeaders;
    @UriParam(description = "The Olingo EntityProviderReadProperties used to parse the feeds, entries, properties and"
                            + " function import results in the responses, batch responses included.")
    private EntityProviderReadProperties entityProviderReadProperties;
    @UriParam(description = "The Olingo EntityProviderWriteProperties used to write the request data of create, update,"
                            + " patch, merge and batch, for example to omit the JSON wrapper or to write only the content"
                            + " of an entry. The service root in them is replaced with serviceUri, and merge always"
                            + " writes only the properties that are in the data.")
    private EntityProviderWriteProperties entityProviderWriteProperties;
    @UriParam(description = "The timeout in milliseconds to establish an HTTP connection. 0 means no timeout, and a"
                            + " negative value uses the system default. Not used when httpAsyncClientBuilder is set.",
              defaultValue = "" + DEFAULT_TIMEOUT)
    private int connectTimeout = DEFAULT_TIMEOUT;
    @UriParam(description = "The socket timeout (SO_TIMEOUT) in milliseconds: the longest time without data between two"
                            + " packets while waiting for a response. 0 means no timeout, and a negative value uses the"
                            + " system default. Not used when httpAsyncClientBuilder is set.",
              defaultValue = "" + DEFAULT_TIMEOUT)
    private int socketTimeout = DEFAULT_TIMEOUT;
    @UriParam(description = "The HTTP proxy to send the requests through, as an Apache HttpHost. Not used when"
                            + " httpAsyncClientBuilder is set.")
    private HttpHost proxy;
    @UriParam(description = "The SSL/TLS configuration of the HTTP client. When not set, the global SSL context parameters"
                            + " are used if useGlobalSslContextParameters is enabled on the component, else the JVM"
                            + " defaults. Not used when httpAsyncClientBuilder is set.",
              label = "security")
    private SSLContextParameters sslContextParameters;
    @UriParam(description = "A custom Apache HttpAsyncClientBuilder to create the HTTP client with. When set,"
                            + " connectTimeout, socketTimeout, proxy and sslContextParameters are not used, so set a"
                            + " socket timeout in the builder, otherwise a request can block forever.",
              label = "advanced")
    private HttpAsyncClientBuilder httpAsyncClientBuilder;
    @UriParam(description = "Not used: the component always creates an asynchronous HTTP client, from"
                            + " httpAsyncClientBuilder or from the other HTTP options.",
              label = "advanced")
    private HttpClientBuilder httpClientBuilder;
    @UriParam(description = "Whether to leave out of the results the entries and values that this consumer or producer"
                            + " has already returned. An entry counts as returned before when its ID, URI and properties"
                            + " give the same hash code; the hash codes are kept in memory.")
    private boolean filterAlreadySeen;
    @UriParam(description = "Whether the consumer sends each entry of a feed, or each element of a List result, as a"
                            + " message of its own. When false, the whole result is one message.",
              label = "consumer", defaultValue = "true")
    private boolean splitResult = true;

    public Olingo2ApiName getApiName() {
        return apiName;
    }

    public void setApiName(Olingo2ApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getServiceUri() {
        return serviceUri;
    }

    public void setServiceUri(String serviceUri) {
        this.serviceUri = serviceUri;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public Map<String, String> getHttpHeaders() {
        return httpHeaders;
    }

    public void setHttpHeaders(Map<String, String> httpHeaders) {
        this.httpHeaders = httpHeaders;
    }

    public EntityProviderReadProperties getEntityProviderReadProperties() {
        return entityProviderReadProperties;
    }

    public void setEntityProviderReadProperties(EntityProviderReadProperties entityProviderReadProperties) {
        this.entityProviderReadProperties = entityProviderReadProperties;
    }

    public EntityProviderWriteProperties getEntityProviderWriteProperties() {
        return entityProviderWriteProperties;
    }

    public void setEntityProviderWriteProperties(EntityProviderWriteProperties entityProviderWriteProperties) {
        this.entityProviderWriteProperties = entityProviderWriteProperties;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getSocketTimeout() {
        return socketTimeout;
    }

    public void setSocketTimeout(int socketTimeout) {
        this.socketTimeout = socketTimeout;
    }

    public HttpHost getProxy() {
        return proxy;
    }

    public void setProxy(HttpHost proxy) {
        this.proxy = proxy;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public HttpAsyncClientBuilder getHttpAsyncClientBuilder() {
        return httpAsyncClientBuilder;
    }

    public void setHttpAsyncClientBuilder(HttpAsyncClientBuilder httpAsyncClientBuilder) {
        this.httpAsyncClientBuilder = httpAsyncClientBuilder;
    }

    public HttpClientBuilder getHttpClientBuilder() {
        return httpClientBuilder;
    }

    public void setHttpClientBuilder(HttpClientBuilder httpClientBuilder) {
        this.httpClientBuilder = httpClientBuilder;
    }

    public boolean isFilterAlreadySeen() {
        return filterAlreadySeen;
    }

    public void setFilterAlreadySeen(boolean filterAlreadySeen) {
        this.filterAlreadySeen = filterAlreadySeen;
    }

    public boolean isSplitResult() {
        return splitResult;
    }

    public void setSplitResult(boolean splitResult) {
        this.splitResult = splitResult;
    }

    @Override
    public int hashCode() {
        return new HashCodeBuilder().append(serviceUri).append(contentType)
                .append(httpHeaders).append(connectTimeout)
                .append(socketTimeout).append(proxy)
                .append(entityProviderReadProperties).append(entityProviderWriteProperties)
                .append(filterAlreadySeen).append(splitResult)
                .append(sslContextParameters).append(httpAsyncClientBuilder).append(httpClientBuilder).hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        if (obj instanceof Olingo2Configuration) {
            Olingo2Configuration other = (Olingo2Configuration) obj;
            return connectTimeout == other.connectTimeout && filterAlreadySeen == other.filterAlreadySeen
                    && splitResult == other.splitResult && socketTimeout == other.socketTimeout && serviceUri == null
                    ? other.serviceUri == null
                    : serviceUri.equals(other.serviceUri) && contentType == null
                            ? other.contentType == null
                    : contentType.equals(other.contentType) && httpHeaders == null
                            ? other.httpHeaders == null
                    : httpHeaders.equals(other.httpHeaders) && entityProviderReadProperties == null
                            ? other.entityProviderReadProperties == null
                    : entityProviderReadProperties.equals(other.entityProviderReadProperties) && proxy == null
                            ? other.proxy == null
                    : proxy.equals(other.proxy) && entityProviderWriteProperties == null
                            ? other.entityProviderWriteProperties == null
                    : entityProviderWriteProperties.equals(other.entityProviderWriteProperties)
                            && sslContextParameters == null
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
