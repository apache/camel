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
package org.apache.camel.component.rest.openapi;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RestProducerFactory;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;

import static org.apache.camel.component.rest.openapi.RestOpenApiHelper.isHostParam;
import static org.apache.camel.component.rest.openapi.RestOpenApiHelper.isMediaRange;

/**
 * An awesome REST component backed by OpenApi specifications. Creates endpoints that connect to REST APIs defined by
 * OpenApi specification. This component delegates to other {@link RestProducerFactory} components to act as REST
 * clients, but it configures them from OpenApi specification. Client needs to point to operation that it wants to
 * invoke via REST, provide any additional HTTP headers as headers in the Camel message, and any payload as the body of
 * the incoming message.
 * <p>
 * Example usage using Java DSL:
 * <p>
 *
 * <pre>
 * from(...).to("rest-openapi:https://petstore3.swagger.io/api/v3/openapi.json#getPetById")
 * </pre>
 * <p>
 * This relies on only one {@link RestProducerFactory} component being available to Camel, you can use specific, for
 * instance preconfigured component by using the {@code componentName} endpoint property. For example using Undertow
 * component in Java DSL:
 * <p>
 *
 * <pre>
 * Component undertow = new UndertowComponent();
 * undertow.setSslContextParameters(...);
 * //...
 * camelContext.addComponent("myUndertow", undertow);
 *
 * from(...).to("rest-openapi:https://petstore3.swagger.io/api/v3/openapi.json#getPetById?componentName=myUndertow")
 * </pre>
 * <p>
 * The most concise way of using this component would be to define it in the Camel context under a meaningful name, for
 * example:
 *
 * <pre>
 * Component petstore = new RestOpenApiComponent();
 * petstore.setSpecificationUri("https://petstore3.swagger.io/api/v3/openapi.json");
 * petstore.setComponentName("undertow");
 * //...
 * camelContext.addComponent("petstore", petstore);
 *
 * from(...).to("petstore:getPetById")
 * </pre>
 */
@Component("rest-openapi")
public final class RestOpenApiComponent extends DefaultComponent implements SSLContextParametersAware {

    public static final String DEFAULT_BASE_PATH = "/";

    static final String DEFAULT_SPECIFICATION_URI = "openapi.json";

    @Metadata(description = "The OpenAPI 3.x specification document, JSON or YAML, by default `openapi.json` on the classpath. "
                            + "Use the prefix classpath: (the default), file:, http: or https:, or another scheme of the Camel "
                            + "resource loader such as ref:. The consumer and the producer load and parse the document (with the "
                            + "swagger-parser) when they are created. A document over https is downloaded with the "
                            + "HttpURLConnection of the JDK, which uses the default trust store of the JVM (the javax.net.ssl "
                            + "system properties), not sslContextParameters.",
              label = "common")
    private String specificationUri;
    @Metadata(description = "The base path of the API, for example `/v3`: the producer puts it before the path of the "
                            + "operation, and the consumer serves the operations under it. When not set: the context path "
                            + "of the REST configuration, then the path of the first servers URL in the specification, "
                            + "then `/`. The producer uses the path of the servers URL that it takes the host from.",
              label = "common")
    private String basePath = "";
    @Metadata(description = "Name of the component that sends the HTTP requests of the producer, which must implement "
                            + "RestProducerFactory, such as http, vertx-http or undertow; it is looked up in the "
                            + "registry, then as a component. When not set: the producerComponent of the REST configuration, then "
                            + "the first component in the CamelContext that implements RestProducerFactory, then the only "
                            + "RestProducerFactory in the registry, then the first of http, vertx-http, undertow and netty-http on "
                            + "the classpath.",
              label = "producer,advanced")
    private String componentName;
    @Metadata(description = "Name of the component that receives the HTTP requests of the consumer, which must implement "
                            + "RestOpenApiConsumerFactory, such as platform-http; it is looked up in the registry, then as a "
                            + "component. When not set: the first component in the CamelContext that implements "
                            + "RestOpenApiConsumerFactory, then platform-http if it is on the classpath, then the only "
                            + "RestOpenApiConsumerFactory in the registry.",
              label = "consumer,advanced")
    private String consumerComponentName;
    @Metadata(description = "The scheme, host and optional port of the server the producer calls, in the form "
                            + "`http[s]://hostname[:port]`. When not set: the first absolute URL of the servers of the "
                            + "operation, or else of the specification (with the default values of the server variables), "
                            + "then the scheme, host and port of the REST configuration, then the scheme, host and port "
                            + "of an http or https specificationUri. The producer fails to start when none of them gives "
                            + "a host.",
              label = "producer")
    private String host;
    @Metadata(description = "The media types the producer accepts in the response, which it sets as the Accept header when the "
                            + "message has none, such as `application/json` or `application/json, application/xml;q=0.5` (RFC "
                            + "7231). When not set: the content types of the responses of the operation in the specification. The "
                            + "consumer does not use it.",
              label = "producer,advanced")
    private String consumes;
    @Metadata(description = "The media type of the request body the producer sends, which it sets as the Content-Type "
                            + "header when the message has none, such as `application/json`. When not set: "
                            + "`application/json` if the requestBody of the operation in the specification has that "
                            + "content type, or else its first content type. The consumer does not use it.",
              label = "producer,advanced")
    private String produces;
    @Metadata(label = "consumer,advanced",
              description = "Package names, separated by comma, to scan for the POJO classes the consumer binds the request and "
                            + "response bodies to when the REST configuration has a binding mode: the class whose simple name is "
                            + "the schema name (or title) of a JSON content, or the xml name of an XML content, of the operation. "
                            + "When not set: the bindingPackageScan of the REST configuration, then the base package scan of the "
                            + "CamelContext.")
    private String bindingPackageScan;
    @Metadata(label = "consumer",
              description = "Whether the consumer checks each request against its operation in the specification: the "
                            + "Content-Type header against the requestBody content types (else HTTP 415), the Accept header against"
                            + " the response content types (406), the required query parameters, headers and request body (400), "
                            + "and that a JSON body parses (400). The body is not validated against its schema. The "
                            + "clientRequestValidation option of the REST configuration turns it on too.")
    private boolean clientRequestValidation;
    @Metadata(label = "consumer",
              description = "Whether the consumer checks the response of the route: a Content-Type that the "
                            + "specification does not list for the response code, a missing required header, or a body "
                            + "with a JSON Content-Type that does not parse is answered with HTTP 500. The "
                            + "clientResponseValidation option of the REST configuration turns it on too.")
    private boolean clientResponseValidation;
    @Metadata(label = "producer",
              description = "Whether the producer checks the message against the operation in the specification before it sends "
                            + "the request: the Content-Type header against the requestBody content types, that a required body is "
                            + "present and that a JSON body parses, that the required query and path parameters have a value (a "
                            + "header, an exchange variable or an endpoint parameter of that name), and that the required header "
                            + "parameters are headers. A failed check fails the exchange with a RestOpenApiValidationException, and"
                            + " no request is sent. The body is not validated against its schema.")
    private boolean requestValidationEnabled;
    @Metadata(description = "What the consumer does with the operations of the specification that have no route (with the default"
                            + " strategy, a route from `direct:` and the operationId), checked at startup: fail fails the start, "
                            + "ignore logs a WARN and answers their requests without a route (the response is the request message),"
                            + " and mock answers them with mock data (see mockIncludePattern), else with the request message for "
                            + "PUT, POST, DELETE and PATCH, else with the example of the 200 response in the specification, else "
                            + "with HTTP 204. When not set: mock with the dev profile, else fail.",
              label = "consumer", enums = "fail,ignore,mock", defaultValue = "fail")
    private String missingOperation;
    @Metadata(description = "Ant-style patterns, separated by comma, of the mock data files for missingOperation=mock, such as "
                            + "`classpath:camel-mock/**` or `file:mocks/**`. For a request of an operation without a route, the "
                            + "first file whose path without extension ends with the request path is the response, with HTTP 200; "
                            + "when the request has a JSON or XML Content-Type, only a .json or .xml file matches.",
              label = "consumer,advanced", defaultValue = "classpath:camel-mock/**")
    private String mockIncludePattern = "classpath:camel-mock/**";
    @Metadata(label = "consumer",
              description = "The path, under the base path, where the consumer serves the specification document as it is "
                            + "(Content-Type application/json, or text/yaml for a .yaml or .yml file), for example `api-doc`. The "
                            + "document is not served when not set.")
    private String apiContextPath;
    @Metadata(label = "consumer,advanced", defaultValue = "platform", enums = "platform,camel",
              description = "Who answers requests that match no operation in the OpenAPI specification: the HTTP layer"
                            + " (platform) or Camel via the unmatched request handler (camel). Can be overridden in endpoint"
                            + " configuration.")
    private String unmatchedRequestHandling = "platform";
    @Metadata(label = "security", defaultValue = "all", enums = "all,local,none",
              description = "Which external references ($ref) the OpenAPI specification may use: all allows any reference,"
                            + " local allows references to the classpath and the file system only, and none allows only"
                            + " references inside the document. A reference the option does not allow fails the start."
                            + " Can be overridden in endpoint configuration.")
    private String externalReferences = "all";
    @Metadata(description = "A custom RestOpenapiProcessorStrategy, which checks the operations of the specification against the "
                            + "routes at startup and processes the requests of each operation. The default strategy routes each "
                            + "operation to `direct:` and its operationId, and applies missingOperation and mockIncludePattern. Set"
                            + " on the component, the one strategy is used by all its endpoints.",
              label = "consumer,advanced")
    private RestOpenapiProcessorStrategy restOpenapiProcessorStrategy;
    @Metadata(description = "Whether the producer sets useGlobalSslContextParameters on the HTTP component it delegates to "
                            + "(componentName), so that component uses the global SSLContextParameters of the CamelContext. Only "
                            + "applied when the producer creates that component: a component already in the CamelContext is not "
                            + "changed.",
              label = "security")
    private boolean useGlobalSslContextParameters;
    @Metadata(description = "The TLS configuration the producer sets on the HTTP component it delegates to (componentName). Only "
                            + "applied when the producer creates that component: a component already in the CamelContext is not "
                            + "changed (a WARN is logged), so configure TLS on that component instead. Not used to download the "
                            + "specification document.",
              label = "security")
    private SSLContextParameters sslContextParameters;

    public RestOpenApiComponent() {
    }

    public RestOpenApiComponent(final CamelContext context) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(final String uri, final String remaining, final Map<String, Object> parameters)
            throws Exception {
        RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(uri, remaining, this, parameters);
        endpoint.setApiContextPath(getApiContextPath());
        endpoint.setBasePath(getBasePath());
        endpoint.setBindingPackageScan(getBindingPackageScan());
        endpoint.setClientRequestValidation(isClientRequestValidation());
        endpoint.setClientResponseValidation(isClientResponseValidation());
        endpoint.setComponentName(getComponentName());
        endpoint.setConsumerComponentName(getConsumerComponentName());
        endpoint.setConsumes(getConsumes());
        if (getHost() != null) {
            endpoint.setHost(getHost());
        }
        endpoint.setProduces(getProduces());
        endpoint.setRequestValidationEnabled(isRequestValidationEnabled());
        if (getSpecificationUri() != null) {
            endpoint.setSpecificationUri(getSpecificationUri());
        }
        endpoint.setMissingOperation(getMissingOperation());
        endpoint.setMockIncludePattern(getMockIncludePattern());
        endpoint.setUnmatchedRequestHandling(getUnmatchedRequestHandling());
        endpoint.setExternalReferences(getExternalReferences());
        if (restOpenapiProcessorStrategy != null) {
            endpoint.setRestOpenapiProcessorStrategy(restOpenapiProcessorStrategy);
        } else {
            DefaultRestOpenapiProcessorStrategy perEndpoint = new DefaultRestOpenapiProcessorStrategy();
            CamelContextAware.trySetCamelContext(perEndpoint, getCamelContext());
            endpoint.setRestOpenapiProcessorStrategy(perEndpoint);
        }
        setProperties(endpoint, parameters);
        return endpoint;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (bindingPackageScan == null) {
            // prioritize use rest configuration
            String base = getCamelContext().getRestConfiguration().getBindingPackageScan();
            if (base == null) {
                // over general base package from camel context
                base = getCamelContext().getCamelContextExtension().getBasePackageScan();
            }
            bindingPackageScan = base;
        }
    }

    void startProcessorStrategy() {
        if (restOpenapiProcessorStrategy != null) {
            CamelContextAware.trySetCamelContext(restOpenapiProcessorStrategy, getCamelContext());
            ServiceHelper.startService(restOpenapiProcessorStrategy);
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        startProcessorStrategy();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(restOpenapiProcessorStrategy);
    }

    public String getBasePath() {
        return basePath;
    }

    public String getComponentName() {
        return componentName;
    }

    public String getConsumerComponentName() {
        return consumerComponentName;
    }

    public String getConsumes() {
        return consumes;
    }

    public String getHost() {
        return host;
    }

    public String getProduces() {
        return produces;
    }

    public String getSpecificationUri() {
        return specificationUri;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return useGlobalSslContextParameters;
    }

    public RestOpenapiProcessorStrategy getRestOpenapiProcessorStrategy() {
        return restOpenapiProcessorStrategy;
    }

    /**
     * A custom RestOpenapiProcessorStrategy, which checks the operations of the specification against the routes at
     * startup and processes the requests of each operation. The default strategy routes each operation to {@code
     * direct:} and its operationId, and applies missingOperation and mockIncludePattern. Set on the component, the one
     * strategy is used by all its endpoints.
     */
    public void setRestOpenapiProcessorStrategy(RestOpenapiProcessorStrategy restOpenapiProcessorStrategy) {
        this.restOpenapiProcessorStrategy = restOpenapiProcessorStrategy;
    }

    public String getMissingOperation() {
        return missingOperation;
    }

    /**
     * What the consumer does with the operations of the specification that have no route (with the default strategy, a
     * route from {@code direct:} and the operationId), checked at startup: fail fails the start, ignore logs a WARN and
     * answers their requests without a route (the response is the request message), and mock answers them with mock
     * data (see mockIncludePattern), else with the request message for PUT, POST, DELETE and PATCH, else with the
     * example of the 200 response in the specification, else with HTTP 204. When not set: mock with the dev profile,
     * else fail.
     */
    public void setMissingOperation(String missingOperation) {
        this.missingOperation = missingOperation;
    }

    public String getMockIncludePattern() {
        return mockIncludePattern;
    }

    /**
     * Ant-style patterns, separated by comma, of the mock data files for missingOperation=mock, such as
     * `classpath:camel-mock/**` or `file:mocks/**`. For a request of an operation without a route, the first file whose
     * path without extension ends with the request path is the response, with HTTP 200; when the request has a JSON or
     * XML Content-Type, only a .json or .xml file matches.
     */
    public void setMockIncludePattern(String mockIncludePattern) {
        this.mockIncludePattern = mockIncludePattern;
    }

    public String getApiContextPath() {
        return apiContextPath;
    }

    /**
     * The path, under the base path, where the consumer serves the specification document as it is (Content-Type
     * application/json, or text/yaml for a .yaml or .yml file), for example {@code api-doc}. The document is not served
     * when not set.
     */
    public void setApiContextPath(String apiContextPath) {
        this.apiContextPath = apiContextPath;
    }

    public String getUnmatchedRequestHandling() {
        return unmatchedRequestHandling;
    }

    /**
     * Who answers requests that match no operation in the OpenAPI specification: the HTTP layer (platform) or Camel via
     * the unmatched request handler (camel). Can be overridden in endpoint configuration.
     */
    public void setUnmatchedRequestHandling(String unmatchedRequestHandling) {
        this.unmatchedRequestHandling = unmatchedRequestHandling;
    }

    public String getExternalReferences() {
        return externalReferences;
    }

    /**
     * Which external references ($ref) the OpenAPI specification may use: all allows any reference, local allows
     * references to the classpath and the file system only, and none allows only references inside the document. A
     * reference the option does not allow fails the start. Can be overridden in endpoint configuration.
     */
    public void setExternalReferences(String externalReferences) {
        this.externalReferences = externalReferences;
    }

    /**
     * The base path of the API, for example {@code /v3}: the producer puts it before the path of the operation, and the
     * consumer serves the operations under it. When not set: the context path of the REST configuration, then the path
     * of the first servers URL in the specification, then {@code /}. The producer uses the path of the servers URL that
     * it takes the host from.
     */
    public void setBasePath(final String basePath) {
        this.basePath = basePath;
    }

    /**
     * Name of the component that sends the HTTP requests of the producer, which must implement RestProducerFactory,
     * such as http, vertx-http or undertow; it is looked up in the registry, then as a component. When not set: the
     * producerComponent of the REST configuration, then the first component in the CamelContext that implements
     * RestProducerFactory, then the only RestProducerFactory in the registry, then the first of http, vertx-http,
     * undertow and netty-http on the classpath.
     */
    public void setComponentName(final String componentName) {
        this.componentName = componentName;
    }

    /**
     * Name of the component that receives the HTTP requests of the consumer, which must implement
     * RestOpenApiConsumerFactory, such as platform-http; it is looked up in the registry, then as a component. When not
     * set: the first component in the CamelContext that implements RestOpenApiConsumerFactory, then platform-http if it
     * is on the classpath, then the only RestOpenApiConsumerFactory in the registry.
     */
    public void setConsumerComponentName(String consumerComponentName) {
        this.consumerComponentName = consumerComponentName;
    }

    /**
     * The media types the producer accepts in the response, which it sets as the Accept header when the message has
     * none, such as {@code application/json} or `application/json, application/xml;q=0.5` (RFC 7231). When not set: the
     * content types of the responses of the operation in the specification. The consumer does not use it.
     */
    public void setConsumes(final String consumes) {
        this.consumes = isMediaRange(consumes, "consumes");
    }

    /**
     * The scheme, host and optional port of the server the producer calls, in the form {@code
     * http[s]://hostname[:port]}. When not set: the first absolute URL of the servers of the operation, or else of the
     * specification (with the default values of the server variables), then the scheme, host and port of the REST
     * configuration, then the scheme, host and port of an http or https specificationUri. The producer fails to start
     * when none of them gives a host.
     */
    public void setHost(final String host) {
        this.host = isHostParam(host);
    }

    /**
     * The media type of the request body the producer sends, which it sets as the Content-Type header when the message
     * has none, such as {@code application/json}. When not set: {@code application/json} if the requestBody of the
     * operation in the specification has that content type, or else its first content type. The consumer does not use
     * it.
     */
    public void setProduces(final String produces) {
        this.produces = isMediaRange(produces, "produces");
    }

    /**
     * The OpenAPI 3.x specification document, JSON or YAML, by default {@code openapi.json} on the classpath. Use the
     * prefix classpath: (the default), file:, http: or https:, or another scheme of the Camel resource loader such as
     * ref:. The consumer and the producer load and parse the document (with the swagger-parser) when they are created.
     * A document over https is downloaded with the HttpURLConnection of the JDK, which uses the default trust store of
     * the JVM (the javax.net.ssl system properties), not sslContextParameters.
     */
    public void setSpecificationUri(String specificationUri) {
        this.specificationUri = specificationUri;
    }

    /**
     * The TLS configuration the producer sets on the HTTP component it delegates to (componentName). Only applied when
     * the producer creates that component: a component already in the CamelContext is not changed (a WARN is logged),
     * so configure TLS on that component instead. Not used to download the specification document.
     */
    public void setSslContextParameters(final SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    /**
     * Whether the producer sets useGlobalSslContextParameters on the HTTP component it delegates to (componentName), so
     * that component uses the global SSLContextParameters of the CamelContext. Only applied when the producer creates
     * that component: a component already in the CamelContext is not changed.
     */
    @Override
    public void setUseGlobalSslContextParameters(final boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    /**
     * Whether the producer checks the message against the operation in the specification before it sends the request:
     * the Content-Type header against the requestBody content types, that a required body is present and that a JSON
     * body parses, that the required query and path parameters have a value (a header, an exchange variable or an
     * endpoint parameter of that name), and that the required header parameters are headers. A failed check fails the
     * exchange with a RestOpenApiValidationException, and no request is sent. The body is not validated against its
     * schema.
     */
    public void setRequestValidationEnabled(boolean requestValidationEnabled) {
        this.requestValidationEnabled = requestValidationEnabled;
    }

    public boolean isRequestValidationEnabled() {
        return this.requestValidationEnabled;
    }

    public boolean isClientRequestValidation() {
        return clientRequestValidation;
    }

    /**
     * Whether the consumer checks each request against its operation in the specification: the Content-Type header
     * against the requestBody content types (else HTTP 415), the Accept header against the response content types
     * (406), the required query parameters, headers and request body (400), and that a JSON body parses (400). The body
     * is not validated against its schema. The clientRequestValidation option of the REST configuration turns it on
     * too.
     */
    public void setClientRequestValidation(boolean clientRequestValidation) {
        this.clientRequestValidation = clientRequestValidation;
    }

    public boolean isClientResponseValidation() {
        return clientResponseValidation;
    }

    /**
     * Whether the consumer checks the response of the route: a Content-Type that the specification does not list for
     * the response code, a missing required header, or a body with a JSON Content-Type that does not parse is answered
     * with HTTP 500. The clientResponseValidation option of the REST configuration turns it on too.
     */
    public void setClientResponseValidation(boolean clientResponseValidation) {
        this.clientResponseValidation = clientResponseValidation;
    }

    public String getBindingPackageScan() {
        return bindingPackageScan;
    }

    /**
     * Package names, separated by comma, to scan for the POJO classes the consumer binds the request and response
     * bodies to when the REST configuration has a binding mode: the class whose simple name is the schema name (or
     * title) of a JSON content, or the xml name of an XML content, of the operation. When not set: the
     * bindingPackageScan of the REST configuration, then the base package scan of the CamelContext.
     */
    public void setBindingPackageScan(String bindingPackageScan) {
        this.bindingPackageScan = bindingPackageScan;
    }
}
