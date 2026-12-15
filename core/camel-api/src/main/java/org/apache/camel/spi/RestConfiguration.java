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

import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Central configuration bean for the Camel REST DSL, shared by {@link RestConsumerFactory},
 * {@link RestProducerFactory}, and {@link RestApiConsumerFactory} implementations.
 * <p>
 * An instance of this class is held on {@link org.apache.camel.CamelContext} and controls every aspect of REST service
 * hosting and client invocation: the HTTP component to use (e.g. {@code platform-http}, {@code jetty},
 * {@code netty-http}, {@code servlet}), the server host and port, the binding mode ({@link RestBindingMode#off},
 * {@link RestBindingMode#json}, {@link RestBindingMode#xml}, or {@link RestBindingMode#json_xml}), CORS headers, JSON
 * and XML data-format class names, and additional {@code Map<String, Object>} property overrides for the component,
 * consumer, and producer tiers. The configuration is typically expressed via the {@code restConfiguration()} builder in
 * the Java DSL, or the {@code rest-configuration} element in XML and YAML DSLs.
 * <p>
 * See <a href="https://camel.apache.org/manual/rest-dsl.html">Rest DSL</a> in the Camel user manual.
 *
 * @see RestConsumerFactory
 * @see RestProducerFactory
 * @see RestRegistry
 */
public class RestConfiguration {

    public static final String CORS_ACCESS_CONTROL_ALLOW_ORIGIN = "*";
    public static final String CORS_ACCESS_CONTROL_ALLOW_METHODS
            = "GET, HEAD, POST, PUT, DELETE, TRACE, OPTIONS, CONNECT, PATCH";
    public static final String CORS_ACCESS_CONTROL_MAX_AGE = "3600";
    public static final String CORS_ACCESS_CONTROL_ALLOW_HEADERS
            = "Origin, Accept, X-Requested-With, Content-Type, Access-Control-Request-Method, Access-Control-Request-Headers";

    public static final String DEFAULT_REST_CONFIGURATION_ID = "rest-configuration";

    public enum RestBindingMode {
        auto,
        off,
        json,
        xml,
        json_xml
    }

    public enum RestHostNameResolver {
        allLocalIp,
        localIp,
        localHostName,
        none;
    }

    @Metadata(description = "The Camel component that hosts the REST services (the REST consumer), such as platform-http,"
                            + " netty-http, jetty, servlet or undertow. When not set, Camel looks up a component that supports"
                            + " the Rest DSL in the registry or on the classpath.")
    private @Nullable String component;

    @Metadata(description = "The name of the module that serves the API documentation at apiContextPath, such as openapi"
                            + " (the default, from camel-openapi-java).")
    private @Nullable String apiComponent;

    @Metadata(description = "The Camel component the REST producer uses to call REST services, such as http, vertx-http,"
                            + " undertow or netty-http. When not set, Camel looks up a component that supports REST producers"
                            + " in the registry or on the classpath.")
    private @Nullable String producerComponent;

    @Metadata(description = "Sets the location of the api document (OpenAPI) the REST producer will use to validate the REST"
                            + " uri and query parameters are valid according to the api document. This requires adding"
                            + " camel-openapi-java to the classpath, and any misconfiguration will let Camel fail on startup"
                            + " and report the error(s). The location of the api document is loaded from classpath by default,"
                            + " but you can use file: or http: to refer to resources to load from file or http url.")
    private @Nullable String producerApiDoc;

    @Metadata(description = "The scheme of the REST services, usually http or https. The default is http.")
    private @Nullable String scheme;

    @Metadata(description = "The hostname to use for exposing the REST services. When not set, it is computed by"
                            + " hostNameResolver. Components that serve the REST services on a shared HTTP server, such as"
                            + " platform-http and servlet, do not use it.")
    private @Nullable String host;

    @Metadata(description = "Whether to use X-Forward headers to set host etc. for OpenApi. This may be needed in special"
                            + " cases involving reverse-proxy and networking going from HTTP to HTTPS etc. Then the proxy can"
                            + " send X-Forward headers (X-Forwarded-Proto) that influences the host names in the OpenAPI"
                            + " schema that camel-openapi-java generates from Rest DSL routes.")
    private boolean useXForwardHeaders;

    @Metadata(description = "The hostname to show in the API documentation, instead of the hostname Camel computes.")
    private @Nullable String apiHost;

    @Metadata(description = "The port number to use for exposing the REST services, with components that run their own HTTP"
                            + " server, such as jetty, netty-http and undertow. Components that serve the REST services on a"
                            + " shared HTTP server, such as platform-http (camel.server.port) and servlet, do not use it.")
    private int port;

    @Metadata(description = "Sets a leading context-path the REST services will be using. This can be used when using"
                            + " components such as camel-servlet where the deployed web application is deployed using a"
                            + " context-path. Or for components such as camel-jetty or camel-netty-http that includes a HTTP"
                            + " server.")
    private @Nullable String contextPath;

    @Metadata(description = "The path, such as /api-doc, where the REST DSL serves the API documentation of the REST"
                            + " services, as an OpenAPI document. The API documentation is only served when this option is"
                            + " set. This requires camel-openapi-java on the classpath. The document is JSON by default, or"
                            + " YAML when the request path ends with .yaml. The path is relative to contextPath, when that"
                            + " option is set.")
    private @Nullable String apiContextPath;

    @Metadata(description = "Sets the route id to use for the route that services the REST API. The route will by default"
                            + " use an auto assigned route id.")
    private @Nullable String apiContextRouteId;

    @Metadata(description = "Whether vendor extension is enabled in the Rest APIs. If enabled then Camel will include"
                            + " additional information as vendor extension (eg keys starting with x-) such as route ids, class"
                            + " names etc. Not all 3rd party API gateways and tools supports vendor-extensions when importing"
                            + " your API docs.")
    private boolean apiVendorExtension;

    @Metadata(description = "How to compute the hostname of the REST services when host is not set: allLocalIp (0.0.0.0, all"
                            + " local IP addresses; the default), localIp (the IP address of this host), localHostName (the"
                            + " name of this host) or none.")
    private RestHostNameResolver hostNameResolver = RestHostNameResolver.allLocalIp;

    @Metadata(description = "The binding mode for automatic marshalling and unmarshalling of request and response bodies:"
                            + " off (default) disables binding, auto detects JSON or XML from the Content-Type header, json"
                            + " binds JSON only, xml binds XML only, and json_xml supports both JSON and XML.")
    private RestBindingMode bindingMode = RestBindingMode.off;

    @Metadata(description = "Packages, separated by comma, to scan for the POJO classes that the binding of contract-first"
                            + " REST services (the rest-openapi component) maps the request and response bodies to, by the"
                            + " schema name. Used when the rest-openapi component has no bindingPackageScan of its own.")
    private @Nullable String bindingPackageScan;

    @Metadata(description = "Whether to skip the binding of the response body when the message has an HTTP response code"
                            + " (the CamelHttpResponseCode header) of 300 or higher, and send the body as it is. This option"
                            + " is default true.")
    private boolean skipBindingOnErrorCode = true;

    @Metadata(description = "Whether to enable validation of the client request to check: 1) Content-Type header matches"
                            + " what the Rest DSL consumes; returns HTTP Status 415 if validation error. 2) Accept header"
                            + " matches what the Rest DSL produces; returns HTTP Status 406 if validation error. 3) Missing"
                            + " required data (query parameters, HTTP headers, body); returns HTTP Status 400 if validation"
                            + " error. 4) Parsing error of the message body (JSon, XML or Auto binding mode must be enabled);"
                            + " returns HTTP Status 400 if validation error.")
    private boolean clientRequestValidation;

    @Metadata(description = "Whether to check the response Camel returns to the client: 1) the status code and Content-Type"
                            + " match the response messages of the Rest DSL. 2) the headers of the Rest DSL response message"
                            + " are present. 3) a JSON body is valid JSON. Returns HTTP status 500 when a check fails.")
    private boolean clientResponseValidation;

    @Metadata(description = "Inline routes in rest-dsl which are linked using direct endpoints. Each service in Rest DSL is"
                            + " an individual route, meaning that you would have at least two routes per service (rest-dsl,"
                            + " and the route linked from rest-dsl). By inlining (default) allows Camel to optimize and inline"
                            + " this as a single route, however this requires to use direct endpoints, which must be unique"
                            + " per service. If a route is not using direct endpoint then the rest-dsl is not inlined, and"
                            + " will become an individual route. This option is default true.")
    private boolean inlineRoutes = true;

    @Metadata(description = "Whether to add the CORS headers (Access-Control-Allow-*) to the responses of the REST services,"
                            + " with the values of corsHeaders. This option is default false.")
    private boolean enableCORS;

    @Metadata(description = "Whether to return HTTP 204 with an empty body when a response contains an empty JSON object or"
                            + " XML root object. The default value is false.")
    private boolean enableNoContentResponse;

    @Metadata(description = "The name of the JSON data format the binding uses, such as jackson (the default), jsonb,"
                            + " fastjson or gson. Important: This option is only for setting the name of a data format, not to"
                            + " refer to an existing data format instance.")
    private @Nullable String jsonDataFormat;

    @Metadata(description = "The name of the XML data format the binding uses, such as jaxb (the default) or jacksonXml."
                            + " Important: This option is only for setting the name of a data format, not to refer to an"
                            + " existing data format instance.")
    private @Nullable String xmlDataFormat;

    @Metadata(description = "Additional options to set on the Camel component of the REST services, by option name.")
    private @Nullable Map<String, Object> componentProperties;

    @Metadata(description = "Additional options to set on the endpoints of the REST services, by option name.")
    private @Nullable Map<String, Object> endpointProperties;

    @Metadata(description = "Additional options to set on the consumers of the REST services, by option name.")
    private @Nullable Map<String, Object> consumerProperties;

    @Metadata(description = "Additional options to set on the data formats of the binding, by option name, such as"
                            + " prettyPrint=true. Prefix a key with json.in., json.out., xml.in. or xml.out. to set it only on"
                            + " the data format of the incoming or outgoing JSON or XML body.")
    private @Nullable Map<String, Object> dataFormatProperties;

    @Metadata(description = "Additional options of the API documentation (camel-openapi-java), such as api.title,"
                            + " api.version and api.description.")
    private @Nullable Map<String, Object> apiProperties;

    @Metadata(description = "The CORS headers to send when enableCORS is set, by header name: Access-Control-Allow-Origin,"
                            + " Access-Control-Allow-Methods, Access-Control-Allow-Headers, Access-Control-Max-Age and"
                            + " Access-Control-Allow-Credentials. A header that is not set gets its default value, and"
                            + " Access-Control-Allow-Credentials is only sent when set.")
    private @Nullable Map<String, String> corsHeaders;

    @Metadata(description = "The validation levels of camel-openapi-validator for the client request and response"
                            + " validation: the key is a validation message key, such as validation.request.body.missing, or"
                            + " defaultLevel, and the value is ERROR, WARN, INFO or IGNORE.")
    private @Nullable Map<String, String> validationLevels;

    /**
     * Gets the name of the Camel component to use as the REST consumer
     *
     * @return the component name, or <code>null</code> to let Camel search the {@link Registry} to find suitable
     *         implementation
     */
    public @Nullable String getComponent() {
        return component;
    }

    /**
     * The Camel component that hosts the REST services (the REST consumer), such as platform-http, netty-http, jetty,
     * servlet or undertow. When not set, Camel looks up a component that supports the Rest DSL in the registry or on
     * the classpath.
     *
     * @param componentName the name of the component (such as platform-http, netty-http, jetty, servlet, undertow,
     *                      etc.)
     */
    public void setComponent(String componentName) {
        this.component = Objects.requireNonNull(componentName, "componentName");
    }

    /**
     * Gets the name of the module that serves the API documentation (such as openapi).
     *
     * @return the component name
     */
    public @Nullable String getApiComponent() {
        return apiComponent;
    }

    /**
     * The name of the module that serves the API documentation at apiContextPath, such as openapi (the default, from
     * camel-openapi-java).
     *
     * @param apiComponent the name of the module (such as openapi)
     */
    public void setApiComponent(String apiComponent) {
        this.apiComponent = Objects.requireNonNull(apiComponent, "apiComponent");
    }

    /**
     * Gets the name of the Camel component to use as the REST producer
     *
     * @return the component name, or <code>null</code> to let Camel search the {@link Registry} to find suitable
     *         implementation
     */
    public @Nullable String getProducerComponent() {
        return producerComponent;
    }

    /**
     * The Camel component the REST producer uses to call REST services, such as http, vertx-http, undertow or
     * netty-http. When not set, Camel looks up a component that supports REST producers in the registry or on the
     * classpath.
     *
     * @param componentName the name of the component (such as http, netty-http, undertow, etc.)
     */
    public void setProducerComponent(String componentName) {
        this.producerComponent = Objects.requireNonNull(componentName, "componentName");
    }

    /**
     * Gets the location of the api document (OpenAPI) the REST producer will use to validate the REST uri and query
     * parameters are valid according to the api document.
     */
    public @Nullable String getProducerApiDoc() {
        return producerApiDoc;
    }

    /**
     * Sets the location of the api document (OpenAPI) the REST producer will use to validate the REST uri and query
     * parameters are valid according to the api document. This requires adding camel-openapi-java to the classpath, and
     * any misconfiguration will let Camel fail on startup and report the error(s). The location of the api document is
     * loaded from classpath by default, but you can use file: or http: to refer to resources to load from file or http
     * url.
     */
    public void setProducerApiDoc(String producerApiDoc) {
        this.producerApiDoc = Objects.requireNonNull(producerApiDoc, "producerApiDoc");
    }

    /**
     * Gets the hostname to use by the REST consumer
     *
     * @return the hostname, or <code>null</code> to use default hostname
     */
    public @Nullable String getHost() {
        return host;
    }

    /**
     * The hostname to use for exposing the REST services. When not set, it is computed by hostNameResolver. Components
     * that serve the REST services on a shared HTTP server, such as platform-http and servlet, do not use it.
     *
     * @param host the hostname
     */
    public void setHost(String host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Whether to use X-Forward headers to set host etc. for OpenApi.
     *
     * This may be needed in special cases involving reverse-proxy and networking going from HTTP to HTTPS etc. Then the
     * proxy can send X-Forward headers (X-Forwarded-Proto) that influences the host names in the OpenAPI schema that
     * camel-openapi-java generates from Rest DSL routes.
     */
    public boolean isUseXForwardHeaders() {
        return useXForwardHeaders;
    }

    /**
     * Whether to use X-Forward headers to set host etc. for OpenApi. This may be needed in special cases involving
     * reverse-proxy and networking going from HTTP to HTTPS etc. Then the proxy can send X-Forward headers
     * (X-Forwarded-Proto) that influences the host names in the OpenAPI schema that camel-openapi-java generates from
     * Rest DSL routes.
     */
    public void setUseXForwardHeaders(boolean useXForwardHeaders) {
        this.useXForwardHeaders = useXForwardHeaders;
    }

    /**
     * Gets the hostname to use for the API documentation (such as openapi).
     *
     * @return the API host, or <code>null</code> to use the default host
     */
    public @Nullable String getApiHost() {
        return apiHost;
    }

    /**
     * The hostname to show in the API documentation, instead of the hostname Camel computes.
     */
    public void setApiHost(String apiHost) {
        this.apiHost = Objects.requireNonNull(apiHost, "apiHost");
    }

    /**
     * Gets the scheme to use by the REST consumer
     *
     * @return the scheme, or <code>null</code> to use default scheme
     */
    public @Nullable String getScheme() {
        return scheme;
    }

    /**
     * The scheme of the REST services, usually http or https. The default is http.
     *
     * @param scheme the scheme
     */
    public void setScheme(String scheme) {
        this.scheme = Objects.requireNonNull(scheme, "scheme");
    }

    /**
     * Gets the port to use by the REST consumer
     *
     * @return the port, or <code>0</code> or <code>-1</code> to use default port
     */
    public int getPort() {
        return port;
    }

    /**
     * The port number to use for exposing the REST services, with components that run their own HTTP server, such as
     * jetty, netty-http and undertow. Components that serve the REST services on a shared HTTP server, such as
     * platform-http (camel.server.port) and servlet, do not use it.
     *
     * @param port the port number
     */
    public void setPort(int port) {
        this.port = port;
    }

    /**
     * Gets the configured context-path
     *
     * @return the context path, or <code>null</code> if none configured.
     */
    public @Nullable String getContextPath() {
        return contextPath;
    }

    /**
     * Sets a leading context-path the REST services will be using. This can be used when using components such as
     * camel-servlet where the deployed web application is deployed using a context-path. Or for components such as
     * camel-jetty or camel-netty-http that includes a HTTP server.
     *
     * @param contextPath the context path
     */
    public void setContextPath(String contextPath) {
        this.contextPath = Objects.requireNonNull(contextPath, "contextPath");
    }

    /**
     * Gets the path where the REST DSL serves the API documentation of the REST services, as an OpenAPI document.
     *
     * @return the API context path, or <code>null</code> if none configured.
     */
    public @Nullable String getApiContextPath() {
        return apiContextPath;
    }

    /**
     * The path, such as /api-doc, where the REST DSL serves the API documentation of the REST services, as an OpenAPI
     * document. The API documentation is only served when this option is set. This requires camel-openapi-java on the
     * classpath. The document is JSON by default, or YAML when the request path ends with .yaml. The path is relative
     * to contextPath, when that option is set.
     *
     * @param contextPath the API context path
     */
    public void setApiContextPath(String contextPath) {
        this.apiContextPath = Objects.requireNonNull(contextPath, "contextPath");
    }

    /**
     * Gets the route id used for the route that services the REST API.
     *
     * @return the route id, or <code>null</code> if using an auto-assigned id
     */
    public @Nullable String getApiContextRouteId() {
        return apiContextRouteId;
    }

    /**
     * Sets the route id to use for the route that services the REST API. The route will by default use an auto assigned
     * route id.
     *
     * @param apiContextRouteId the route id
     */
    public void setApiContextRouteId(String apiContextRouteId) {
        this.apiContextRouteId = Objects.requireNonNull(apiContextRouteId, "apiContextRouteId");
    }

    /**
     * Whether vendor extension is enabled in the REST APIs.
     *
     * @return true if vendor extensions are included in the API docs
     */
    public boolean isApiVendorExtension() {
        return apiVendorExtension;
    }

    /**
     * Whether vendor extension is enabled in the Rest APIs. If enabled then Camel will include additional information
     * as vendor extension (eg keys starting with x-) such as route ids, class names etc. Not all 3rd party API gateways
     * and tools supports vendor-extensions when importing your API docs.
     */
    public void setApiVendorExtension(boolean apiVendorExtension) {
        this.apiVendorExtension = apiVendorExtension;
    }

    /**
     * Gets the resolver to use for resolving hostname
     *
     * @return the resolver
     */
    public RestHostNameResolver getHostNameResolver() {
        return hostNameResolver;
    }

    /**
     * How to compute the hostname of the REST services when host is not set: allLocalIp (0.0.0.0, all local IP
     * addresses; the default), localIp (the IP address of this host), localHostName (the name of this host) or none.
     *
     * @param hostNameResolver the resolver
     */
    public void setHostNameResolver(RestHostNameResolver hostNameResolver) {
        this.hostNameResolver = Objects.requireNonNull(hostNameResolver, "hostNameResolver");
    }

    /**
     * How to compute the hostname of the REST services when host is not set: allLocalIp (0.0.0.0, all local IP
     * addresses; the default), localIp (the IP address of this host), localHostName (the name of this host) or none.
     *
     * @param hostNameResolver the resolver
     */
    public void setHostNameResolver(String hostNameResolver) {
        Objects.requireNonNull(hostNameResolver, "hostNameResolver");
        this.hostNameResolver = RestHostNameResolver.valueOf(hostNameResolver);
    }

    /**
     * Gets the binding mode used by the REST consumer
     *
     * @return the binding mode
     */
    public RestBindingMode getBindingMode() {
        return bindingMode;
    }

    /**
     * The binding mode for automatic marshalling and unmarshalling of request and response bodies: off (default)
     * disables binding, auto detects JSON or XML from the Content-Type header, json binds JSON only, xml binds XML
     * only, and json_xml supports both JSON and XML.
     *
     * @param bindingMode the binding mode
     */
    public void setBindingMode(RestBindingMode bindingMode) {
        this.bindingMode = Objects.requireNonNull(bindingMode, "bindingMode");
    }

    /**
     * The binding mode for automatic marshalling and unmarshalling of request and response bodies: off (default)
     * disables binding, auto detects JSON or XML from the Content-Type header, json binds JSON only, xml binds XML
     * only, and json_xml supports both JSON and XML.
     *
     * @param bindingMode the binding mode
     */
    public void setBindingMode(String bindingMode) {
        Objects.requireNonNull(bindingMode, "bindingMode");
        this.bindingMode = RestBindingMode.valueOf(bindingMode);
    }

    /**
     * Gets the package name used as base for classpath scanning of POJO classes when binding mode is enabled.
     *
     * @return the package name, or <code>null</code> if not configured
     */
    public @Nullable String getBindingPackageScan() {
        return bindingPackageScan;
    }

    /**
     * Packages, separated by comma, to scan for the POJO classes that the binding of contract-first REST services (the
     * rest-openapi component) maps the request and response bodies to, by the schema name. Used when the rest-openapi
     * component has no bindingPackageScan of its own.
     */
    public void setBindingPackageScan(String bindingPackageScan) {
        this.bindingPackageScan = Objects.requireNonNull(bindingPackageScan, "bindingPackageScan");
    }

    /**
     * Whether to skip binding output if there is a custom HTTP error code, and instead use the response body as-is.
     * <p>
     * This option is default <code>true</code>.
     *
     * @return whether to skip binding on error code
     */
    public boolean isSkipBindingOnErrorCode() {
        return skipBindingOnErrorCode;
    }

    /**
     * Whether to skip the binding of the response body when the message has an HTTP response code (the
     * CamelHttpResponseCode header) of 300 or higher, and send the body as it is. This option is default true.
     *
     * @param skipBindingOnErrorCode whether to skip binding on error code
     */
    public void setSkipBindingOnErrorCode(boolean skipBindingOnErrorCode) {
        this.skipBindingOnErrorCode = skipBindingOnErrorCode;
    }

    /**
     * Whether client request validation is enabled.
     *
     * @return true if client request validation is enabled
     */
    public boolean isClientRequestValidation() {
        return clientRequestValidation;
    }

    /**
     * Whether to enable validation of the client request to check: 1) Content-Type header matches what the Rest DSL
     * consumes; returns HTTP Status 415 if validation error. 2) Accept header matches what the Rest DSL produces;
     * returns HTTP Status 406 if validation error. 3) Missing required data (query parameters, HTTP headers, body);
     * returns HTTP Status 400 if validation error. 4) Parsing error of the message body (JSon, XML or Auto binding mode
     * must be enabled); returns HTTP Status 400 if validation error.
     */
    public void setClientRequestValidation(boolean clientRequestValidation) {
        this.clientRequestValidation = clientRequestValidation;
    }

    /**
     * Whether client response validation is enabled.
     *
     * @return true if client response validation is enabled
     */
    public boolean isClientResponseValidation() {
        return clientResponseValidation;
    }

    /**
     * Whether to check the response Camel returns to the client: 1) the status code and Content-Type match the response
     * messages of the Rest DSL. 2) the headers of the Rest DSL response message are present. 3) a JSON body is valid
     * JSON. Returns HTTP status 500 when a check fails.
     */
    public void setClientResponseValidation(boolean clientResponseValidation) {
        this.clientResponseValidation = clientResponseValidation;
    }

    /**
     * To specify whether to enable CORS which means Camel will automatically include CORS in the HTTP headers in the
     * response.
     * <p>
     * This option is default <code>false</code>
     *
     * @return whether CORS is enabled or not
     */
    public boolean isEnableCORS() {
        return enableCORS;
    }

    /**
     * Whether to add the CORS headers (Access-Control-Allow-*) to the responses of the REST services, with the values
     * of corsHeaders. This option is default false.
     *
     * @param enableCORS <code>true</code> to enable CORS
     */
    public void setEnableCORS(boolean enableCORS) {
        this.enableCORS = enableCORS;
    }

    /**
     * Whether HTTP 204 No Content responses are enabled for empty JSON or XML responses.
     *
     * @return true if HTTP 204 responses are enabled
     */
    public boolean isEnableNoContentResponse() {
        return enableNoContentResponse;
    }

    /**
     * Whether to return HTTP 204 with an empty body when a response contains an empty JSON object or XML root object.
     * The default value is false.
     *
     * @param enableNoContentResponse <code>true</code> to enable HTTP 204 response codes
     */
    public void setEnableNoContentResponse(boolean enableNoContentResponse) {
        this.enableNoContentResponse = enableNoContentResponse;
    }

    /**
     * Whether routes in rest-dsl linked via direct endpoints are inlined as a single route.
     *
     * @return true if rest-dsl routes are inlined
     */
    public boolean isInlineRoutes() {
        return inlineRoutes;
    }

    /**
     * Inline routes in rest-dsl which are linked using direct endpoints. Each service in Rest DSL is an individual
     * route, meaning that you would have at least two routes per service (rest-dsl, and the route linked from
     * rest-dsl). By inlining (default) allows Camel to optimize and inline this as a single route, however this
     * requires to use direct endpoints, which must be unique per service. If a route is not using direct endpoint then
     * the rest-dsl is not inlined, and will become an individual route. This option is default true.
     */
    public void setInlineRoutes(boolean inlineRoutes) {
        this.inlineRoutes = inlineRoutes;
    }

    /**
     * Gets the name of the json data format.
     * <p>
     * <b>Important:</b> This option is only for setting a custom name of the data format, not to refer to an existing
     * data format instance.
     *
     * @return the name, or <code>null</code> to use default
     */
    public @Nullable String getJsonDataFormat() {
        return jsonDataFormat;
    }

    /**
     * The name of the JSON data format the binding uses, such as jackson (the default), jsonb, fastjson or gson.
     * Important: This option is only for setting the name of a data format, not to refer to an existing data format
     * instance.
     *
     * @param name name of the data format
     */
    public void setJsonDataFormat(String name) {
        this.jsonDataFormat = Objects.requireNonNull(name, "name");
    }

    /**
     * Gets the name of the xml data format.
     * <p>
     * <b>Important:</b> This option is only for setting a custom name of the data format, not to refer to an existing
     * data format instance.
     *
     * @return the name, or <code>null</code> to use default
     */
    public @Nullable String getXmlDataFormat() {
        return xmlDataFormat;
    }

    /**
     * The name of the XML data format the binding uses, such as jaxb (the default) or jacksonXml. Important: This
     * option is only for setting the name of a data format, not to refer to an existing data format instance.
     *
     * @param name name of the data format
     */
    public void setXmlDataFormat(String name) {
        this.xmlDataFormat = Objects.requireNonNull(name, "name");
    }

    /**
     * Gets additional options on component level
     *
     * @return additional options
     */
    public @Nullable Map<String, Object> getComponentProperties() {
        return componentProperties;
    }

    /**
     * Additional options to set on the Camel component of the REST services, by option name.
     *
     * @param componentProperties the options
     */
    public void setComponentProperties(Map<String, Object> componentProperties) {
        this.componentProperties = Objects.requireNonNull(componentProperties, "componentProperties");
    }

    /**
     * Gets additional options on endpoint level
     *
     * @return additional options
     */
    public @Nullable Map<String, Object> getEndpointProperties() {
        return endpointProperties;
    }

    /**
     * Additional options to set on the endpoints of the REST services, by option name.
     *
     * @param endpointProperties the options
     */
    public void setEndpointProperties(Map<String, Object> endpointProperties) {
        this.endpointProperties = Objects.requireNonNull(endpointProperties, "endpointProperties");
    }

    /**
     * Gets additional options on consumer level
     *
     * @return additional options
     */
    public @Nullable Map<String, Object> getConsumerProperties() {
        return consumerProperties;
    }

    /**
     * Additional options to set on the consumers of the REST services, by option name.
     *
     * @param consumerProperties the options
     */
    public void setConsumerProperties(Map<String, Object> consumerProperties) {
        this.consumerProperties = Objects.requireNonNull(consumerProperties, "consumerProperties");
    }

    /**
     * Gets additional options on data format level
     *
     * @return additional options
     */
    public @Nullable Map<String, Object> getDataFormatProperties() {
        return dataFormatProperties;
    }

    /**
     * Additional options to set on the data formats of the binding, by option name, such as prettyPrint=true. Prefix a
     * key with json.in., json.out., xml.in. or xml.out. to set it only on the data format of the incoming or outgoing
     * JSON or XML body.
     *
     * @param dataFormatProperties the options
     */
    public void setDataFormatProperties(Map<String, Object> dataFormatProperties) {
        this.dataFormatProperties = Objects.requireNonNull(dataFormatProperties, "dataFormatProperties");
    }

    /**
     * Gets additional options on API level.
     *
     * @return additional options
     */
    public @Nullable Map<String, Object> getApiProperties() {
        return apiProperties;
    }

    /**
     * Additional options of the API documentation (camel-openapi-java), such as api.title, api.version and
     * api.description.
     *
     * @param apiProperties the options
     */
    public void setApiProperties(Map<String, Object> apiProperties) {
        this.apiProperties = Objects.requireNonNull(apiProperties, "apiProperties");
    }

    /**
     * Gets the CORS headers to use if CORS has been enabled.
     *
     * @return the CORS headers
     */
    public @Nullable Map<String, String> getCorsHeaders() {
        return corsHeaders;
    }

    /**
     * The CORS headers to send when enableCORS is set, by header name: Access-Control-Allow-Origin,
     * Access-Control-Allow-Methods, Access-Control-Allow-Headers, Access-Control-Max-Age and
     * Access-Control-Allow-Credentials. A header that is not set gets its default value, and
     * Access-Control-Allow-Credentials is only sent when set.
     *
     * @param corsHeaders the CORS headers
     */
    public void setCorsHeaders(Map<String, String> corsHeaders) {
        this.corsHeaders = Objects.requireNonNull(corsHeaders, "corsHeaders");
    }

    /**
     * Gets the client request validation levels when using camel-openapi-validator.
     *
     * @return the validation levels
     */
    public @Nullable Map<String, String> getValidationLevels() {
        return validationLevels;
    }

    /**
     * The validation levels of camel-openapi-validator for the client request and response validation: the key is a
     * validation message key, such as validation.request.body.missing, or defaultLevel, and the value is ERROR, WARN,
     * INFO or IGNORE.
     */
    public void setValidationLevels(@Nullable Map<String, String> validationLevels) {
        this.validationLevels = validationLevels;
    }
}
