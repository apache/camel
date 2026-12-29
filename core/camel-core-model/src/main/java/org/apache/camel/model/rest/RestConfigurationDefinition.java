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
package org.apache.camel.model.rest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.CamelContext;
import org.apache.camel.NamedNode;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.ResourceAware;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.support.CamelContextHelper;

/**
 * To configure rest
 */
@Metadata(label = "rest",
          description = "Configures global settings for the REST DSL, such as host, port, context path, binding mode, and the underlying HTTP component to use")
@XmlRootElement(name = "restConfiguration")
@XmlAccessorType(XmlAccessType.FIELD)
public class RestConfigurationDefinition implements NamedNode, ResourceAware {

    /**
     * Global option on {@link CamelContext#getGlobalOptions()} that tooling can use to only have the rest configuration
     * in the model, and not configure the {@link CamelContext} with it: for example to transform the routes to another
     * DSL, where the value of a property placeholder is not known.
     */
    public static final String DISABLE_REST_CONFIGURATION = "DisableRestConfiguration";

    @XmlTransient
    private Resource resource;
    @XmlTransient
    private int lineNumber = -1;
    @XmlTransient
    private String location;

    @XmlAttribute
    @Metadata(description = "The Camel Rest component to use for the REST transport (consumer), such as platform-http, netty-http, jetty, servlet, undertow.",
              enums = "platform-http,servlet,jetty,undertow,netty-http,coap")
    private String component;
    @XmlAttribute
    @Metadata(description = "The name of the Camel component to use as the REST API (such as OpenApi).",
              label = "consumer,advanced", enums = "openapi,swagger")
    private String apiComponent;
    @XmlAttribute
    @Metadata(description = "Sets the name of the Camel component to use as the REST producer.",
              label = "producer,advanced", enums = "vertx-http,http,undertow,netty-http")
    private String producerComponent;
    @XmlAttribute
    @Metadata(description = "The scheme to use for exposing the REST service. Usually http or https is supported.")
    private String scheme;
    @XmlAttribute
    @Metadata(description = "The hostname to use for exposing the REST service.")
    private String host;
    @XmlAttribute
    @Metadata(description = "The port number to use for exposing the REST service.")
    private String port;
    @XmlAttribute
    @Metadata(description = "To use a specific hostname for the API documentation (such as swagger or openapi). This can be used to override the generated host with this configured hostname.",
              label = "consumer,advanced")
    private String apiHost;
    @XmlAttribute
    @Metadata(description = "Whether to use X-Forward headers to set host etc. for OpenApi. This may be needed in special cases involving reverse-proxy and networking going from HTTP to HTTPS etc.",
              label = "consumer,advanced", javaType = "java.lang.Boolean")
    private String useXForwardHeaders;
    @XmlAttribute
    @Metadata(description = "Sets the location of the api document the REST producer will use to validate the REST uri and query parameters are valid according to the api document."
                            + " The document is loaded from the classpath by default; use file: or http: to load it from elsewhere.",
              label = "producer,advanced")
    private String producerApiDoc;
    @XmlAttribute
    @Metadata(description = "Sets a leading context-path the REST services will be using. This can be used when using components such as camel-servlet where the deployed web application is deployed using a context-path.",
              label = "consumer")
    private String contextPath;
    @XmlAttribute
    @Metadata(description = "The path, such as /api-doc, where the REST DSL serves the API documentation of the REST services, as an OpenAPI document. The API documentation is only served when this option is set. This requires camel-openapi-java on the classpath. The document is JSON by default, or YAML when the request path ends with .yaml. The path is relative to contextPath, when that option is set.",
              label = "consumer")
    private String apiContextPath;
    @XmlAttribute
    @Metadata(description = "Sets the route id to use for the route that services the REST API. The route will by default use an auto assigned route id.",
              label = "consumer,advanced")
    private String apiContextRouteId;
    @XmlAttribute
    @Metadata(description = "Whether vendor extension is enabled in the Rest APIs. If enabled then Camel will include additional information as vendor extension (eg keys starting with x-) such as route ids, class names etc."
                            + " Turn it off if the API tooling does not support vendor extensions.",
              label = "consumer,advanced", javaType = "java.lang.Boolean", defaultValue = "false")
    private String apiVendorExtension;
    @XmlAttribute
    @Metadata(description = "If no hostname has been explicit configured, then this resolver is used to compute the hostname the REST service will be using.",
              label = "consumer,advanced", defaultValue = "allLocalIp")
    private RestHostNameResolver hostNameResolver;
    @XmlAttribute
    @Metadata(description = "Sets the binding mode for automatic marshalling and unmarshalling of request and response bodies. off (default) disables binding. auto detects JSON or XML from the Content-Type header. json binds using a JSON data format only. xml binds using an XML data format only. json_xml supports both JSON and XML.",
              defaultValue = "off", enums = "off,auto,json,xml,json_xml")
    private RestBindingMode bindingMode;
    @XmlAttribute
    @Metadata(description = "Package name to use as base (offset) for classpath scanning of POJO classes are located when using binding mode is enabled for JSon or XML. Multiple package names can be separated by comma.",
              label = "consumer,advanced")
    private String bindingPackageScan;
    @XmlAttribute
    @Metadata(description = "Whether to skip binding on output if there is a custom HTTP error code header. This allows to build custom error messages that do not bind to json / xml etc, as success messages otherwise will do.",
              label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true")
    private String skipBindingOnErrorCode;
    @XmlAttribute
    @Metadata(description = "Whether to enable validation of the client request to check whether Content-Type/Accept headers, required parameters, and message body are valid."
                            + " A validation error returns HTTP status 415 (Content-Type), 406 (Accept) or 400 (missing required data or an invalid body).",
              label = "consumer,advanced", javaType = "java.lang.Boolean", defaultValue = "false")
    private String clientRequestValidation;
    @XmlAttribute
    @Metadata(description = "Whether to validate what Camel is returning as response to the client, such as checking status-code, Content-Type, and headers match the Rest DSL response definition."
                            + " A validation error returns HTTP status 500.",
              label = "consumer,advanced", javaType = "java.lang.Boolean", defaultValue = "false")
    private String clientResponseValidation;
    @XmlAttribute
    @Metadata(description = "Whether to enable CORS headers in the HTTP response.",
              label = "consumer,advanced", javaType = "java.lang.Boolean", defaultValue = "false")
    private String enableCORS;
    @XmlAttribute
    @Metadata(description = "Whether to return HTTP 204 with an empty body when a response contains an empty JSON object or XML root object.",
              label = "consumer,advanced", javaType = "java.lang.Boolean", defaultValue = "false")
    private String enableNoContentResponse;
    @XmlAttribute
    @Metadata(description = "Inline routes in rest-dsl which are linked using direct endpoints. By inlining, Camel can optimize and inline this as a single route, however this requires to use direct endpoints, which must be unique per service."
                            + " A rest service whose route does not start with a direct endpoint is not inlined.",
              label = "consumer", javaType = "java.lang.Boolean", defaultValue = "true")
    private String inlineRoutes;
    @XmlAttribute
    @Metadata(description = "Name of specific json data format to use. By default jackson will be used. Important: This option is only for setting a custom name of the data format, not to refer to an existing data format instance.",
              label = "advanced", enums = "jackson,jsonb,fastjson,gson", defaultValue = "jackson")
    private String jsonDataFormat;
    @XmlAttribute
    @Metadata(description = "Name of specific XML data format to use. By default jaxb will be used. Important: This option is only for setting a custom name of the data format, not to refer to an existing data format instance.",
              label = "advanced", enums = "jaxb,jacksonXml", defaultValue = "jaxb")
    private String xmlDataFormat;
    @XmlElement(name = "componentProperty")
    @Metadata(description = "Allows to configure as many additional properties for the rest component in use.",
              label = "advanced")
    private List<RestPropertyDefinition> componentProperties = new ArrayList<>();
    @XmlElement(name = "endpointProperty")
    @Metadata(description = "Allows to configure as many additional properties for the rest endpoint in use.",
              label = "advanced")
    private List<RestPropertyDefinition> endpointProperties = new ArrayList<>();
    @XmlElement(name = "consumerProperty")
    @Metadata(description = "Allows to configure as many additional properties for the rest consumer in use.",
              label = "consumer,advanced")
    private List<RestPropertyDefinition> consumerProperties = new ArrayList<>();
    @XmlElement(name = "dataFormatProperty")
    @Metadata(description = "Allows to configure as many additional properties for the data formats in use. For example set property prettyPrint to true to have json outputted in pretty mode.",
              label = "advanced")
    private List<RestPropertyDefinition> dataFormatProperties = new ArrayList<>();
    @XmlElement(name = "apiProperty")
    @Metadata(description = "Allows to configure as many additional properties for the api documentation.",
              label = "consumer,advanced")
    private List<RestPropertyDefinition> apiProperties = new ArrayList<>();
    @XmlElement(name = "corsHeaders")
    @Metadata(description = "Allows to configure custom CORS headers.",
              label = "consumer,advanced")
    private List<RestPropertyDefinition> corsHeaders = new ArrayList<>();
    @XmlElement(name = "validationLevels")
    @Metadata(description = "Allows to configure custom validation levels when using camel-openapi-validator with client request/response validator.",
              label = "consumer,advanced")
    private List<RestPropertyDefinition> validationLevels = new ArrayList<>();
    @XmlElement(name = "clientError")
    @Metadata(description = "The answers to the requests that Rest DSL refuses itself, as a Simple template for each HTTP status code, instead of the default answers.",
              label = "consumer,advanced")
    private List<RestClientErrorDefinition> clientErrors = new ArrayList<>();
    @XmlAttribute
    @Metadata(description = "The Content-Type of the answers that are configured with clientError, such as application/problem+json."
                            + " When not set, it is application/json, application/xml or text/plain, depending on what the answer looks like.",
              label = "consumer,advanced")
    private String clientErrorContentType;

    public String getComponent() {
        return component;
    }

    public void setComponent(String component) {
        this.component = component;
    }

    public String getApiComponent() {
        return apiComponent;
    }

    public void setApiComponent(String apiComponent) {
        this.apiComponent = apiComponent;
    }

    public String getProducerComponent() {
        return producerComponent;
    }

    public void setProducerComponent(String producerComponent) {
        this.producerComponent = producerComponent;
    }

    public String getScheme() {
        return scheme;
    }

    public void setScheme(String scheme) {
        this.scheme = scheme;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getApiHost() {
        return apiHost;
    }

    public void setApiHost(String apiHost) {
        this.apiHost = apiHost;
    }

    public String getPort() {
        return port;
    }

    public void setPort(String port) {
        this.port = port;
    }

    public String getProducerApiDoc() {
        return producerApiDoc;
    }

    public void setProducerApiDoc(String producerApiDoc) {
        this.producerApiDoc = producerApiDoc;
    }

    public String getContextPath() {
        return contextPath;
    }

    public void setContextPath(String contextPath) {
        this.contextPath = contextPath;
    }

    public String getApiContextPath() {
        return apiContextPath;
    }

    public void setApiContextPath(String contextPath) {
        this.apiContextPath = contextPath;
    }

    public String getApiContextRouteId() {
        return apiContextRouteId;
    }

    public void setApiContextRouteId(String apiContextRouteId) {
        this.apiContextRouteId = apiContextRouteId;
    }

    public String getApiVendorExtension() {
        return apiVendorExtension;
    }

    public void setApiVendorExtension(String apiVendorExtension) {
        this.apiVendorExtension = apiVendorExtension;
    }

    public RestHostNameResolver getHostNameResolver() {
        return hostNameResolver;
    }

    public void setHostNameResolver(RestHostNameResolver hostNameResolver) {
        this.hostNameResolver = hostNameResolver;
    }

    public RestBindingMode getBindingMode() {
        return bindingMode;
    }

    public void setBindingMode(RestBindingMode bindingMode) {
        this.bindingMode = bindingMode;
    }

    public String getBindingPackageScan() {
        return bindingPackageScan;
    }

    public void setBindingPackageScan(String bindingPackageScan) {
        this.bindingPackageScan = bindingPackageScan;
    }

    public String getSkipBindingOnErrorCode() {
        return skipBindingOnErrorCode;
    }

    public void setSkipBindingOnErrorCode(String skipBindingOnErrorCode) {
        this.skipBindingOnErrorCode = skipBindingOnErrorCode;
    }

    public String getClientRequestValidation() {
        return clientRequestValidation;
    }

    public void setClientRequestValidation(String clientRequestValidation) {
        this.clientRequestValidation = clientRequestValidation;
    }

    public String getClientResponseValidation() {
        return clientResponseValidation;
    }

    public void setClientResponseValidation(String clientResponseValidation) {
        this.clientResponseValidation = clientResponseValidation;
    }

    public String getEnableCORS() {
        return enableCORS;
    }

    public void setEnableCORS(String enableCORS) {
        this.enableCORS = enableCORS;
    }

    public String getEnableNoContentResponse() {
        return enableNoContentResponse;
    }

    public void setEnableNoContentResponse(String enableNoContentResponse) {
        this.enableNoContentResponse = enableNoContentResponse;
    }

    public String getInlineRoutes() {
        return inlineRoutes;
    }

    public void setInlineRoutes(String inlineRoutes) {
        this.inlineRoutes = inlineRoutes;
    }

    public String getJsonDataFormat() {
        return jsonDataFormat;
    }

    public void setJsonDataFormat(String jsonDataFormat) {
        this.jsonDataFormat = jsonDataFormat;
    }

    public String getXmlDataFormat() {
        return xmlDataFormat;
    }

    public void setXmlDataFormat(String xmlDataFormat) {
        this.xmlDataFormat = xmlDataFormat;
    }

    public List<RestPropertyDefinition> getComponentProperties() {
        return componentProperties;
    }

    public void setComponentProperties(List<RestPropertyDefinition> componentProperties) {
        this.componentProperties = componentProperties;
    }

    public List<RestPropertyDefinition> getEndpointProperties() {
        return endpointProperties;
    }

    public void setEndpointProperties(List<RestPropertyDefinition> endpointProperties) {
        this.endpointProperties = endpointProperties;
    }

    public List<RestPropertyDefinition> getConsumerProperties() {
        return consumerProperties;
    }

    public void setConsumerProperties(List<RestPropertyDefinition> consumerProperties) {
        this.consumerProperties = consumerProperties;
    }

    public List<RestPropertyDefinition> getDataFormatProperties() {
        return dataFormatProperties;
    }

    public void setDataFormatProperties(List<RestPropertyDefinition> dataFormatProperties) {
        this.dataFormatProperties = dataFormatProperties;
    }

    public List<RestPropertyDefinition> getApiProperties() {
        return apiProperties;
    }

    public void setApiProperties(List<RestPropertyDefinition> apiProperties) {
        this.apiProperties = apiProperties;
    }

    public List<RestPropertyDefinition> getCorsHeaders() {
        return corsHeaders;
    }

    public void setCorsHeaders(List<RestPropertyDefinition> corsHeaders) {
        this.corsHeaders = corsHeaders;
    }

    public List<RestPropertyDefinition> getValidationLevels() {
        return validationLevels;
    }

    public void setValidationLevels(List<RestPropertyDefinition> validationLevels) {
        this.validationLevels = validationLevels;
    }

    public List<RestClientErrorDefinition> getClientErrors() {
        return clientErrors;
    }

    public void setClientErrors(List<RestClientErrorDefinition> clientErrors) {
        this.clientErrors = clientErrors;
    }

    public String getClientErrorContentType() {
        return clientErrorContentType;
    }

    public void setClientErrorContentType(String clientErrorContentType) {
        this.clientErrorContentType = clientErrorContentType;
    }

    public String getUseXForwardHeaders() {
        return useXForwardHeaders;
    }

    public void setUseXForwardHeaders(String useXForwardHeaders) {
        this.useXForwardHeaders = useXForwardHeaders;
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * The Camel Rest component to use for the REST transport (consumer), such as platform-http, netty-http, jetty,
     * servlet, undertow.
     */
    public RestConfigurationDefinition component(String componentId) {
        setComponent(componentId);
        return this;
    }

    /**
     * The name of the Camel component to use as the REST API (such as OpenApi).
     */
    public RestConfigurationDefinition apiComponent(String componentId) {
        setApiComponent(componentId);
        return this;
    }

    /**
     * Sets the name of the Camel component to use as the REST producer.
     */
    public RestConfigurationDefinition producerComponent(String componentId) {
        setProducerComponent(componentId);
        return this;
    }

    /**
     * The scheme to use for exposing the REST service. Usually http or https is supported.
     */
    public RestConfigurationDefinition scheme(String scheme) {
        setScheme(scheme);
        return this;
    }

    /**
     * The hostname to use for exposing the REST service.
     */
    public RestConfigurationDefinition host(String host) {
        setHost(host);
        return this;
    }

    /**
     * To use a specific hostname for the API documentation (such as swagger or openapi). This can be used to override
     * the generated host with this configured hostname.
     */
    public RestConfigurationDefinition apiHost(String host) {
        setApiHost(host);
        return this;
    }

    /**
     * To specify the port number to use for the REST service
     */
    public RestConfigurationDefinition port(int port) {
        setPort(Integer.toString(port));
        return this;
    }

    /**
     * The port number to use for exposing the REST service.
     */
    public RestConfigurationDefinition port(String port) {
        setPort(port);
        return this;
    }

    /**
     * Sets the location of the api document the REST producer will use to validate the REST uri and query parameters
     * are valid according to the api document. The document is loaded from the classpath by default; use file: or http:
     * to load it from elsewhere.
     */
    public RestConfigurationDefinition producerApiDoc(String apiDoc) {
        setProducerApiDoc(apiDoc);
        return this;
    }

    /**
     * The path, such as /api-doc, where the REST DSL serves the API documentation of the REST services, as an OpenAPI
     * document. The API documentation is only served when this option is set. This requires camel-openapi-java on the
     * classpath. The document is JSON by default, or YAML when the request path ends with .yaml. The path is relative
     * to contextPath, when that option is set.
     */
    public RestConfigurationDefinition apiContextPath(String contextPath) {
        setApiContextPath(contextPath);
        return this;
    }

    /**
     * Sets the route id to use for the route that services the REST API. The route will by default use an auto assigned
     * route id.
     */
    public RestConfigurationDefinition apiContextRouteId(String apiContextRouteId) {
        setApiContextRouteId(apiContextRouteId);
        return this;
    }

    /**
     * Whether vendor extension is enabled in the Rest APIs. If enabled then Camel will include additional information
     * as vendor extension (eg keys starting with x-) such as route ids, class names etc. Turn it off if the API tooling
     * does not support vendor extensions.
     */
    public RestConfigurationDefinition apiVendorExtension(boolean vendorExtension) {
        setApiVendorExtension(vendorExtension ? "true" : "false");
        return this;
    }

    /**
     * Whether vendor extension is enabled in the Rest APIs. If enabled then Camel will include additional information
     * as vendor extension (eg keys starting with x-) such as route ids, class names etc. Turn it off if the API tooling
     * does not support vendor extensions.
     */
    public RestConfigurationDefinition apiVendorExtension(String vendorExtension) {
        setApiVendorExtension(vendorExtension);
        return this;
    }

    /**
     * Sets a leading context-path the REST services will be using. This can be used when using components such as
     * camel-servlet where the deployed web application is deployed using a context-path.
     */
    public RestConfigurationDefinition contextPath(String contextPath) {
        setContextPath(contextPath);
        return this;
    }

    /**
     * If no hostname has been explicit configured, then this resolver is used to compute the hostname the REST service
     * will be using.
     */
    public RestConfigurationDefinition hostNameResolver(RestHostNameResolver hostNameResolver) {
        setHostNameResolver(hostNameResolver);
        return this;
    }

    /**
     * Sets the binding mode for automatic marshalling and unmarshalling of request and response bodies. off (default)
     * disables binding. auto detects JSON or XML from the Content-Type header. json binds using a JSON data format
     * only. xml binds using an XML data format only. json_xml supports both JSON and XML.
     */
    public RestConfigurationDefinition bindingMode(RestBindingMode bindingMode) {
        setBindingMode(bindingMode);
        return this;
    }

    /**
     * Sets the binding mode for automatic marshalling and unmarshalling of request and response bodies. off (default)
     * disables binding. auto detects JSON or XML from the Content-Type header. json binds using a JSON data format
     * only. xml binds using an XML data format only. json_xml supports both JSON and XML.
     */
    public RestConfigurationDefinition bindingMode(String bindingMode) {
        setBindingMode(RestBindingMode.valueOf(bindingMode.toLowerCase()));
        return this;
    }

    /**
     * Package name to use as base (offset) for classpath scanning of POJO classes are located when using binding mode
     * is enabled for JSon or XML. Multiple package names can be separated by comma.
     */
    public RestConfigurationDefinition bindingPackageScan(String bindingPackageScan) {
        setBindingPackageScan(bindingPackageScan);
        return this;
    }

    /**
     * Whether to skip binding on output if there is a custom HTTP error code header. This allows to build custom error
     * messages that do not bind to json / xml etc, as success messages otherwise will do.
     */
    public RestConfigurationDefinition skipBindingOnErrorCode(boolean skipBindingOnErrorCode) {
        setSkipBindingOnErrorCode(skipBindingOnErrorCode ? "true" : "false");
        return this;
    }

    /**
     * Whether to skip binding on output if there is a custom HTTP error code header. This allows to build custom error
     * messages that do not bind to json / xml etc, as success messages otherwise will do.
     */
    public RestConfigurationDefinition skipBindingOnErrorCode(String skipBindingOnErrorCode) {
        setSkipBindingOnErrorCode(skipBindingOnErrorCode);
        return this;
    }

    /**
     * Whether to enable validation of the client request to check whether Content-Type/Accept headers, required
     * parameters, and message body are valid. A validation error returns HTTP status 415 (Content-Type), 406 (Accept)
     * or 400 (missing required data or an invalid body).
     */
    public RestConfigurationDefinition clientRequestValidation(boolean clientRequestValidation) {
        setClientRequestValidation(clientRequestValidation ? "true" : "false");
        return this;
    }

    /**
     * Whether to enable validation of the client request to check whether Content-Type/Accept headers, required
     * parameters, and message body are valid. A validation error returns HTTP status 415 (Content-Type), 406 (Accept)
     * or 400 (missing required data or an invalid body).
     */
    public RestConfigurationDefinition clientRequestValidation(String clientRequestValidation) {
        setClientRequestValidation(clientRequestValidation);
        return this;
    }

    /**
     * Whether to validate what Camel is returning as response to the client, such as checking status-code,
     * Content-Type, and headers match the Rest DSL response definition. A validation error returns HTTP status 500.
     */
    public RestConfigurationDefinition clientResponseValidation(boolean clientResponseValidation) {
        setClientResponseValidation(clientResponseValidation ? "true" : "false");
        return this;
    }

    /**
     * Whether to validate what Camel is returning as response to the client, such as checking status-code,
     * Content-Type, and headers match the Rest DSL response definition. A validation error returns HTTP status 500.
     */
    public RestConfigurationDefinition clientResponseValidation(String clientResponseValidation) {
        setClientResponseValidation(clientResponseValidation);
        return this;
    }

    /**
     * Whether to enable CORS headers in the HTTP response.
     */
    public RestConfigurationDefinition enableCORS(boolean enableCORS) {
        setEnableCORS(enableCORS ? "true" : "false");
        return this;
    }

    /**
     * Whether to enable CORS headers in the HTTP response.
     */
    public RestConfigurationDefinition enableCORS(String enableCORS) {
        setEnableCORS(enableCORS);
        return this;
    }

    /**
     * Whether to return HTTP 204 with an empty body when a response contains an empty JSON object or XML root object.
     */
    public RestConfigurationDefinition enableNoContentResponse(boolean enableNoContentResponse) {
        setEnableNoContentResponse(enableNoContentResponse ? "true" : "false");
        return this;
    }

    /**
     * Whether to return HTTP 204 with an empty body when a response contains an empty JSON object or XML root object.
     */
    public RestConfigurationDefinition enableNoContentResponse(String enableNoContentResponse) {
        setEnableNoContentResponse(enableNoContentResponse);
        return this;
    }

    /**
     * Inline routes in rest-dsl which are linked using direct endpoints. By inlining, Camel can optimize and inline
     * this as a single route, however this requires to use direct endpoints, which must be unique per service. A rest
     * service whose route does not start with a direct endpoint is not inlined.
     */
    public RestConfigurationDefinition inlineRoutes(String inlineRoutes) {
        setInlineRoutes(inlineRoutes);
        return this;
    }

    /**
     * Inline routes in rest-dsl which are linked using direct endpoints. By inlining, Camel can optimize and inline
     * this as a single route, however this requires to use direct endpoints, which must be unique per service. A rest
     * service whose route does not start with a direct endpoint is not inlined.
     */
    public RestConfigurationDefinition inlineRoutes(boolean inlineRoutes) {
        setInlineRoutes(inlineRoutes ? "true" : "false");
        return this;
    }

    /**
     * Name of specific json data format to use. By default jackson will be used. Important: This option is only for
     * setting a custom name of the data format, not to refer to an existing data format instance.
     *
     * @param name name of the data format to {@link org.apache.camel.CamelContext#resolveDataFormat(java.lang.String)
     *             resolve}
     */
    public RestConfigurationDefinition jsonDataFormat(String name) {
        setJsonDataFormat(name);
        return this;
    }

    /**
     * Name of specific XML data format to use. By default jaxb will be used. Important: This option is only for setting
     * a custom name of the data format, not to refer to an existing data format instance.
     *
     * @param name name of the data format to {@link org.apache.camel.CamelContext#resolveDataFormat(java.lang.String)
     *             resolve}
     */
    public RestConfigurationDefinition xmlDataFormat(String name) {
        setXmlDataFormat(name);
        return this;
    }

    /**
     * For additional configuration options on component level
     * <p>
     * The value can use <code>#</code> to refer to a bean to lookup in the registry.
     */
    public RestConfigurationDefinition componentProperty(String key, String value) {
        RestPropertyDefinition prop = new RestPropertyDefinition();
        prop.setKey(key);
        prop.setValue(value);
        getComponentProperties().add(prop);
        return this;
    }

    /**
     * For additional configuration options on endpoint level
     * <p>
     * The value can use <code>#</code> to refer to a bean to lookup in the registry.
     */
    public RestConfigurationDefinition endpointProperty(String key, String value) {
        RestPropertyDefinition prop = new RestPropertyDefinition();
        prop.setKey(key);
        prop.setValue(value);
        getEndpointProperties().add(prop);
        return this;
    }

    /**
     * For additional configuration options on consumer level
     * <p>
     * The value can use <code>#</code> to refer to a bean to lookup in the registry.
     */
    public RestConfigurationDefinition consumerProperty(String key, String value) {
        RestPropertyDefinition prop = new RestPropertyDefinition();
        prop.setKey(key);
        prop.setValue(value);
        getConsumerProperties().add(prop);
        return this;
    }

    /**
     * For additional configuration options on data format level
     * <p>
     * The value can use <code>#</code> to refer to a bean to lookup in the registry.
     */
    public RestConfigurationDefinition dataFormatProperty(String key, String value) {
        RestPropertyDefinition prop = new RestPropertyDefinition();
        prop.setKey(key);
        prop.setValue(value);
        getDataFormatProperties().add(prop);
        return this;
    }

    /**
     * For configuring an api property, such as <code>api.title</code>, or <code>api.version</code>.
     */
    public RestConfigurationDefinition apiProperty(String key, String value) {
        RestPropertyDefinition prop = new RestPropertyDefinition();
        prop.setKey(key);
        prop.setValue(value);
        getApiProperties().add(prop);
        return this;
    }

    /**
     * For configuring CORS headers
     */
    public RestConfigurationDefinition corsHeaderProperty(String key, String value) {
        RestPropertyDefinition prop = new RestPropertyDefinition();
        prop.setKey(key);
        prop.setValue(value);
        getCorsHeaders().add(prop);
        return this;
    }

    /**
     * For configuring validation error levels
     */
    public RestConfigurationDefinition validationLevelProperty(String key, String value) {
        RestPropertyDefinition prop = new RestPropertyDefinition();
        prop.setKey(key);
        prop.setValue(value);
        getValidationLevels().add(prop);
        return this;
    }

    /**
     * The answer to the requests that Rest DSL refuses itself with the HTTP status code, instead of the default answer.
     *
     * @param status   the HTTP status code (400 to 499)
     * @param template the body as a Simple template, or resource: to load the template from a file. The variables
     *                 CamelRestErrorStatus and CamelRestErrorReasons have the status code and the list of reasons.
     */
    public RestConfigurationDefinition clientError(int status, String template) {
        return clientError(String.valueOf(status), template);
    }

    /**
     * The answer to the requests that Rest DSL refuses itself with the HTTP status code, instead of the default answer.
     *
     * @param status   the HTTP status code (400 to 499), or default for every status code without an answer of its own
     * @param template the body as a Simple template, or resource: to load the template from a file. The variables
     *                 CamelRestErrorStatus and CamelRestErrorReasons have the status code and the list of reasons.
     */
    public RestConfigurationDefinition clientError(String status, String template) {
        getClientErrors().add(new RestClientErrorDefinition(status, template));
        return this;
    }

    /**
     * The Content-Type of the answers that are configured with clientError, such as application/problem+json. When not
     * set, it is application/json, application/xml or text/plain, depending on what the answer looks like.
     */
    public RestConfigurationDefinition clientErrorContentType(String clientErrorContentType) {
        setClientErrorContentType(clientErrorContentType);
        return this;
    }

    /**
     * Shortcut for setting the Access-Control-Allow-Credentials header.
     */
    public RestConfigurationDefinition corsAllowCredentials(boolean corsAllowCredentials) {
        return corsHeaderProperty("Access-Control-Allow-Credentials", String.valueOf(corsAllowCredentials));
    }

    /**
     * Whether to use X-Forward headers to set host etc. for OpenApi. This may be needed in special cases involving
     * reverse-proxy and networking going from HTTP to HTTPS etc.
     */
    public RestConfigurationDefinition useXForwardHeaders(boolean useXForwardHeaders) {
        setUseXForwardHeaders(useXForwardHeaders ? "true" : "false");
        return this;
    }

    /**
     * Whether to use X-Forward headers to set host etc. for OpenApi. This may be needed in special cases involving
     * reverse-proxy and networking going from HTTP to HTTPS etc.
     */
    public RestConfigurationDefinition useXForwardHeaders(String useXForwardHeaders) {
        setUseXForwardHeaders(useXForwardHeaders);
        return this;
    }

    // Implementation
    // -------------------------------------------------------------------------

    /**
     * Configured an instance of a {@link org.apache.camel.spi.RestConfiguration} instance based on the definition
     * (unless it is disabled with {@link #DISABLE_REST_CONFIGURATION})
     *
     * @param  context   the camel context
     * @param  target    the {@link org.apache.camel.spi.RestConfiguration} target
     * @return           the configuration
     * @throws Exception is thrown if error creating the configuration
     */
    public RestConfiguration asRestConfiguration(CamelContext context, RestConfiguration target) throws Exception {
        if ("true".equalsIgnoreCase(context.getGlobalOption(DISABLE_REST_CONFIGURATION))) {
            return target;
        }
        if (component != null) {
            target.setComponent(CamelContextHelper.parseText(context, component));
        }
        if (apiComponent != null) {
            target.setApiComponent(CamelContextHelper.parseText(context, apiComponent));
        }
        if (producerComponent != null) {
            target.setProducerComponent(CamelContextHelper.parseText(context, producerComponent));
        }
        if (scheme != null) {
            target.setScheme(CamelContextHelper.parseText(context, scheme));
        }
        if (host != null) {
            target.setHost(CamelContextHelper.parseText(context, host));
        }
        if (useXForwardHeaders != null) {
            target.setUseXForwardHeaders(CamelContextHelper.parseBoolean(context, useXForwardHeaders));
        }
        if (apiHost != null) {
            target.setApiHost(CamelContextHelper.parseText(context, apiHost));
        }
        if (port != null) {
            target.setPort(CamelContextHelper.parseInteger(context, port));
        }
        if (producerApiDoc != null) {
            target.setProducerApiDoc(CamelContextHelper.parseText(context, producerApiDoc));
        }
        if (apiContextPath != null) {
            target.setApiContextPath(CamelContextHelper.parseText(context, apiContextPath));
        }
        if (apiContextRouteId != null) {
            target.setApiContextRouteId(CamelContextHelper.parseText(context, apiContextRouteId));
        }
        if (apiVendorExtension != null) {
            target.setApiVendorExtension(CamelContextHelper.parseBoolean(context, apiVendorExtension));
        }
        if (contextPath != null) {
            target.setContextPath(CamelContextHelper.parseText(context, contextPath));
        }
        if (hostNameResolver != null) {
            target.setHostNameResolver(hostNameResolver.name());
        }
        if (bindingMode != null) {
            target.setBindingMode(bindingMode.name());
        }
        if (bindingPackageScan != null) {
            target.setBindingPackageScan(bindingPackageScan);
        }
        if (skipBindingOnErrorCode != null) {
            target.setSkipBindingOnErrorCode(CamelContextHelper.parseBoolean(context, skipBindingOnErrorCode));
        }
        if (clientRequestValidation != null) {
            target.setClientRequestValidation(CamelContextHelper.parseBoolean(context, clientRequestValidation));
        }
        if (clientResponseValidation != null) {
            target.setClientResponseValidation(CamelContextHelper.parseBoolean(context, clientResponseValidation));
        }
        if (enableCORS != null) {
            target.setEnableCORS(CamelContextHelper.parseBoolean(context, enableCORS));
        }
        if (enableNoContentResponse != null) {
            target.setEnableNoContentResponse(CamelContextHelper.parseBoolean(context, enableNoContentResponse));
        }
        if (inlineRoutes != null) {
            target.setInlineRoutes(CamelContextHelper.parseBoolean(context, inlineRoutes));
        }
        if (jsonDataFormat != null) {
            target.setJsonDataFormat(jsonDataFormat);
        }
        if (xmlDataFormat != null) {
            target.setXmlDataFormat(xmlDataFormat);
        }
        if (!componentProperties.isEmpty()) {
            Map<String, Object> props = new HashMap<>();
            for (RestPropertyDefinition prop : componentProperties) {
                String key = prop.getKey();
                String value = CamelContextHelper.parseText(context, prop.getValue());
                props.put(key, value);
            }
            target.setComponentProperties(props);
        }
        if (!endpointProperties.isEmpty()) {
            Map<String, Object> props = new HashMap<>();
            for (RestPropertyDefinition prop : endpointProperties) {
                String key = prop.getKey();
                String value = CamelContextHelper.parseText(context, prop.getValue());
                props.put(key, value);
            }
            target.setEndpointProperties(props);
        }
        if (!consumerProperties.isEmpty()) {
            Map<String, Object> props = new HashMap<>();
            for (RestPropertyDefinition prop : consumerProperties) {
                String key = prop.getKey();
                String value = CamelContextHelper.parseText(context, prop.getValue());
                props.put(key, value);
            }
            target.setConsumerProperties(props);
        }
        if (!dataFormatProperties.isEmpty()) {
            Map<String, Object> props = new HashMap<>();
            for (RestPropertyDefinition prop : dataFormatProperties) {
                String key = prop.getKey();
                String value = CamelContextHelper.parseText(context, prop.getValue());
                props.put(key, value);
            }
            target.setDataFormatProperties(props);
        }
        if (!apiProperties.isEmpty()) {
            Map<String, Object> props = new HashMap<>();
            for (RestPropertyDefinition prop : apiProperties) {
                String key = prop.getKey();
                String value = CamelContextHelper.parseText(context, prop.getValue());
                props.put(key, value);
            }
            target.setApiProperties(props);
        }
        if (!corsHeaders.isEmpty()) {
            Map<String, String> props = new HashMap<>();
            for (RestPropertyDefinition prop : corsHeaders) {
                String key = prop.getKey();
                String value = CamelContextHelper.parseText(context, prop.getValue());
                props.put(key, value);
            }
            target.setCorsHeaders(props);
        }
        if (!validationLevels.isEmpty()) {
            Map<String, String> props = new HashMap<>();
            for (RestPropertyDefinition prop : validationLevels) {
                String key = prop.getKey();
                String value = CamelContextHelper.parseText(context, prop.getValue());
                props.put(key, value);
            }
            target.setValidationLevels(props);
        }
        if (!clientErrors.isEmpty()) {
            Map<String, String> templates = new HashMap<>();
            for (RestClientErrorDefinition error : clientErrors) {
                templates.put(CamelContextHelper.parseText(context, error.getStatus()),
                        CamelContextHelper.parseText(context, error.getBody()));
            }
            target.setClientError(templates);
        }
        if (clientErrorContentType != null) {
            target.setClientErrorContentType(CamelContextHelper.parseText(context, clientErrorContentType));
        }
        return target;
    }

    // NamedNode, for the model dumpers: there is no id, as an application has one rest configuration

    @Override
    public String getId() {
        return null;
    }

    @Override
    public String getNodePrefixId() {
        return null;
    }

    @Override
    public String getShortName() {
        return "restConfiguration";
    }

    @Override
    public String getLabel() {
        return "restConfiguration";
    }

    @Override
    public String getDescriptionText() {
        return null;
    }

    @Override
    public NamedNode getParent() {
        return null;
    }

    @Override
    public Resource getResource() {
        return resource;
    }

    @Override
    public void setResource(Resource resource) {
        this.resource = resource;
    }

    @Override
    public int getLineNumber() {
        return lineNumber;
    }

    @Override
    public void setLineNumber(int lineNumber) {
        this.lineNumber = lineNumber;
    }

    @Override
    public String getLocation() {
        return location;
    }

    @Override
    public void setLocation(String location) {
        this.location = location;
    }

}
