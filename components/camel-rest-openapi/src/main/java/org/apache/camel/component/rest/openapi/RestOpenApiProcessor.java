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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import org.apache.camel.*;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.component.platform.http.spi.PlatformHttpConsumerAware;
import org.apache.camel.http.base.HttpHelper;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestRegistry;
import org.apache.camel.spi.RestUnmatchedRequestHandler;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResolverHelper;
import org.apache.camel.support.RestConsumerContextPathMatcher;
import org.apache.camel.support.http.RestUtil;
import org.apache.camel.support.processor.RestBindingAdvice;
import org.apache.camel.support.processor.RestBindingAdviceFactory;
import org.apache.camel.support.processor.RestBindingConfiguration;
import org.apache.camel.support.processor.RestClientErrorTemplates;
import org.apache.camel.support.service.ServiceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RestOpenApiProcessor extends AsyncProcessorSupport implements CamelContextAware, AfterPropertiesConfigured {

    private static final Logger LOG = LoggerFactory.getLogger(RestOpenApiProcessor.class);

    // just use the most common verbs
    private static final List<String> METHODS = Arrays.asList("GET", "HEAD", "POST", "PUT", "DELETE", "PATCH");

    private CamelContext camelContext;
    private final RestOpenApiEndpoint endpoint;
    private final OpenAPI openAPI;
    private final String basePath;
    private final String apiContextPath;
    private final List<RestConsumerContextPathMatcher.ConsumerPath<Operation>> paths = new ArrayList<>();
    private final RestOpenapiProcessorStrategy restOpenapiProcessorStrategy;
    private final boolean ownsStrategy;
    private RestUnmatchedRequestHandler unmatchedRequestHandler = new DefaultRestUnmatchedRequestHandler();
    private RestClientErrorTemplates clientErrorTemplates;
    private PlatformHttpConsumerAware platformHttpConsumer;
    private Consumer consumer;
    private OpenApiUtils openApiUtils;
    private RestRegistry restRegistry;
    private boolean unmatchedRequestCatchAllRegistered;
    private String unmatchedRequestCatchAllPath;
    private boolean serverRequestValidation;

    public RestOpenApiProcessor(RestOpenApiEndpoint endpoint, OpenAPI openAPI, String basePath, String apiContextPath,
                                RestOpenapiProcessorStrategy restOpenapiProcessorStrategy) {
        this(endpoint, openAPI, basePath, apiContextPath, restOpenapiProcessorStrategy, true);
    }

    /**
     * @param ownsStrategy whether this processor initializes, starts and stops the strategy. A custom strategy
     *                     configured on the component is shared by every endpoint, so the component starts and stops it
     *                     instead.
     */
    public RestOpenApiProcessor(RestOpenApiEndpoint endpoint, OpenAPI openAPI, String basePath, String apiContextPath,
                                RestOpenapiProcessorStrategy restOpenapiProcessorStrategy, boolean ownsStrategy) {
        this.endpoint = endpoint;
        // the root is no base path, as the paths of the API start with a slash
        this.basePath = "/".equals(basePath) ? "" : basePath;
        // ensure starts with leading slash
        this.apiContextPath = apiContextPath != null && !apiContextPath.startsWith("/") ? "/" + apiContextPath : apiContextPath;
        this.openAPI = openAPI;
        this.restOpenapiProcessorStrategy = restOpenapiProcessorStrategy;
        this.ownsStrategy = ownsStrategy;
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public PlatformHttpConsumerAware getPlatformHttpConsumer() {
        return platformHttpConsumer;
    }

    public void setPlatformHttpConsumer(PlatformHttpConsumerAware platformHttpConsumer) {
        this.platformHttpConsumer = platformHttpConsumer;
    }

    public Consumer getConsumer() {
        return consumer;
    }

    public void setConsumer(Consumer consumer) {
        this.consumer = consumer;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        // use HTTP_URI as this works for all runtimes
        String path = exchange.getMessage().getHeader(RestOpenApiConstants.HTTP_PATH, String.class);
        if (path != null && path.startsWith(basePath)) {
            path = path.substring(basePath.length());
        }
        String verb = exchange.getMessage().getHeader(RestOpenApiConstants.HTTP_METHOD, String.class);

        RestConsumerContextPathMatcher.ConsumerPath<Operation> m
                = RestConsumerContextPathMatcher.matchBestPath(verb, path, paths);
        if (m instanceof RestOpenApiConsumerPath rcp) {
            // when Camel answers unmatched requests (unmatchedRequestHandling=camel), an unconstrained
            // catch-all is registered on the HTTP layer, so requests whose Content-Type or Accept header
            // does not match the consumes/produces of the operation (which the HTTP layer would otherwise
            // have rejected with 415/406 when server request validation is enabled) may fall through to
            // Camel and must be answered here instead of being processed as if they were valid
            if (serverRequestValidation && unmatchedRequestCatchAllRegistered) {
                String contentType = exchange.getMessage().getHeader(RestOpenApiConstants.CONTENT_TYPE, String.class);
                if (!RestUtil.isValidOrAcceptedContentType(rcp.getConsumes(), contentType)) {
                    return answerUnmatchedRequest(exchange, callback, 415, List.of());
                }
                String accept = exchange.getMessage().getHeader(RestOpenApiConstants.ACCEPT, String.class);
                if (!RestUtil.isAcceptedMediaType(rcp.getProduces(), accept)) {
                    return answerUnmatchedRequest(exchange, callback, 406, List.of());
                }
            }

            Operation o = rcp.getConsumer();

            String consumerPath = rcp.getConsumerPath();

            //if uri is not starting with slash then remove the slash in the consumerPath from the openApi spec
            if (consumerPath.startsWith("/") && path != null && !path.startsWith("/")) {
                consumerPath = consumerPath.substring(1);
            }

            // map path-parameters from operation to camel headers (the path is not decoded, so decode the value of
            // each parameter after the path has been split, so an encoded / stays in its parameter)
            Map<String, Object> headers = exchange.getMessage().getHeaders();
            HttpHelper.evalPlaceholders((k, v) -> headers.put(k, HttpHelper.decodePathParameter(v.toString())), path,
                    consumerPath);

            if (restRegistry != null) {
                restRegistry.hit(verb, basePath, consumerPath);
            }

            // process the incoming request
            return restOpenapiProcessorStrategy.process(openAPI, o, verb, path, rcp.getBinding(), exchange, callback);
        }

        // is it the api-context path
        if (path != null && path.equals(apiContextPath)) {
            return restOpenapiProcessorStrategy.processApiSpecification(endpoint.getSpecificationUri(), exchange, callback);
        }

        // okay we cannot process this requires so return either 404 or 405.
        // to know if its 405 then we need to check if any other HTTP method would have a consumer for the "same" request
        final String contextPath = path;
        List<String> allow = METHODS.stream()
                .filter(v -> RestConsumerContextPathMatcher.matchBestPath(v, contextPath, paths) != null).toList();
        return answerUnmatchedRequest(exchange, callback, allow.isEmpty() ? 404 : 405, allow);
    }

    /**
     * Lets the resolved (default or custom) {@link RestUnmatchedRequestHandler} answer a request that Camel must not
     * process, such as requests that match no operation of the OpenAPI specification or requests failing
     * Content-Type/Accept negotiation when server request validation is enabled.
     */
    private boolean answerUnmatchedRequest(
            Exchange exchange, AsyncCallback callback, int statusCode,
            List<String> allowedMethods) {
        // a custom handler gives its own answer
        boolean custom = unmatchedRequestHandler.getClass() != DefaultRestUnmatchedRequestHandler.class;
        if (custom || clientErrorTemplates == null || !clientErrorTemplates.answer(exchange, statusCode, List.of())) {
            unmatchedRequestHandler.handle(exchange, statusCode, allowedMethods);
        } else if (!allowedMethods.isEmpty()) {
            exchange.getMessage().setHeader(RestOpenApiConstants.ALLOW, String.join(", ", allowedMethods));
        }
        exchange.setRouteStop(true);
        callback.done(true);
        return true;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        CamelContextAware.trySetCamelContext(restOpenapiProcessorStrategy, getCamelContext());
    }

    @Override
    public void afterPropertiesConfigured(CamelContext camelContext) {
        // this method is triggered by platformHttpConsumer when it has been initialized and would be possible
        // to know the actual url of the http server that would service the incoming requests
        // this is required to build the paths with all the details

        this.openApiUtils = new OpenApiUtils(camelContext, endpoint.getBindingPackageScan(), openAPI.getComponents());
        this.restRegistry = PluginHelper.getRestRegistry(camelContext);
        this.unmatchedRequestHandler = lookupUnmatchedRequestHandler(camelContext);
        this.clientErrorTemplates = RestClientErrorTemplates.create(camelContext);
        if (!"camel".equalsIgnoreCase(endpoint.getUnmatchedRequestHandling())
                && (clientErrorTemplates.hasTemplate(404) || clientErrorTemplates.hasTemplate(405))) {
            // some HTTP servers leave them to Camel anyway
            LOG.warn(
                    "The rest configuration has a clientError for the HTTP status 404 or 405, but unmatchedRequestHandling=camel"
                     + " is not set for {}. The HTTP server may then answer these requests itself, without the template.",
                    endpoint.getSpecificationUri());
        }
        // register all openapi paths
        for (var e : openAPI.getPaths().entrySet()) {
            String path = e.getKey(); // path
            for (var o : e.getValue().readOperationsMap().entrySet()) {
                String v = o.getKey().name(); // verb
                // create per operation binding
                RestBindingConfiguration bc = createRestBindingConfiguration(o.getValue());

                String url = basePath + path;
                if (platformHttpConsumer != null) {
                    url = platformHttpConsumer.getPlatformHttpConsumer().getEndpoint().getServiceUrl() + url;
                }

                String desc = o.getValue().getSummary();
                if (desc != null && desc.isBlank()) {
                    desc = null;
                }
                String operationId = o.getValue().getOperationId();
                String routeId = null;
                if (consumer instanceof RouteAware ra) {
                    routeId = ra.getRoute().getRouteId();
                }
                RestRegistry restRegistry = PluginHelper.getRestRegistry(camelContext);
                restRegistry.addRestService(consumer, true, url, path, basePath, null, v, bc.getConsumes(),
                        bc.getProduces(), bc.getType(), bc.getOutType(), routeId, operationId,
                        endpoint.getSpecificationUri(), desc);

                try {
                    RestBindingAdvice binding = RestBindingAdviceFactory.build(camelContext, bc);
                    ServiceHelper.buildService(binding);
                    paths.add(new RestOpenApiConsumerPath(
                            v, path, o.getValue(), binding, bc.getConsumes(),
                            bc.getProduces()));
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            }
        }
        openApiUtils.clear(); // no longer needed

        // register api-doc in rest registry
        if (endpoint.getSpecificationUri() != null && apiContextPath != null) {
            String url = basePath + apiContextPath;
            String produces = null;
            if (endpoint.getSpecificationUri().endsWith("json")) {
                produces = "application/json";
            } else if (endpoint.getSpecificationUri().endsWith("yaml") || endpoint.getSpecificationUri().endsWith("yml")) {
                produces = "text/yaml";
            }
            // register api-doc
            RestRegistry restRegistry = PluginHelper.getRestRegistry(camelContext);
            restRegistry.addRestSpecification(consumer, true, url, apiContextPath, basePath, "GET", produces,
                    null);
        }

        for (var p : paths) {
            if (p instanceof RestOpenApiConsumerPath rcp) {
                ServiceHelper.startService(rcp.getBinding());
            }
        }

        if (endpoint.getMissingOperation() != null) {
            restOpenapiProcessorStrategy.setMissingOperation(endpoint.getMissingOperation());
        }
        if (endpoint.getMockIncludePattern() != null) {
            restOpenapiProcessorStrategy.setMockIncludePattern(endpoint.getMockIncludePattern());
        }
        if (ownsStrategy) {
            ServiceHelper.initService(restOpenapiProcessorStrategy);
        }

        try {
            // validate openapi contract
            restOpenapiProcessorStrategy.validateOpenApi(openAPI, basePath, platformHttpConsumer);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }

        if (ownsStrategy) {
            ServiceHelper.startService(restOpenapiProcessorStrategy);
        }

        // the platform-http component (if used) decides whether the HTTP layer performs preliminary
        // request validation of the Content-Type/Accept headers against the consumes/produces of the
        // OpenAPI operations, in which case Camel must reject such requests with 415/406 itself because
        // the HTTP layer may let them fall through to the catch-all route (see below) or to a
        // matchOnUriPrefix endpoint
        PlatformHttpComponent platformHttp = camelContext.hasComponent("platform-http") != null
                ? camelContext.getComponent("platform-http", PlatformHttpComponent.class)
                : null;
        if (platformHttp != null) {
            this.serverRequestValidation = platformHttp.isServerRequestValidation();
        }

        // when Camel should answer requests that do not match any operation in the OpenAPI specification,
        // then register a catch-all for this API on the platform-http component, so the runtime (such as
        // Spring Boot or camel-platform-http-vertx) routes these requests to Camel where they are
        // answered by the unmatched request handler.
        if ("camel".equalsIgnoreCase(endpoint.getUnmatchedRequestHandling())) {
            if (platformHttpConsumer == null) {
                LOG.warn("unmatchedRequestHandling=camel is enabled, however the OpenAPI specification is not bound to"
                         + " platform-http, so requests matching no operation of the OpenAPI specification cannot be"
                         + " routed to Camel");
            } else {
                if (platformHttp != null) {
                    String path = basePath;
                    if (path == null || path.isEmpty() || path.equals("/")) {
                        path = "";
                    }
                    platformHttp.addHttpEndpoint(path, null, null, null, platformHttpConsumer.getPlatformHttpConsumer());
                    unmatchedRequestCatchAllPath = path;
                    unmatchedRequestCatchAllRegistered = true;
                } else {
                    LOG.warn("unmatchedRequestHandling=camel is enabled, however there is no platform-http component,"
                             + " so requests matching no operation of the OpenAPI specification cannot be routed to"
                             + " Camel");
                }
            }
        }
    }

    private static RestUnmatchedRequestHandler lookupUnmatchedRequestHandler(CamelContext camelContext) {
        RestUnmatchedRequestHandler answer
                = CamelContextHelper.findSingleByType(camelContext, RestUnmatchedRequestHandler.class);
        if (answer == null) {
            // lookup via classpath to find custom factory
            Optional<RestUnmatchedRequestHandler> result = ResolverHelper.resolveService(
                    camelContext,
                    camelContext.getCamelContextExtension().getBootstrapFactoryFinder(),
                    RestUnmatchedRequestHandler.FACTORY,
                    RestUnmatchedRequestHandler.class);
            // else use a default implementation
            answer = result.orElseGet(DefaultRestUnmatchedRequestHandler::new);
        }
        return answer;
    }

    private RestBindingConfiguration createRestBindingConfiguration(Operation o) {
        RestConfiguration config = camelContext.getRestConfiguration();
        RestConfiguration.RestBindingMode mode = config.getBindingMode();

        RestBindingConfiguration bc = new RestBindingConfiguration();
        bc.setBindingMode(mode.name());
        bc.setEnableCORS(config.isEnableCORS());
        bc.setCorsHeaders(config.getCorsHeaders());
        bc.setClientRequestValidation(config.isClientRequestValidation() || endpoint.isClientRequestValidation());
        bc.setClientResponseValidation(config.isClientResponseValidation() || endpoint.isClientResponseValidation());
        bc.setEnableNoContentResponse(config.isEnableNoContentResponse());
        bc.setSkipBindingOnErrorCode(config.isSkipBindingOnErrorCode());
        bc.setConsumes(openApiUtils.getConsumes(o));
        bc.setProduces(openApiUtils.getProduces(o));
        bc.setRequiredBody(openApiUtils.isRequiredBody(o));
        bc.setRequiredQueryParameters(openApiUtils.getRequiredQueryParameters(o));
        bc.setRequiredHeaders(openApiUtils.getRequiredHeaders(o));
        bc.setQueryDefaultValues(openApiUtils.getQueryParametersDefaultValue(o));
        if (bc.isClientResponseValidation()) {
            bc.setResponseCodes(openApiUtils.getResponseCodes(o));
            bc.setResponseCodeHeaders(openApiUtils.getResponseCodeHeaders(o));
        }

        // input and output types binding to java classes
        bc.setType(openApiUtils.manageRequestBody(o));
        bc.setOutType(openApiUtils.manageResponseBody(o));

        return bc;
    }

    RestOpenapiProcessorStrategy getRestOpenapiProcessorStrategy() {
        return restOpenapiProcessorStrategy;
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        // a shared strategy is still in use by the other endpoints of the component, which stops it
        if (ownsStrategy) {
            ServiceHelper.stopService(restOpenapiProcessorStrategy);
        }
        for (var p : paths) {
            if (p instanceof RestOpenApiConsumerPath rcp) {
                ServiceHelper.stopService(rcp.getBinding());
            }
        }
        paths.clear();

        if (unmatchedRequestCatchAllRegistered) {
            try {
                PlatformHttpComponent phc = camelContext.getComponent("platform-http", PlatformHttpComponent.class);
                if (phc != null && platformHttpConsumer != null) {
                    phc.removeHttpEndpoint(unmatchedRequestCatchAllPath,
                            platformHttpConsumer.getPlatformHttpConsumer());
                }
            } finally {
                unmatchedRequestCatchAllRegistered = false;
                unmatchedRequestCatchAllPath = null;
            }
        }
    }
}
