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

import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.PathItem.HttpMethod;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityScheme.In;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import io.swagger.v3.parser.util.RemoteUrl;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.Ordered;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.platform.http.spi.PlatformHttpConsumerAware;
import org.apache.camel.component.rest.openapi.validator.DefaultRequestValidator;
import org.apache.camel.component.rest.openapi.validator.RequestValidator;
import org.apache.camel.component.rest.openapi.validator.RestOpenApiOperation;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.CamelInternalProcessorAdvice;
import org.apache.camel.spi.InternalProcessor;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestOpenApiConsumerFactory;
import org.apache.camel.spi.RouteTopologyTargets;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.processor.RestBindingAdvice;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.UnsafeUriCharactersEncoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.rest.openapi.RestOpenApiHelper.isHostParam;
import static org.apache.camel.util.ObjectHelper.isNotEmpty;
import static org.apache.camel.util.StringHelper.after;
import static org.apache.camel.util.StringHelper.before;

/**
 * Call the operations of a REST API described by an OpenAPI 3.x specification, or serve the operations of a
 * specification by routing each request to the route of its operationId.
 */
@UriEndpoint(firstVersion = "3.1.0", scheme = "rest-openapi", title = "REST OpenApi",
             syntax = "rest-openapi:specificationUri#operationId", category = { Category.REST, Category.API },
             headersClass = RestOpenApiConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.STREAM, Carrier.BYTES, Carrier.NULL, Carrier.MAP, Carrier.FILE },
                                   dependsOn = "consumerComponentName",
                                   description = "The request body as the HTTP consumer gives it (platform-http by default)."
                                                 + " With the json binding mode of the rest configuration, the object of the"
                                                 + " schema (bindingPackageScan), or a Map or a List"),
           consumerReply = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM },
                                     dependsOn = "consumerComponentName",
                                     description = "The response body as the HTTP consumer writes it. With the json binding"
                                                   + " mode of the rest configuration, any object, which the binding writes as"
                                                   + " JSON"),
           producerIn = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  dependsOn = "componentName",
                                  description = "The request body of the operation, which the http component sends: text,"
                                                + " bytes, a stream or a file. A Map or a List fails: marshal it first"),
           producerOut = @BodyType(value = { Carrier.BYTES, Carrier.STREAM, Carrier.NULL }, dependsOn = "componentName",
                                   description = "The response body, as the http component gives it: a byte array or the"
                                                 + " stream cache; null for a response without a body"))
public final class RestOpenApiEndpoint extends DefaultEndpoint implements RouteTopologyTargets {

    private static final Logger LOG = LoggerFactory.getLogger(RestOpenApiEndpoint.class);

    public static final String[] DEFAULT_REST_OPENAPI_CONSUMER_COMPONENTS
            = new String[] { "platform-http" };

    /**
     * Remaining parameters specified in the Endpoint URI.
     */
    Map<String, Object> parameters = Collections.emptyMap();

    @UriParam(description = "The base path of the API, for example `/v3`: the producer puts it before the path of the "
                            + "operation, and the consumer serves the operations under it. When not set: the component "
                            + "option, then the context path of the REST configuration, then the path of the first "
                            + "servers URL in the specification, then `/`. The producer uses the path of the servers URL "
                            + "that it takes the host from.",
              label = "common")
    private String basePath;
    @UriParam(description = "Name of the component that sends the HTTP requests of the producer, which must implement "
                            + "RestProducerFactory, such as http, vertx-http or undertow; it is looked up in the "
                            + "registry, then as a component. When not set: the component option, then the producerComponent of the"
                            + " REST configuration, then the first component in the CamelContext that implements "
                            + "RestProducerFactory, then the only RestProducerFactory in the registry, then the first of http, "
                            + "vertx-http, undertow and netty-http on the classpath.",
              label = "producer,advanced")
    private String componentName;
    @UriParam(description = "Name of the component that receives the HTTP requests of the consumer, which must implement "
                            + "RestOpenApiConsumerFactory, such as platform-http; it is looked up in the registry, then as a "
                            + "component. When not set: the component option, then the first component in the CamelContext that "
                            + "implements RestOpenApiConsumerFactory, then platform-http if it is on the classpath, then the only "
                            + "RestOpenApiConsumerFactory in the registry.",
              label = "consumer,advanced")
    private String consumerComponentName;
    @UriParam(description = "The scheme, host and optional port of the server the producer calls, in the form "
                            + "`http[s]://hostname[:port]`. When not set: the component option, then the first absolute "
                            + "URL of the servers of the operation, or else of the specification (with the default values "
                            + "of the server variables), then the scheme, host and port of the REST configuration, then "
                            + "the scheme, host and port of an http or https specificationUri. The producer fails to "
                            + "start when none of them gives a host.",
              label = "producer")
    private String host;
    @UriPath(description = "The operationId of the operation in the specification that the producer calls. Required for the "
                           + "producer, which fails to start when the specification has no such operation. The consumer does not "
                           + "use it: it serves all operations of the specification. In the URI it follows `#`, or stands alone "
                           + "when the path does not end with .json, .yaml or .yml.",
             label = "producer")
    private String operationId;
    @UriParam(description = "The media types the producer accepts in the response, which it sets as the Accept header when the "
                            + "message has none, such as `application/json` or `application/json, application/xml;q=0.5` (RFC "
                            + "7231). When not set: the component option, then the content types of the responses of the operation "
                            + "in the specification. The consumer does not use it.",
              label = "producer")
    private String consumes;
    @UriParam(description = "The media type of the request body the producer sends, which it sets as the Content-Type "
                            + "header when the message has none, such as `application/json`. When not set: the component "
                            + "option, then `application/json` if the requestBody of the operation in the specification "
                            + "has that content type, or else its first content type. The consumer does not use it.",
              label = "producer")
    private String produces;
    @UriPath(description = "The OpenAPI 3.x specification document, JSON or YAML, by default `openapi.json` on the classpath. "
                           + "Use the prefix classpath: (the default), file:, http: or https:, or another scheme of the Camel "
                           + "resource loader such as ref:. The consumer and the producer load and parse the document (with the "
                           + "swagger-parser) when they are created. A document over https is downloaded with the "
                           + "HttpURLConnection of the JDK, which uses the default trust store of the JVM (the javax.net.ssl "
                           + "system properties), not sslContextParameters.",
             defaultValue = RestOpenApiComponent.DEFAULT_SPECIFICATION_URI,
             defaultValueNote = "By default loads `openapi.json` file", label = "common")
    private String specificationUri;
    @Metadata(label = "consumer,advanced",
              description = "Package names, separated by comma, to scan for the POJO classes the consumer binds the request and "
                            + "response bodies to when the REST configuration has a binding mode: the class whose simple name is "
                            + "the schema name (or title) of a JSON content, or the xml name of an XML content, of the operation. "
                            + "When not set: the bindingPackageScan of the REST configuration, then the base package scan of the "
                            + "CamelContext.")
    private String bindingPackageScan;
    @UriParam(label = "consumer",
              description = "Whether the consumer checks each request against its operation in the specification: the "
                            + "Content-Type header against the requestBody content types (else HTTP 415), the Accept header against"
                            + " the response content types (406), the required query parameters, headers and request body (400), "
                            + "and that a JSON body parses (400). The body is not validated against its schema. The "
                            + "clientRequestValidation option of the REST configuration turns it on too.")
    private boolean clientRequestValidation;
    @UriParam(label = "consumer",
              description = "Whether the consumer checks the response of the route: a Content-Type that the "
                            + "specification does not list for the response code, a missing required header, or a body "
                            + "with a JSON Content-Type that does not parse is answered with HTTP 500. The "
                            + "clientResponseValidation option of the REST configuration turns it on too.")
    private boolean clientResponseValidation;
    @UriParam(label = "producer",
              description = "Whether the producer checks the message against the operation in the specification before it sends "
                            + "the request: the Content-Type header against the requestBody content types, that a required body is "
                            + "present and that a JSON body parses, that the required query and path parameters have a value (a "
                            + "header, an exchange variable or an endpoint parameter of that name), and that the required header "
                            + "parameters are headers. A failed check fails the exchange with a RestOpenApiValidationException, and"
                            + " no request is sent. The body is not validated against its schema.")
    private boolean requestValidationEnabled;
    @UriParam(description = "A custom RestOpenapiProcessorStrategy, which checks the operations of the specification against the "
                            + "routes at startup and processes the requests of each operation. The default strategy routes each "
                            + "operation to `direct:` and its operationId, and applies missingOperation and mockIncludePattern. "
                            + "Overrides the component option.",
              label = "consumer,advanced")
    private RestOpenapiProcessorStrategy restOpenapiProcessorStrategy;
    @UriParam(description = "What the consumer does with the operations of the specification that have no route (with the default"
                            + " strategy, a route from `direct:` and the operationId), checked at startup: fail fails the start, "
                            + "ignore logs a WARN and answers their requests without a route (the response is the request message),"
                            + " and mock answers them with mock data (see mockIncludePattern), else with the request message for "
                            + "PUT, POST, DELETE and PATCH, else with the example of the 200 response in the specification, else "
                            + "with HTTP 204. When not set: mock with the dev profile, else fail.",
              enums = "fail,ignore,mock", label = "consumer", defaultValue = "fail")
    private String missingOperation;
    @UriParam(description = "Ant-style patterns, separated by comma, of the mock data files for missingOperation=mock, such as "
                            + "`classpath:camel-mock/**` or `file:mocks/**`. For a request of an operation without a route, the "
                            + "first file whose path without extension ends with the request path is the response, with HTTP 200; "
                            + "when the request has a JSON or XML Content-Type, only a .json or .xml file matches.",
              label = "consumer,advanced", defaultValue = "classpath:camel-mock/**")
    private String mockIncludePattern;
    @UriParam(label = "consumer",
              description = "The path, under the base path, where the consumer serves the specification document as it is "
                            + "(Content-Type application/json, or text/yaml for a .yaml or .yml file), for example `api-doc`. The "
                            + "document is not served when not set.")
    private String apiContextPath;
    @UriParam(label = "consumer,advanced", defaultValue = "platform", enums = "platform,camel",
              description = "Who answers requests that match no operation in the OpenAPI specification: the HTTP layer"
                            + " (platform) or Camel via the unmatched request handler (camel).")
    private String unmatchedRequestHandling = "platform";
    @UriParam(label = "security", defaultValue = "all", enums = "all,local,none",
              description = "Which external references ($ref) the OpenAPI specification may use. The parser loads every"
                            + " external reference when the consumer or producer is created, from the classpath, the file"
                            + " system or over http(s). all allows any reference, local allows references to the classpath"
                            + " and the file system only, and none allows only references inside the document. A reference"
                            + " the option does not allow fails the start, before the parser loads anything. Overrides"
                            + " component configuration.")
    private String externalReferences = "all";
    @UriParam(label = "consumer,security", displayName = "OAuth Profile",
              description = "Name of the OAuth profile the consumer passes to its HTTP consumer component, which validates the "
                            + "Authorization: Bearer token of each request with it. The consumer fails to start when that component"
                            + " does not enforce the option (RestOpenApiConsumerFactory.supportsOAuthProfile(); platform-http "
                            + "does). Needs an OAuthTokenValidationFactory, for example from camel-oauth.")
    private String oauthProfile;

    private volatile RestOpenApiProcessor openApiProcessor;
    private volatile List<String> operationIds;

    public RestOpenApiEndpoint() {
        // help tooling instantiate endpoint
    }

    public RestOpenApiEndpoint(final String uri, final String remaining, final RestOpenApiComponent component,
                               final Map<String, Object> parameters) {
        super(uri, component);
        if (remaining.contains("#")) {
            operationId = after(remaining, "#");
            String spec = before(remaining, "#");
            if (spec != null && !spec.isEmpty()) {
                specificationUri = spec;
            }
        } else {
            if (remaining.endsWith(".json") || remaining.endsWith(".yaml") || remaining.endsWith(".yml")) {
                specificationUri = remaining;
            } else {
                operationId = remaining;
            }
        }
        if (specificationUri == null) {
            specificationUri = component.getSpecificationUri();
        }
        if (specificationUri == null) {
            specificationUri = RestOpenApiComponent.DEFAULT_SPECIFICATION_URI;
        }
        this.parameters = parameters;
        setExchangePattern(ExchangePattern.InOut);
    }

    @Override
    public RestOpenApiComponent getComponent() {
        return (RestOpenApiComponent) super.getComponent();
    }

    /**
     * The endpoints that the operations of the specification are sent to, for the route topology.
     */
    @Override
    public Collection<String> getRouteTopologyTargets() {
        RestOpenapiProcessorStrategy strategy = restOpenapiProcessorStrategy;
        if (strategy == null && getComponent() != null) {
            strategy = getComponent().getRestOpenapiProcessorStrategy();
        }
        if (strategy == null) {
            strategy = new DefaultRestOpenapiProcessorStrategy();
        }
        List<String> ids = operationIds;
        if (ids == null) {
            // the consumer is not created yet
            try {
                ids = operationIds(loadSpecificationFrom(getCamelContext(), specificationUri, externalReferences));
                operationIds = ids;
            } catch (Exception e) {
                LOG.debug("Cannot read the operations of {} due to {}. This exception is ignored.", specificationUri,
                        e.getMessage(), e);
                return List.of();
            }
        }
        return ids.stream().map(strategy::getOperationEndpointUri).filter(Objects::nonNull).toList();
    }

    private static List<String> operationIds(OpenAPI doc) {
        List<String> answer = new ArrayList<>();
        if (doc.getPaths() != null) {
            doc.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> answer.add(
                    operation.getOperationId() != null
                            ? operation.getOperationId() : RestOpenApiHelper.generateOperationId(path, method))));
        }
        return answer;
    }

    @Override
    public Consumer createConsumer(final Processor processor) throws Exception {
        OpenAPI doc = loadSpecificationFrom(getCamelContext(), specificationUri, externalReferences);
        String path = determineBasePath(doc);
        operationIds = operationIds(doc);

        RestOpenapiProcessorStrategy strategy = this.restOpenapiProcessorStrategy;
        RestOpenApiComponent component = getComponent();
        boolean sharedWithComponent = component != null && strategy != null
                && strategy == component.getRestOpenapiProcessorStrategy();
        if (sharedWithComponent) {
            // started in component doStart, unless it was set after the component started
            component.startProcessorStrategy();
        } else if (strategy == null) {
            DefaultRestOpenapiProcessorStrategy perEndpoint = new DefaultRestOpenapiProcessorStrategy();
            CamelContextAware.trySetCamelContext(perEndpoint, getCamelContext());
            strategy = perEndpoint;
        }

        RestOpenApiProcessor openApiProcessor
                = new RestOpenApiProcessor(this, doc, path, apiContextPath, strategy, !sharedWithComponent);
        CamelContextAware.trySetCamelContext(openApiProcessor, getCamelContext());
        // the consumer is created again when the route is restarted, so release what the previous one started
        ServiceHelper.stopService(this.openApiProcessor);
        this.openApiProcessor = openApiProcessor;

        // use an advice to call the processor that is responsible for routing to the route that matches the
        // operation id, and also do validation of the incoming request
        // the camel route is invoked AFTER the rest-dsl is complete
        if (processor instanceof InternalProcessor ip) {
            // remove existing rest binding advice because RestOpenApiProcessorAdvice has its own binding
            RestBindingAdvice advice = ip.getAdvice(RestBindingAdvice.class);
            if (advice != null) {
                ip.removeAdvice(advice);
            }
            // remove the advice from a previous start of the route, as the consumer is created again when restarted
            RestOpenApiProcessorAdvice existing = ip.getAdvice(RestOpenApiProcessorAdvice.class);
            if (existing != null) {
                ip.removeAdvice(existing);
            }
            ip.addAdvice(new RestOpenApiProcessorAdvice(openApiProcessor));
        }

        Consumer consumer = createConsumerFor(path, openApiProcessor, processor);
        openApiProcessor.setConsumer(consumer);
        if (consumer instanceof PlatformHttpConsumerAware phca) {
            phca.registerAfterConfigured(openApiProcessor);
        }
        return consumer;
    }

    private Consumer createConsumerFor(String basePath, RestOpenApiProcessor openApiProcessor, Processor processor)
            throws Exception {
        RestOpenApiConsumerFactory factory = null;
        String cname = null;
        if (getConsumerComponentName() != null) {
            Object comp = getCamelContext().getRegistry().lookupByName(getConsumerComponentName());
            if (comp instanceof RestOpenApiConsumerFactory) {
                factory = (RestOpenApiConsumerFactory) comp;
            } else {
                comp = getCamelContext().getComponent(getConsumerComponentName());
                if (comp instanceof RestOpenApiConsumerFactory) {
                    factory = (RestOpenApiConsumerFactory) comp;
                }
            }

            if (factory == null) {
                if (comp != null) {
                    throw new IllegalArgumentException(
                            "Component " + getConsumerComponentName() + " is not a RestOpenApiConsumerFactory");
                } else {
                    throw new NoSuchBeanException(getConsumerComponentName(), RestOpenApiConsumerFactory.class.getName());
                }
            }
            cname = getConsumerComponentName();
        }

        // try all components
        if (factory == null) {
            for (String name : getCamelContext().getComponentNames()) {
                Component comp = getCamelContext().getComponent(name);
                if (comp instanceof RestOpenApiConsumerFactory) {
                    factory = (RestOpenApiConsumerFactory) comp;
                    cname = name;
                    break;
                }
            }
        }

        // favour using platform-http if available on classpath
        if (factory == null) {
            Object comp = getCamelContext().getComponent("platform-http", true);
            if (comp instanceof RestOpenApiConsumerFactory) {
                factory = (RestOpenApiConsumerFactory) comp;
                LOG.debug("Auto discovered platform-http as RestConsumerFactory");
            }
        }

        // lookup in registry
        if (factory == null) {
            Set<RestOpenApiConsumerFactory> factories
                    = getCamelContext().getRegistry().findByType(RestOpenApiConsumerFactory.class);
            if (factories != null && factories.size() == 1) {
                factory = factories.iterator().next();
            }
        }

        // no explicit factory found then try to see if we can find any of the default rest consumer components
        // and there must only be exactly one so we safely can pick this one
        if (factory == null) {
            RestOpenApiConsumerFactory found = null;
            String foundName = null;
            for (String name : DEFAULT_REST_OPENAPI_CONSUMER_COMPONENTS) {
                Object comp = getCamelContext().getComponent(name, true);
                if (comp instanceof RestOpenApiConsumerFactory) {
                    if (found == null) {
                        found = (RestOpenApiConsumerFactory) comp;
                        foundName = name;
                    } else {
                        throw new IllegalArgumentException(
                                "Multiple RestOpenApiConsumerFactory found on classpath. Configure explicit which component to use");
                    }
                }
            }
            if (found != null) {
                LOG.debug("Auto discovered {} as RestOpenApiConsumerFactory", foundName);
                factory = found;
            }
        }

        if (factory != null) {
            // fail closed: never start an unprotected consumer when oauthProfile is configured but the
            // delegate factory does not declare that its consumers enforce it
            if (isNotEmpty(oauthProfile) && !factory.supportsOAuthProfile()) {
                throw new IllegalArgumentException(
                        "The oauthProfile option is not supported by the resolved RestOpenApiConsumerFactory ("
                                                   + factory.getClass().getName()
                                                   + "); select a consumer component that enforces oauthProfile");
            }
            RestConfiguration config = CamelContextHelper.getRestConfiguration(getCamelContext(), cname);
            Map<String, Object> copy = new HashMap<>(parameters); // defensive copy of the parameters
            // pass oauthProfile to the delegate consumer, which is responsible for enforcing it
            if (isNotEmpty(oauthProfile)) {
                copy.put("oauthProfile", oauthProfile);
            }
            // forwards unmatchedRequestHandling to the platform-http delegate, which uses the option (Vert.x
            // runtime) to register a catch-all route when Camel should answer unmatched requests
            if ("camel".equalsIgnoreCase(unmatchedRequestHandling)) {
                copy.put("unmatchedRequestHandling", unmatchedRequestHandling);
            }
            // avoid duplicate context-path
            if (basePath.equals(config.getContextPath())) {
                basePath = "";
            }
            Consumer consumer = factory.createConsumer(getCamelContext(), processor, basePath, config, copy);
            if (consumer instanceof PlatformHttpConsumerAware phca) {
                openApiProcessor.setPlatformHttpConsumer(phca);
            }
            configureConsumer(consumer);
            return consumer;
        } else {
            throw new IllegalStateException("Cannot find RestOpenApiConsumerFactory in Registry or as a Component to use");
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        final CamelContext camelContext = getCamelContext();
        final OpenAPI openapiDoc = loadSpecificationFrom(camelContext, specificationUri, externalReferences);
        final Paths paths = openapiDoc.getPaths();

        for (final Entry<String, PathItem> pathEntry : paths.entrySet()) {
            final PathItem path = pathEntry.getValue();
            Map<PathItem.HttpMethod, Operation> operationMap = path.readOperationsMap();
            final Optional<Entry<PathItem.HttpMethod, Operation>> maybeOperationEntry = operationMap.entrySet()
                    .stream().filter(operationEntry -> operationId.equals(operationEntry.getValue().getOperationId()))
                    .findAny();

            if (maybeOperationEntry.isPresent()) {
                final Entry<PathItem.HttpMethod, Operation> operationEntry = maybeOperationEntry.get();
                final Operation operation = operationEntry.getValue();
                Map<String, Parameter> pathParameters;
                if (operation.getParameters() != null) {
                    pathParameters = operation.getParameters().stream()
                            .filter(p -> "path".equals(p.getIn()))
                            .collect(Collectors.toMap(Parameter::getName, Function.identity()));
                } else {
                    pathParameters = new HashMap<>();
                }
                final String uriTemplate = resolveUri(pathEntry.getKey(), pathParameters);
                final HttpMethod httpMethod = operationEntry.getKey();
                final String method = httpMethod.name();
                return createProducerFor(openapiDoc, operation, method, uriTemplate);
            }
        }

        final String supportedOperations = paths.values().stream().flatMap(p -> p.readOperations().stream())
                .map(Operation::getOperationId).collect(Collectors.joining(", "));

        throw new IllegalArgumentException(
                "The specified operation with ID: `" + operationId
                                           + "` cannot be found in the OpenApi specification loaded from `" + specificationUri
                                           + "`. Operations defined in the specification are: " + supportedOperations);
    }

    RestOpenApiProcessor getOpenApiProcessor() {
        return openApiProcessor;
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(openApiProcessor);
        openApiProcessor = null;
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

    public String getOperationId() {
        return operationId;
    }

    public String getProduces() {
        return produces;
    }

    public String getSpecificationUri() {
        return specificationUri;
    }

    @Override
    public boolean isLenientProperties() {
        return true;
    }

    /**
     * The base path of the API, for example {@code /v3}: the producer puts it before the path of the operation, and the
     * consumer serves the operations under it. When not set: the component option, then the context path of the REST
     * configuration, then the path of the first servers URL in the specification, then {@code /}. The producer uses the
     * path of the servers URL that it takes the host from.
     */
    public void setBasePath(final String basePath) {
        this.basePath = basePath;
    }

    /**
     * Name of the component that sends the HTTP requests of the producer, which must implement RestProducerFactory,
     * such as http, vertx-http or undertow; it is looked up in the registry, then as a component. When not set: the
     * component option, then the producerComponent of the REST configuration, then the first component in the
     * CamelContext that implements RestProducerFactory, then the only RestProducerFactory in the registry, then the
     * first of http, vertx-http, undertow and netty-http on the classpath.
     */
    public void setComponentName(final String componentName) {
        this.componentName = componentName;
    }

    /**
     * Name of the component that receives the HTTP requests of the consumer, which must implement
     * RestOpenApiConsumerFactory, such as platform-http; it is looked up in the registry, then as a component. When not
     * set: the component option, then the first component in the CamelContext that implements
     * RestOpenApiConsumerFactory, then platform-http if it is on the classpath, then the only
     * RestOpenApiConsumerFactory in the registry.
     */
    public void setConsumerComponentName(String consumerComponentName) {
        this.consumerComponentName = consumerComponentName;
    }

    /**
     * The media types the producer accepts in the response, which it sets as the Accept header when the message has
     * none, such as {@code application/json} or `application/json, application/xml;q=0.5` (RFC 7231). When not set: the
     * component option, then the content types of the responses of the operation in the specification. The consumer
     * does not use it.
     */
    public void setConsumes(final String consumes) {
        this.consumes = consumes;
    }

    /**
     * The scheme, host and optional port of the server the producer calls, in the form {@code
     * http[s]://hostname[:port]}. When not set: the component option, then the first absolute URL of the servers of the
     * operation, or else of the specification (with the default values of the server variables), then the scheme, host
     * and port of the REST configuration, then the scheme, host and port of an http or https specificationUri. The
     * producer fails to start when none of them gives a host.
     */
    public void setHost(final String host) {
        this.host = isHostParam(host);
    }

    /**
     * The operationId of the operation in the specification that the producer calls. Required for the producer, which
     * fails to start when the specification has no such operation. The consumer does not use it: it serves all
     * operations of the specification. In the URI it follows {@code #}, or stands alone when the path does not end with
     * .json, .yaml or .yml.
     */
    public void setOperationId(final String operationId) {
        this.operationId = operationId;
    }

    /**
     * The media type of the request body the producer sends, which it sets as the Content-Type header when the message
     * has none, such as {@code application/json}. When not set: the component option, then {@code application/json} if
     * the requestBody of the operation in the specification has that content type, or else its first content type. The
     * consumer does not use it.
     */
    public void setProduces(final String produces) {
        this.produces = produces;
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
        return requestValidationEnabled;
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

    public RestOpenapiProcessorStrategy getRestOpenapiProcessorStrategy() {
        return restOpenapiProcessorStrategy;
    }

    /**
     * A custom RestOpenapiProcessorStrategy, which checks the operations of the specification against the routes at
     * startup and processes the requests of each operation. The default strategy routes each operation to {@code
     * direct:} and its operationId, and applies missingOperation and mockIncludePattern. Overrides the component
     * option.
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

    /**
     * Ant-style patterns, separated by comma, of the mock data files for missingOperation=mock, such as
     * `classpath:camel-mock/**` or `file:mocks/**`. For a request of an operation without a route, the first file whose
     * path without extension ends with the request path is the response, with HTTP 200; when the request has a JSON or
     * XML Content-Type, only a .json or .xml file matches.
     */
    public void setMockIncludePattern(String mockIncludePattern) {
        this.mockIncludePattern = mockIncludePattern;
    }

    public String getMockIncludePattern() {
        return mockIncludePattern;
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
     * the unmatched request handler (camel).
     */
    public void setUnmatchedRequestHandling(String unmatchedRequestHandling) {
        this.unmatchedRequestHandling = unmatchedRequestHandling;
    }

    public String getExternalReferences() {
        return externalReferences;
    }

    /**
     * Which external references ($ref) the OpenAPI specification may use. The parser loads every external reference
     * when the consumer or producer is created, from the classpath, the file system or over http(s). all allows any
     * reference, local allows references to the classpath and the file system only, and none allows only references
     * inside the document. A reference the option does not allow fails the start, before the parser loads anything.
     * Overrides component configuration.
     */
    public void setExternalReferences(String externalReferences) {
        this.externalReferences = externalReferences;
    }

    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * Name of the OAuth profile the consumer passes to its HTTP consumer component, which validates the Authorization:
     * Bearer token of each request with it. The consumer fails to start when that component does not enforce the option
     * (RestOpenApiConsumerFactory.supportsOAuthProfile(); platform-http does). Needs an OAuthTokenValidationFactory,
     * for example from camel-oauth.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }

    public String getBindingPackageScan() {
        return bindingPackageScan;
    }

    public void setBindingPackageScan(String bindingPackageScan) {
        this.bindingPackageScan = bindingPackageScan;
    }

    Producer createProducerFor(
            final OpenAPI openapi, final Operation operation, final String method,
            final String uriTemplate)
            throws Exception {

        CamelContext camelContext = getCamelContext();

        Map<String, Object> params = determineEndpointParameters(openapi, operation);
        boolean hasHost = params.containsKey("host");
        String basePath = determineBasePath(openapi, operation);
        String componentEndpointUri = "rest:" + method + ":" + basePath + ":" + uriTemplate;

        // include all distinguishing options in the URI so each unique combination
        // gets its own cached endpoint and avoids cross-contamination (CAMEL-24113)
        StringBuilder query = new StringBuilder();
        if (hasHost) {
            query.append("host=").append(params.get("host"));
        }
        if (params.containsKey("producerComponentName")) {
            if (!query.isEmpty()) {
                query.append('&');
            }
            query.append("producerComponentName=").append(params.get("producerComponentName"));
        }
        if (params.containsKey("consumes")) {
            if (!query.isEmpty()) {
                query.append('&');
            }
            query.append("consumes=").append(params.get("consumes"));
        }
        if (params.containsKey("produces")) {
            if (!query.isEmpty()) {
                query.append('&');
            }
            query.append("produces=").append(params.get("produces"));
        }
        if (params.containsKey("queryParameters")) {
            if (!query.isEmpty()) {
                query.append('&');
            }
            query.append("queryParameters=")
                    .append(UnsafeUriCharactersEncoder.encode(params.get("queryParameters").toString()));
        }
        if (!query.isEmpty()) {
            componentEndpointUri += "?" + query;
        }

        Endpoint endpoint = camelContext.getEndpoint(componentEndpointUri);
        // let the rest endpoint configure itself
        endpoint.configureProperties(params);

        RequestValidator requestValidator = null;
        if (requestValidationEnabled) {
            requestValidator = configureRequestValidator(openapi, operation, method, uriTemplate);
        }

        // if there is a host then we should use this hardcoded host instead of any Header that may have an existing
        // Host header from some other HTTP input, and if so then lets remove it
        return new RestOpenApiProducer(endpoint.createProducer(), hasHost, requestValidator);
    }

    String determineBasePath(final OpenAPI openapi) {
        return determineBasePath(openapi, null);
    }

    /**
     * @param operation the operation that the producer calls, or {@code null} for the consumer
     */
    String determineBasePath(final OpenAPI openapi, final Operation operation) {
        if (isNotEmpty(basePath)) {
            return basePath;
        }

        final String componentBasePath = getComponent().getBasePath();
        if (isNotEmpty(componentBasePath)) {
            return componentBasePath;
        }

        final CamelContext camelContext = getCamelContext();
        final RestConfiguration restConfiguration
                = CamelContextHelper.getRestConfiguration(camelContext, null, determineComponentName());
        final String restConfigurationBasePath = restConfiguration.getContextPath();
        if (isNotEmpty(restConfigurationBasePath)) {
            return restConfigurationBasePath;
        }

        // the producer takes the host and the base path from the same server
        if (operation != null) {
            final URI server = determineServer(openapi, operation);
            if (server != null) {
                return RestOpenApiHelper.getBasePath(server);
            }
        }

        // Only fall back to DEFAULT_BASE_PATH when there are no servers entries at all.
        // When servers are present but the URL has no path, getBasePathFromOpenApi returns ""
        // which isNotEmpty() would wrongly treat as absent — so we use != null here.
        if (openapi != null && openapi.getServers() != null && !openapi.getServers().isEmpty()) {
            final String specificationBasePath = RestOpenApiHelper.getBasePathFromOpenApi(openapi);
            if (specificationBasePath != null) {
                return specificationBasePath;
            }
        }

        return RestOpenApiComponent.DEFAULT_BASE_PATH;
    }

    String determineComponentName() {
        return Optional.ofNullable(componentName).orElse(getComponent().getComponentName());
    }

    Map<String, Object> determineEndpointParameters(final OpenAPI openapi, final Operation operation) {
        final Map<String, Object> parameters = new HashMap<>();

        final String componentName = determineComponentName();
        if (componentName != null) {
            parameters.put("producerComponentName", componentName);
        }

        final String host = determineHost(openapi, operation);
        if (host != null) {
            parameters.put("host", host);
        }

        final RestOpenApiComponent component = getComponent();

        // what we consume is what the API defined by OpenApi specification
        // produces
        List<String> specificationLevelConsumers = new ArrayList<>();
        Set<String> operationLevelConsumers = new HashSet<>();
        if (operation.getResponses() != null) {
            for (ApiResponse response : operation.getResponses().values()) {
                if (response.getContent() != null) {
                    operationLevelConsumers.addAll(response.getContent().keySet());
                }
            }
        }

        final String determinedConsumes = determineOption(specificationLevelConsumers, operationLevelConsumers,
                component.getConsumes(), consumes);

        if (isNotEmpty(determinedConsumes)) {
            parameters.put("consumes", determinedConsumes);
        }

        // what we produce is what the API defined by OpenApi specification consumes
        List<String> specificationLevelProducers = new ArrayList<>();
        Set<String> operationLevelProducers = new HashSet<>();
        if (operation.getRequestBody() != null && operation.getRequestBody().getContent() != null) {
            String contentType = selectRequestContentType(operation.getRequestBody().getContent().keySet());
            if (contentType != null) {
                operationLevelProducers.add(contentType);
            }
        }

        final String determinedProducers = determineOption(specificationLevelProducers, operationLevelProducers,
                component.getProduces(), produces);

        if (isNotEmpty(determinedProducers)) {
            parameters.put("produces", determinedProducers);
        }

        final String queryParameters = determineQueryParameters(openapi, operation).map(this::queryParameter)
                .collect(Collectors.joining("&"));
        if (isNotEmpty(queryParameters)) {
            parameters.put("queryParameters", queryParameters);
        }

        // pass properties that might be applied if the delegate component is
        // created, i.e. if it's not
        // present in the Camel Context already
        final Map<String, Object> componentParameters = new HashMap<>();

        if (component.isUseGlobalSslContextParameters()) {
            // by default it's false
            componentParameters.put("useGlobalSslContextParameters", component.isUseGlobalSslContextParameters());
        }
        if (component.getSslContextParameters() != null) {
            componentParameters.put("sslContextParameters", component.getSslContextParameters());
        }

        final Map<Object, Object> nestedParameters = new HashMap<>();
        if (!componentParameters.isEmpty()) {
            nestedParameters.put("component", componentParameters);
        }

        // Add rest endpoint parameters
        if (this.parameters != null) {
            if (operation.getParameters() != null) {
                for (Map.Entry<String, Object> entry : this.parameters.entrySet()) {
                    // skip parameters that are part of the operation as path as otherwise
                    // it will be duplicated as query parameter as well
                    boolean clash = operation.getParameters().stream()
                            .anyMatch(p -> "path".equals(p.getIn()) && entry.getKey().equals(p.getName()));
                    if (!clash) {
                        nestedParameters.put(entry.getKey(), entry.getValue());
                    }
                }
            } else {
                nestedParameters.putAll(this.parameters);
            }
        }

        if (!nestedParameters.isEmpty()) {
            // we're trying to set RestEndpoint.parameters['component']
            parameters.put("parameters", nestedParameters);
        }

        return parameters;
    }

    String determineHost(final OpenAPI openApi, Operation operation) {
        if (isNotEmpty(host)) {
            return host;
        }

        final String componentHost = getComponent().getHost();
        if (isNotEmpty(componentHost)) {
            return componentHost;
        }

        final URI server = determineServer(openApi, operation);
        if (server != null && isNotEmpty(server.getScheme()) && isNotEmpty(server.getHost())) {
            int port = server.getPort();
            return server.getScheme() + "://" + server.getHost() + (port > 0 ? ":" + port : "");
        }

        final CamelContext camelContext = getCamelContext();
        final RestConfiguration globalRestConfiguration
                = CamelContextHelper.getRestConfiguration(camelContext, null, determineComponentName());
        final String globalConfigurationHost = hostFrom(globalRestConfiguration);

        if (globalConfigurationHost != null) {
            return globalConfigurationHost;
        }

        try {
            final URI uri = new URI(specificationUri);
            final String specificationScheme = uri.getScheme();
            // Perform a case-insensitive "startsWith" check that works for different locales
            String prefix = "http";
            if (uri.isAbsolute() && specificationScheme.regionMatches(true, 0, prefix, 0, prefix.length())) {
                return new URI(
                        uri.getScheme(), uri.getUserInfo(), uri.getHost(),
                        uri.getPort(), null, null, null).toString();
            }
        } catch (Exception e) {
            throw new IllegalStateException("Unable to create a new URI from: " + specificationUri, e);
        }

        throw new IllegalStateException(
                "Unable to determine destination host for requests. The OpenAPI specification"
                                        + " does not specify `scheme` and `host` parameters, the specification URI is not absolute with `http` or"
                                        + " `https` scheme, and no RestConfigurations configured with `scheme`, `host` and `port` were found for `"
                                        + (determineComponentName() != null ? determineComponentName() : "default")
                                        + "` component and there is no global RestConfiguration with those properties");
    }

    /**
     * The URL of the server that the operation is called on, which gives both the host and the base path. The servers
     * of the operation replace the ones of the specification, and a relative URL is on the host of the specification.
     */
    private static URI determineServer(OpenAPI openApi, Operation operation) {
        final URI server = RestOpenApiHelper.getProducerServerUri(openApi.getServers());
        final URI operationServer = RestOpenApiHelper.getProducerServerUri(operation.getServers());
        if (operationServer == null) {
            return server;
        }
        return server != null ? server.resolve(operationServer) : operationServer;
    }

    /**
     * Selects the content type of the request body, as only one can be sent: application/json if the operation accepts
     * it, or else the first one that is not a media range (such as application/*).
     */
    private static String selectRequestContentType(Set<String> contentTypes) {
        String answer = null;
        for (String contentType : contentTypes) {
            if ("application/json".equalsIgnoreCase(before(contentType, ";", contentType).trim())) {
                return contentType;
            }
            if (answer == null || answer.contains("*") && !contentType.contains("*")) {
                answer = contentType;
            }
        }
        return answer;
    }

    String literalPathParameterValue(final Parameter parameter) {
        final String name = parameter.getName();
        final String valueStr = String.valueOf(parameters.get(name));
        return UnsafeUriCharactersEncoder.encode(valueStr);
    }

    String literalQueryParameterValue(final Parameter parameter) {
        final String name = parameter.getName();
        final String valueStr = String.valueOf(parameters.get(name));
        final String encoded = UnsafeUriCharactersEncoder.encode(valueStr);
        return name + "=" + encoded;
    }

    String queryParameter(final Parameter parameter) {
        final String name = parameter.getName();
        if (ObjectHelper.isEmpty(name)) {
            return "";
        }

        if (parameters.containsKey(name)) {
            return literalQueryParameterValue(parameter);
        }
        return queryParameterExpression(parameter);
    }

    String resolveUri(final String uriTemplate, final Map<String, Parameter> pathParameters) {
        if (pathParameters.isEmpty()) {
            return uriTemplate;
        }

        int start = uriTemplate.indexOf('{');
        if (start == -1) {
            return uriTemplate;
        }

        int pos = 0;
        final StringBuilder resolved = new StringBuilder(uriTemplate.length() * 2);
        while (start != -1) {
            resolved.append(uriTemplate, pos, start);

            final int end = uriTemplate.indexOf('}', start);
            final String name = uriTemplate.substring(start + 1, end);

            if (parameters.containsKey(name)) {
                final Parameter parameter = pathParameters.get(name);
                final Object value = literalPathParameterValue(parameter);
                resolved.append(value);
            } else {
                resolved.append('{').append(name).append('}');
            }

            pos = end + 1;
            start = uriTemplate.indexOf('{', pos);
        }

        if (pos < uriTemplate.length()) {
            resolved.append(uriTemplate, pos, uriTemplate.length());
        }

        return resolved.toString();
    }

    private RequestValidator configureRequestValidator(
            OpenAPI openAPI, Operation operation, String method, String uriTemplate) {
        DefaultRequestValidator answer = new DefaultRequestValidator();
        answer.setOperation(new RestOpenApiOperation(operation, method, uriTemplate));
        answer.setEndpointParameters(parameters);
        return answer;
    }

    static String determineOption(
            final List<String> specificationLevel, final Set<String> operationLevel,
            final String componentLevel, final String endpointLevel) {
        if (isNotEmpty(endpointLevel)) {
            return endpointLevel;
        }

        if (isNotEmpty(componentLevel)) {
            return componentLevel;
        }

        if (operationLevel != null && !operationLevel.isEmpty()) {
            return String.join(", ", operationLevel);
        }

        if (specificationLevel != null && !specificationLevel.isEmpty()) {
            return String.join(", ", specificationLevel);
        }

        return null;
    }

    static Stream<Parameter> determineQueryParameters(final OpenAPI openApi, final Operation operation) {
        final List<SecurityRequirement> securityRequirements = operation.getSecurity();
        final List<Parameter> securityQueryParameters = new ArrayList<>();
        if (securityRequirements != null) {
            final Map<String, SecurityScheme> securityDefinitions = openApi.getComponents().getSecuritySchemes();

            for (final Map<String, List<String>> securityRequirement : securityRequirements) {
                for (final String securityRequirementName : securityRequirement.keySet()) {
                    final SecurityScheme securitySchemeDefinition = securityDefinitions
                            .get(securityRequirementName);
                    if (In.QUERY.equals(securitySchemeDefinition.getIn())) {
                        securityQueryParameters.add(new Parameter().name(securitySchemeDefinition.getName())
                                .required(true).description(securitySchemeDefinition.getDescription()));
                        // Not needed to set schema or style?
                    }
                }
            }
        }

        if (operation.getParameters() != null) {
            return Stream.concat(securityQueryParameters.stream(),
                    operation.getParameters().stream().filter(p -> "query".equals(p.getIn())));
        } else {
            return securityQueryParameters.stream();
        }
    }

    static String hostFrom(final RestConfiguration restConfiguration) {
        if (restConfiguration == null) {
            return null;
        }

        final String scheme = restConfiguration.getScheme();
        final String host = restConfiguration.getHost();
        final int port = restConfiguration.getPort();

        if (scheme == null || host == null) {
            return null;
        }

        final StringBuilder answer = new StringBuilder(scheme).append("://").append(host);
        if (port > 0 && !("http".equalsIgnoreCase(scheme) && port == 80)
                && !("https".equalsIgnoreCase(scheme) && port == 443)) {
            answer.append(':').append(port);
        }

        return answer.toString();
    }

    /**
     * Loads the OpenApi definition model from the given path. This delegates directly to the OpenAPI parser. If the
     * specification can't be read there is no OpenAPI object in the result. The problems the parser reports are logged
     * as a warning, because the parser ignores the parts it cannot read, such as a path nested inside another path.
     *
     * @param  uri          the specification uri
     * @param  camelContext context to use
     * @return              the specification
     */
    static OpenAPI loadSpecificationFrom(final CamelContext camelContext, final String uri) {
        return loadSpecificationFrom(camelContext, uri, OpenApiExternalReferences.ALL);
    }

    /**
     * Loads the OpenApi definition model from the given path, after checking its references against the
     * externalReferences option. The parser resolves every external reference of the specification, so a reference the
     * option does not allow fails the load before the parser runs.
     *
     * @param  camelContext       context to use
     * @param  uri                the specification uri
     * @param  externalReferences the externalReferences option: all, local or none
     * @return                    the specification
     */
    static OpenAPI loadSpecificationFrom(
            final CamelContext camelContext, final String uri, final String externalReferences) {
        final String policy = OpenApiExternalReferences.policy(externalReferences);

        String location = null;
        String content = null;
        InputStream is = null;
        try {
            Resource resource = ResourceHelper.resolveMandatoryResource(camelContext, uri);
            if (resource.getScheme().startsWith("http")) {
                location = resource.getURI().toString();
                if (!OpenApiExternalReferences.ALL.equals(policy)) {
                    // read the document as the parser would, to check its references before the parser resolves them
                    content = RemoteUrl.urlToString(location, Collections.emptyList());
                }
            } else {
                is = resource.getInputStream();
                if (is != null) {
                    content = IOHelper.loadText(is);
                }
            }
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Failed to load OpenAPI specification from: " + uri, e);
        } finally {
            IOHelper.close(is);
        }
        if (content != null) {
            OpenApiExternalReferences.check(policy, content, uri, location != null);
        }

        final OpenAPIV3Parser openApiParser = new OpenAPIV3Parser();
        final ParseOptions options = new ParseOptions();
        options.setResolveFully(true);
        List<String> messages = null;
        try {
            SwaggerParseResult openApi = null;
            if (location != null && content != null) {
                openApi = openApiParser.readContents(content, null, options, location);
            } else if (location != null) {
                openApi = openApiParser.readLocation(location, null, options);
            } else if (content != null) {
                openApi = openApiParser.readContents(content, null, options);
            }
            if (openApi != null) {
                messages = openApi.getMessages();
                if (openApi.getOpenAPI() != null) {
                    if (messages != null && !messages.isEmpty()) {
                        LOG.warn(
                                "The OpenAPI specification {} has problems, and the parser ignores the parts it cannot read: {}",
                                uri, String.join("; ", messages));
                    }
                    return openApi.getOpenAPI();
                }
            }
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Failed to load OpenAPI specification from: " + uri, e);
        }

        throw new IllegalArgumentException(
                "Could not deserialize OpenAPI specification from: " + uri
                                           + (messages != null && !messages.isEmpty()
                                                   ? " (" + String.join("; ", messages) + ")" : ""));
    }

    static String pickBestScheme(final String specificationScheme, final List<String> schemes) {
        if (schemes != null && !schemes.isEmpty()) {
            if (schemes.contains("https")) {
                return "https";
            }
            if (schemes.contains("http")) {
                return "http";
            }
        }

        return specificationScheme;
        // there is no support for WebSocket (Scheme.WS, Scheme.WSS)
    }

    static String queryParameterExpression(final Parameter parameter) {
        final String name = parameter.getName();

        final StringBuilder expression = new StringBuilder(name).append("={").append(name);
        if (parameter.getRequired() == null || !parameter.getRequired()) {
            expression.append('?');
        }
        expression.append('}');

        return expression.toString();
    }

    private static class RestOpenApiProcessorAdvice implements CamelInternalProcessorAdvice<Object>, Ordered {

        private final RestOpenApiProcessor openApiProcessor;

        public RestOpenApiProcessorAdvice(RestOpenApiProcessor openApiProcessor) {
            this.openApiProcessor = openApiProcessor;
        }

        @Override
        public boolean hasState() {
            return false;
        }

        @Override
        public Object before(Exchange exchange) throws Exception {
            try {
                openApiProcessor.process(exchange);
            } catch (Exception e) {
                exchange.setException(e);
            }
            return null;
        }

        @Override
        public void after(Exchange exchange, Object data) throws Exception {
            // noop
        }

        @Override
        public int getOrder() {
            // should be lowest so all existing advices are triggered first
            return Ordered.LOWEST;
        }
    }
}
