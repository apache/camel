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
package org.apache.camel.main;

import java.util.HashMap;

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.RestConfiguration;

/**
 * Global configuration for Rest DSL.
 */
@Configurer(extended = true)
public class RestConfigurationProperties extends RestConfiguration implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    public RestConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
        setComponentProperties(null);
        setEndpointProperties(null);
        setConsumerProperties(null);
        setDataFormatProperties(null);
        setApiProperties(null);
        setCorsHeaders(null);
        setValidationLevels(null);
        setClientError(null);
    }

    // getter and setters
    // --------------------------------------------------------------

    // these are inherited from the parent class

    // fluent builders
    // --------------------------------------------------------------

    /**
     * The Camel component that hosts the REST services (the REST consumer), such as platform-http, netty-http, jetty,
     * servlet or undertow. When not set, Camel looks up a component that supports the Rest DSL in the registry or on
     * the classpath.
     */
    public RestConfigurationProperties withComponent(String component) {
        setComponent(component);
        return this;
    }

    /**
     * The name of the module that serves the API documentation at apiContextPath, such as openapi (the default, from
     * camel-openapi-java).
     */
    public RestConfigurationProperties withApiComponent(String apiComponent) {
        setApiComponent(apiComponent);
        return this;
    }

    /**
     * The Camel component the REST producer uses to call REST services, such as http, vertx-http, undertow or
     * netty-http. When not set, Camel looks up a component that supports REST producers in the registry or on the
     * classpath.
     */
    public RestConfigurationProperties withProducerComponent(String producerComponent) {
        setProducerComponent(producerComponent);
        return this;
    }

    /**
     * The scheme of the REST services, usually http or https. The default is http.
     */
    public RestConfigurationProperties withScheme(String scheme) {
        setScheme(scheme);
        return this;
    }

    /**
     * The hostname to use for exposing the REST service.
     */
    public RestConfigurationProperties withHost(String host) {
        setHost(host);
        return this;
    }

    /**
     * The hostname to show in the API documentation, instead of the hostname Camel computes.
     */
    public RestConfigurationProperties withApiHost(String apiHost) {
        setApiHost(apiHost);
        return this;
    }

    /**
     * Whether to use X-Forward headers to set host etc. for OpenApi.
     *
     * This may be needed in special cases involving reverse-proxy and networking going from HTTP to HTTPS etc. Then the
     * proxy can send X-Forward headers (X-Forwarded-Proto) that influences the host names in the OpenAPI schema that
     * camel-openapi-java generates from Rest DSL routes.
     */
    public RestConfigurationProperties withUseXForwardHeaders(boolean useXForwardHeaders) {
        setUseXForwardHeaders(useXForwardHeaders);
        return this;
    }

    /**
     * The port number to use for exposing the REST services, with components that run their own HTTP server, such as
     * jetty, netty-http and undertow. Components that serve the REST services on a shared HTTP server, such as
     * platform-http (camel.server.port) and servlet, do not use it.
     */
    public RestConfigurationProperties withPort(int port) {
        setPort(port);
        return this;
    }

    /**
     * Sets the location of the api document (swagger api) the REST producer will use to validate the REST uri and query
     * parameters are valid according to the api document. This requires adding camel-openapi-java to the classpath, and
     * any misconfiguration will let Camel fail on startup and report the error(s).
     * <p>
     * The location of the api document is loaded from classpath by default, but you can use <code>file:</code> or
     * <code>http:</code> to refer to resources to load from file or http url.
     */
    public RestConfigurationProperties withProducerApiDoc(String producerApiDoc) {
        setProducerApiDoc(producerApiDoc);
        return this;
    }

    /**
     * Sets a leading context-path the REST services will be using.
     * <p>
     * This can be used when using components such as <code>camel-servlet</code> where the deployed web application is
     * deployed using a context-path. Or for components such as <code>camel-jetty</code> or
     * <code>camel-netty-http</code> that include an HTTP server.
     */
    public RestConfigurationProperties withContextPath(String contextPath) {
        setContextPath(contextPath);
        return this;
    }

    /**
     * The path, such as <code>/api-doc</code>, where the REST DSL serves the API documentation of the REST services, as
     * an OpenAPI document.
     * <p>
     * The API documentation is only served when this option is set. This requires <code>camel-openapi-java</code> on
     * the classpath. The document is JSON by default, or YAML when the request path ends with <code>.yaml</code>. The
     * path is relative to contextPath, when that option is set.
     */
    public RestConfigurationProperties withApiContextPath(String apiContextPath) {
        setApiContextPath(apiContextPath);
        return this;
    }

    /**
     * Sets the route id to use for the route that services the REST API.
     * <p>
     * The route will by default use an auto assigned route id.
     */
    public RestConfigurationProperties withApiContextRouteId(String apiContextRouteId) {
        setApiContextRouteId(apiContextRouteId);
        return this;
    }

    /**
     * Whether vendor extension is enabled in the Rest APIs. If enabled then Camel will include additional information
     * as vendor extension (eg keys starting with x-) such as route ids, class names etc. Not all 3rd party API gateways
     * and tools supports vendor-extensions when importing your API docs.
     */
    public RestConfigurationProperties withApiVendorExtension(boolean apiVendorExtension) {
        setApiVendorExtension(apiVendorExtension);
        return this;
    }

    /**
     * How to compute the hostname of the REST services when host is not set: allLocalIp (0.0.0.0, all local IP
     * addresses; the default), localIp (the IP address of this host), localHostName (the name of this host) or none.
     */
    public RestConfigurationProperties withHostNameResolver(String hostNameResolver) {
        setHostNameResolver(hostNameResolver);
        return this;
    }

    /**
     * The binding mode for automatic marshalling and unmarshalling of request and response bodies: off (default)
     * disables binding, auto detects JSON or XML from the Content-Type header, json binds JSON only, xml binds XML
     * only, and json_xml supports both JSON and XML.
     */
    public RestConfigurationProperties withBindingMode(String bindingMode) {
        setBindingMode(bindingMode);
        return this;
    }

    /**
     * Packages, separated by comma, to scan for the POJO classes that the binding of contract-first REST services (the
     * rest-openapi component) maps the request and response bodies to, by the schema name. Used when the rest-openapi
     * component has no bindingPackageScan of its own.
     */
    public RestConfigurationProperties withBindingPackageScan(String bindingPackageScan) {
        setBindingPackageScan(bindingPackageScan);
        return this;
    }

    /**
     * Whether to skip the binding of the response body when the message has an HTTP response code (the
     * CamelHttpResponseCode header) of 300 or higher, and send the body as it is. This option is default true.
     */
    public RestConfigurationProperties withSkipBindingOnErrorCode(boolean skipBindingOnErrorCode) {
        setSkipBindingOnErrorCode(skipBindingOnErrorCode);
        return this;
    }

    /**
     * Whether to enable validation of the client request to check:
     *
     * 1) Content-Type header matches what the Rest DSL consumes; returns HTTP Status 415 if validation error. 2) Accept
     * header matches what the Rest DSL produces; returns HTTP Status 406 if validation error. 3) Missing required data
     * (query parameters, HTTP headers, body); returns HTTP Status 400 if validation error. 4) Parsing error of the
     * message body (JSon, XML or Auto binding mode must be enabled); returns HTTP Status 400 if validation error.
     */
    public RestConfigurationProperties withClientRequestValidation(boolean clientRequestValidation) {
        setClientRequestValidation(clientRequestValidation);
        return this;
    }

    /**
     * Whether to check the response Camel returns to the client: 1) the status code and Content-Type match the response
     * messages of the Rest DSL. 2) the headers of the Rest DSL response message are present. 3) a JSON body is valid
     * JSON. Returns HTTP status 500 when a check fails.
     */
    public RestConfigurationProperties withClientResponseValidation(boolean clientResponseValidation) {
        setClientResponseValidation(clientResponseValidation);
        return this;
    }

    /**
     * Whether to add the CORS headers (Access-Control-Allow-*) to the responses of the REST services, with the values
     * of corsHeaders. This option is default false.
     */
    public RestConfigurationProperties withEnableCORS(boolean enableCORS) {
        setEnableCORS(enableCORS);
        return this;
    }

    /**
     * Inline routes in rest-dsl which are linked using direct endpoints.
     * <p>
     * Each service in Rest DSL is an individual route, meaning that you would have at least two routes per service
     * (rest-dsl, and the route linked from rest-dsl). By inlining (default) allows Camel to optimize and inline this as
     * a single route, however this requires to use direct endpoints, which must be unique per service. If a route is
     * not using direct endpoint then the rest-dsl is not inlined, and will become an individual route.
     * <p>
     * This option is default true.
     */
    public RestConfigurationProperties withInlineRoutes(boolean inlineRoutes) {
        setInlineRoutes(inlineRoutes);
        return this;
    }

    /**
     * The name of the JSON data format the binding uses, such as jackson (the default), jsonb, fastjson or gson.
     * Important: This option is only for setting the name of a data format, not to refer to an existing data format
     * instance.
     */
    public RestConfigurationProperties withJsonDataFormat(String jsonDataFormat) {
        setJsonDataFormat(jsonDataFormat);
        return this;
    }

    /**
     * The name of the XML data format the binding uses, such as jaxb (the default) or jacksonXml. Important: This
     * option is only for setting the name of a data format, not to refer to an existing data format instance.
     */
    public RestConfigurationProperties withXmlDataFormat(String xmlDataFormat) {
        setXmlDataFormat(xmlDataFormat);
        return this;
    }

    /**
     * Adds a component property
     */
    public RestConfigurationProperties withComponentProperty(String key, Object value) {
        if (getComponentProperties() == null) {
            setComponentProperties(new HashMap<>());
        }
        getComponentProperties().put(key, value);
        return this;
    }

    /**
     * Adds a endpoint property
     */
    public RestConfigurationProperties withEndpointProperty(String key, Object value) {
        if (getEndpointProperties() == null) {
            setEndpointProperties(new HashMap<>());
        }
        getEndpointProperties().put(key, value);
        return this;
    }

    /**
     * Adds a consumer property
     */
    public RestConfigurationProperties withConsumerProperty(String key, Object value) {
        if (getConsumerProperties() == null) {
            setConsumerProperties(new HashMap<>());
        }
        getConsumerProperties().put(key, value);
        return this;
    }

    /**
     * Adds a data format property
     */
    public RestConfigurationProperties withDataFormatProperty(String key, Object value) {
        if (getDataFormatProperties() == null) {
            setDataFormatProperties(new HashMap<>());
        }
        getDataFormatProperties().put(key, value);
        return this;
    }

    /**
     * Adds a api property
     */
    public RestConfigurationProperties withApiProperty(String key, Object value) {
        if (getApiProperties() == null) {
            setApiProperties(new HashMap<>());
        }
        getApiProperties().put(key, value);
        return this;
    }

    /**
     * Adds a CORS header property
     */
    public RestConfigurationProperties withCorsHeader(String key, String value) {
        if (getCorsHeaders() == null) {
            setCorsHeaders(new HashMap<>());
        }
        getCorsHeaders().put(key, value);
        return this;
    }

    /**
     * Adds a validation error property
     */
    public RestConfigurationProperties withValidationLevel(String key, String value) {
        if (getValidationLevels() == null) {
            setValidationLevels(new HashMap<>());
        }
        getValidationLevels().put(key, value);
        return this;
    }

    /**
     * The answer to the requests that Rest DSL refuses with the HTTP status code (400 to 499, or default), as a Simple
     * template
     */
    public RestConfigurationProperties withClientError(String status, String template) {
        if (getClientError() == null) {
            setClientError(new HashMap<>());
        }
        getClientError().put(status, template);
        return this;
    }

    /**
     * The Content-Type of the answers that are configured with clientError
     */
    public RestConfigurationProperties withClientErrorContentType(String clientErrorContentType) {
        setClientErrorContentType(clientErrorContentType);
        return this;
    }

}
