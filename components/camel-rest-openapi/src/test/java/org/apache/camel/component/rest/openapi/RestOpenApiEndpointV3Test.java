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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityScheme.In;
import io.swagger.v3.oas.models.security.SecurityScheme.Type;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.servers.ServerVariable;
import io.swagger.v3.oas.models.servers.ServerVariables;
import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Processor;
import org.apache.camel.component.rest.RestEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestOpenApiConsumerFactory;
import org.apache.camel.support.DefaultComponent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RestOpenApiEndpointV3Test {

    String componentJsonUri = "component.json";

    String endpointUri = "endpoint.json";

    @Test
    public void shouldComplainForUnknownOperations() {
        final CamelContext camelContext = mock(CamelContext.class);
        when(camelContext.getClassResolver()).thenReturn(new DefaultClassResolver());

        final RestOpenApiComponent component = new RestOpenApiComponent(camelContext);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:unknown", "unknown", component,
                Collections.emptyMap());

        assertThrows(IllegalArgumentException.class,
                () -> endpoint.createProducer());
    }

    @Test
    public void shouldComputeQueryParameters() {
        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint();
        endpoint.parameters = new HashMap<>();
        endpoint.parameters.put("literal", "value");
        assertThat(endpoint.queryParameter(new Parameter())).isEqualTo("");
        assertThat(endpoint.queryParameter(new Parameter().name("param"))).isEqualTo("param={param?}");
        assertThat(endpoint.queryParameter(new Parameter().name("literal"))).isEqualTo("literal=value");
    }

    @Test
    public void shouldCreateQueryParameterExpressions() {
        Parameter oas30Parameter = new Parameter().name("q").required(true);
        assertThat(RestOpenApiEndpoint.queryParameterExpression(oas30Parameter))
                .isEqualTo("q={q}");
        oas30Parameter = new Parameter().name("q").required(false);
        assertThat(RestOpenApiEndpoint.queryParameterExpression(oas30Parameter))
                .isEqualTo("q={q?}");
    }

    @Test
    public void shouldPassDirectConsumerEndpointParametersToDelegate() throws Exception {
        final CamelContext camelContext = new DefaultCamelContext();
        final RestOpenApiComponent component = new RestOpenApiComponent(camelContext);
        String specificationUri = Objects.requireNonNull(RestOpenApiEndpointV3Test.class.getResource("/openapi-v3.json"))
                .toString();
        final RecordingRestOpenApiConsumerFactory delegate = new RecordingRestOpenApiConsumerFactory();
        camelContext.addComponent("rest-openapi", component);
        camelContext.addComponent("delegate-http", delegate);
        camelContext.start();

        try {
            RestOpenApiEndpoint endpoint = camelContext.getEndpoint(
                    "rest-openapi:" + specificationUri + "?consumerComponentName=delegate-http&oauthProfile=myprofile",
                    RestOpenApiEndpoint.class);

            endpoint.createConsumer(exchange -> {
            });

            // oauthProfile is a first-class endpoint option bound to the endpoint and injected into
            // the parameters passed to the delegate consumer factory
            assertThat(endpoint.getOauthProfile()).isEqualTo("myprofile");
            assertThat(delegate.parameters).containsEntry("oauthProfile", "myprofile");
        } finally {
            camelContext.stop();
        }
    }

    @Test
    public void oauthProfileFailsClosedWhenDelegateDoesNotSupportIt() {
        final CamelContext camelContext = new DefaultCamelContext();
        final RestOpenApiComponent component = new RestOpenApiComponent(camelContext);
        String specificationUri = Objects.requireNonNull(RestOpenApiEndpointV3Test.class.getResource("/openapi-v3.json"))
                .toString();
        camelContext.addComponent("rest-openapi", component);
        camelContext.addComponent("no-oauth-http", new NoOAuthRestOpenApiConsumerFactory());
        camelContext.start();

        try {
            RestOpenApiEndpoint endpoint = camelContext.getEndpoint(
                    "rest-openapi:" + specificationUri + "?consumerComponentName=no-oauth-http&oauthProfile=myprofile",
                    RestOpenApiEndpoint.class);

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                    () -> endpoint.createConsumer(exchange -> {
                    }));

            assertThat(exception.getMessage())
                    .contains("The oauthProfile option is not supported by the resolved RestOpenApiConsumerFactory")
                    .contains(NoOAuthRestOpenApiConsumerFactory.class.getName());
        } finally {
            camelContext.stop();
        }
    }

    @Test
    public void unknownEndpointPropertyIsTolerated() throws Exception {
        final CamelContext camelContext = new DefaultCamelContext();
        final RestOpenApiComponent component = new RestOpenApiComponent(camelContext);
        String specificationUri = Objects.requireNonNull(RestOpenApiEndpointV3Test.class.getResource("/openapi-v3.json"))
                .toString();
        final RecordingRestOpenApiConsumerFactory delegate = new RecordingRestOpenApiConsumerFactory();
        camelContext.addComponent("rest-openapi", component);
        camelContext.addComponent("delegate-http", delegate);
        camelContext.start();

        try {
            RestOpenApiEndpoint endpoint = camelContext.getEndpoint(
                    "rest-openapi:" + specificationUri + "?consumerComponentName=delegate-http&unknownOption=value",
                    RestOpenApiEndpoint.class);

            endpoint.createConsumer(exchange -> {
            });

            assertThat(delegate.parameters).containsEntry("unknownOption", "value");
        } finally {
            camelContext.stop();
        }
    }

    @Test
    public void shouldDetermineBasePath() {
        final RestConfiguration restConfiguration = new RestConfiguration();

        final CamelContext camelContext = mock(CamelContext.class);
        when(camelContext.getRestConfiguration()).thenReturn(restConfiguration);

        final OpenAPI openapi = new OpenAPI();

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);
        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:getPetById", "getPetById", component,
                Collections.emptyMap());

        assertThat(endpoint.determineBasePath(openapi))
                .as("When no base path is specified on component, endpoint or rest configuration it should default to `/`")
                .isEqualTo("/");

        restConfiguration.setContextPath("/rest");
        assertThat(endpoint.determineBasePath(openapi)).as(
                "When base path is specified in REST configuration and not specified in component the base path should be from the REST configuration")
                .isEqualTo("/rest");

        openapi.addServersItem(new Server().url("http://petstore.openapi.io").description("v3 test"));

        component.setBasePath("/component");
        assertThat(endpoint.determineBasePath(openapi)).as(
                "When base path is specified on the component it should take precedence over OpenApi specification and REST configuration")
                .isEqualTo("/component");

        endpoint.setBasePath("/endpoint");
        assertThat(endpoint.determineBasePath(openapi))
                .as("When base path is specified on the endpoint it should take precedence over any other")
                .isEqualTo("/endpoint");
    }

    @Test
    void shouldDetermineEmptyBasePathFromOpenApiServer() {
        final RestConfiguration restConfiguration = new RestConfiguration();

        final CamelContext camelContext = mock(CamelContext.class);
        when(camelContext.getRestConfiguration()).thenReturn(restConfiguration);

        // Pathless server URL: http://localhost:8080 (no path component)
        final OpenAPI openapi = new OpenAPI();
        openapi.addServersItem(new Server().url("http://localhost:8080"));

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:getPetById", "getPetById", component,
                Collections.emptyMap());

        assertThat(RestOpenApiHelper.getBasePathFromOpenApi(openapi))
                .as("OpenAPI server without a path should produce an empty base path")
                .isEmpty();

        assertThat(endpoint.determineBasePath(openapi))
                .as("When the OpenAPI server URL has no path, the base path should be empty (not default '/')")
                .isEmpty();

        assertThat(RestOpenApiHelper.determineBasePath(camelContext, component, endpoint, openapi))
                .as("RestOpenApiHelper.determineBasePath should also return empty for a pathless server URL")
                .isEmpty();
    }

    @Test
    void shouldDefaultBasePathWhenNoServersInSpec() {
        final RestConfiguration restConfiguration = new RestConfiguration();

        final CamelContext camelContext = mock(CamelContext.class);
        when(camelContext.getRestConfiguration()).thenReturn(restConfiguration);

        // OpenAPI spec with no servers entry at all
        final OpenAPI openapi = new OpenAPI();

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:getPetById", "getPetById", component,
                Collections.emptyMap());

        assertThat(RestOpenApiHelper.getBasePathFromOpenApi(openapi))
                .as("OpenAPI with no servers should return null from getBasePathFromOpenApi")
                .isNull();

        assertThat(endpoint.determineBasePath(openapi))
                .as("When the OpenAPI spec has no servers entry, the base path should fall back to default '/'")
                .isEqualTo("/");

        assertThat(RestOpenApiHelper.determineBasePath(camelContext, component, endpoint, openapi))
                .as("RestOpenApiHelper.determineBasePath should fall back to '/' when spec has no servers")
                .isEqualTo("/");
    }

    @Test
    public void shouldDetermineEndpointParameters() {
        final CamelContext camelContext = mock(CamelContext.class);

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "uri", "remaining", component,
                Collections.emptyMap());
        endpoint.setHost("http://petstore.openapi.io");

        final OpenAPI openapi = new OpenAPI();
        final Operation operation = new Operation().operationId("get");
        assertThat(endpoint.determineEndpointParameters(openapi, operation))
                .containsOnly(entry("host", "http://petstore.openapi.io"));

        component.setComponentName("xyz");
        assertThat(endpoint.determineEndpointParameters(openapi, operation))
                .containsOnly(entry("host", "http://petstore.openapi.io"), entry("producerComponentName", "xyz"));

        List<String> consumers = new ArrayList<String>();
        consumers.add("application/json");
        List<String> produces = new ArrayList<String>();
        produces.add("application/xml");
        //        operation.requestBody = operation.createRequestBody();
        //        operation.responses = operation.createResponses();
        //        operation.responses.addResponse("200", operation.responses.createResponse("200"));
        for (String consumer : consumers) {
            operation.requestBody(new RequestBody().content(new Content().addMediaType(consumer, new MediaType()))); // MediaType object should be schema?
        }
        ApiResponses apiResponses = new ApiResponses();
        operation.responses(apiResponses);
        // Can only have one content per response...
        for (String produce : produces) {
            apiResponses.addApiResponse("200", new ApiResponse().content(new Content().addMediaType(produce, new MediaType())));
        }

        assertThat(endpoint.determineEndpointParameters(openapi, operation)).containsOnly(
                entry("host", "http://petstore.openapi.io"), entry("producerComponentName", "xyz"),
                entry("consumes", "application/xml"), entry("produces", "application/json"));

        component.setProduces("application/json");
        component.setConsumes("application/atom+xml");
        assertThat(endpoint.determineEndpointParameters(openapi, operation)).containsOnly(
                entry("host", "http://petstore.openapi.io"), entry("producerComponentName", "xyz"),
                entry("consumes", "application/atom+xml"), entry("produces", "application/json"));

        endpoint.setProduces("application/atom+xml");
        endpoint.setConsumes("application/json");
        assertThat(endpoint.determineEndpointParameters(openapi, operation)).containsOnly(
                entry("host", "http://petstore.openapi.io"), entry("producerComponentName", "xyz"),
                entry("consumes", "application/json"), entry("produces", "application/atom+xml"));

        endpoint.setComponentName("zyx");
        assertThat(endpoint.determineEndpointParameters(openapi, operation)).containsOnly(
                entry("host", "http://petstore.openapi.io"), entry("producerComponentName", "zyx"),
                entry("consumes", "application/json"), entry("produces", "application/atom+xml"));

        Parameter parameter1 = new Parameter().name("q").in("query").required(true);
        operation.addParametersItem(parameter1);
        assertThat(endpoint.determineEndpointParameters(openapi, operation)).containsOnly(
                entry("host", "http://petstore.openapi.io"), entry("producerComponentName", "zyx"),
                entry("consumes", "application/json"), entry("produces", "application/atom+xml"),
                entry("queryParameters", "q={q}"));

        Parameter parameter2 = new Parameter().name("o").in("query");
        operation.addParametersItem(parameter2);
        assertThat(endpoint.determineEndpointParameters(openapi, operation)).containsOnly(
                entry("host", "http://petstore.openapi.io"), entry("producerComponentName", "zyx"),
                entry("consumes", "application/json"), entry("produces", "application/atom+xml"),
                entry("queryParameters", "q={q}&o={o?}"));
    }

    @Test
    public void shouldNotLeakPathParametersAsQueryParameters() {
        final CamelContext camelContext = mock(CamelContext.class);

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        // endpoint parameters include two path params and one extra param
        Map<String, Object> params = new HashMap<>();
        params.put("userId", "1");
        params.put("orderId", "2");
        params.put("format", "json");

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "uri", "remaining", component, params);
        endpoint.setHost("http://petstore.openapi.io");

        final OpenAPI openapi = new OpenAPI();
        final Operation operation = new Operation().operationId("getOrder");
        operation.addParametersItem(new Parameter().name("userId").in("path").required(true));
        operation.addParametersItem(new Parameter().name("orderId").in("path").required(true));

        Map<String, Object> result = endpoint.determineEndpointParameters(openapi, operation);

        @SuppressWarnings("unchecked")
        Map<String, Object> nested = (Map<String, Object>) result.get("parameters");

        // path params must not leak into nested parameters
        assertThat(nested).doesNotContainKey("userId")
                .doesNotContainKey("orderId")
                // non-path param must be preserved
                .containsEntry("format", "json");
    }

    @Test
    public void shouldKeepEndpointParametersWhenNoPathParamClash() {
        final CamelContext camelContext = mock(CamelContext.class);

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        Map<String, Object> params = new HashMap<>();
        params.put("verbose", "true");
        params.put("timeout", "5000");

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "uri", "remaining", component, params);
        endpoint.setHost("http://petstore.openapi.io");

        final OpenAPI openapi = new OpenAPI();
        final Operation operation = new Operation().operationId("listUsers");
        operation.addParametersItem(new Parameter().name("page").in("query"));
        operation.addParametersItem(new Parameter().name("limit").in("query"));

        Map<String, Object> result = endpoint.determineEndpointParameters(openapi, operation);

        @SuppressWarnings("unchecked")
        Map<String, Object> nested = (Map<String, Object>) result.get("parameters");

        // no path params in the operation, so all endpoint params should be preserved
        assertThat(nested).containsEntry("verbose", "true")
                .containsEntry("timeout", "5000");
    }

    @Test
    public void shouldDetermineHostFromRestConfiguration() {
        assertThat(RestOpenApiEndpoint.hostFrom(null)).isNull();

        final RestConfiguration configuration = new RestConfiguration();
        assertThat(RestOpenApiEndpoint.hostFrom(configuration)).isNull();

        configuration.setScheme("ftp");
        assertThat(RestOpenApiEndpoint.hostFrom(configuration)).isNull();

        configuration.setScheme("http");
        assertThat(RestOpenApiEndpoint.hostFrom(configuration)).isNull();

        configuration.setHost("petstore.openapi.io");
        assertThat(RestOpenApiEndpoint.hostFrom(configuration)).isEqualTo("http://petstore.openapi.io");

        configuration.setPort(80);
        assertThat(RestOpenApiEndpoint.hostFrom(configuration)).isEqualTo("http://petstore.openapi.io");

        configuration.setPort(8080);
        assertThat(RestOpenApiEndpoint.hostFrom(configuration)).isEqualTo("http://petstore.openapi.io:8080");

        configuration.setScheme("https");
        configuration.setPort(80);
        assertThat(RestOpenApiEndpoint.hostFrom(configuration)).isEqualTo("https://petstore.openapi.io:80");

        configuration.setPort(443);
        assertThat(RestOpenApiEndpoint.hostFrom(configuration)).isEqualTo("https://petstore.openapi.io");
    }

    @Test
    public void shouldDetermineHostFromSpecification() {
        final RestOpenApiComponent component = new RestOpenApiComponent();

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:http://some-uri#getPetById",
                "http://some-uri#getPetById", component, Collections.emptyMap());

        final OpenAPI openapi = new OpenAPI();
        openapi.addServersItem(new Server().url("http://petstore.openapi.io").description("v3 test"));
        openapi.addServersItem(new Server().url("http://anotherpetstore.openapi.io").description("v3 test"));
        Operation dummyOp = new Operation();
        assertThat(endpoint.determineHost(openapi, dummyOp)).isEqualTo("http://petstore.openapi.io");

        openapi.getServers().clear();
        openapi.addServersItem(new Server().url("https://petstore.openapi.io").description("v3 test"));
        assertThat(endpoint.determineHost(openapi, dummyOp)).isEqualTo("https://petstore.openapi.io");
    }

    @Test
    public void shouldDetermineOptions() {
        assertThat(RestOpenApiEndpoint.determineOption(null, null, null, null)).isNull();

        assertThat(RestOpenApiEndpoint.determineOption(Collections.emptyList(), Collections.emptySet(), "", ""))
                .isNull();

        assertThat(RestOpenApiEndpoint.determineOption(Arrays.asList("specification"), null, null, null))
                .isEqualTo("specification");

        assertThat(
                RestOpenApiEndpoint.determineOption(Arrays.asList("specification"), Collections.singleton("operation"), null,
                        null))
                .isEqualTo("operation");

        assertThat(RestOpenApiEndpoint.determineOption(Arrays.asList("specification"), Collections.singleton("operation"),
                "component", null)).isEqualTo("component");

        assertThat(RestOpenApiEndpoint.determineOption(Arrays.asList("specification"), Collections.singleton("operation"),
                "component", "operation")).isEqualTo("operation");
    }

    @Test
    public void shouldHonourComponentSpecificationPathProperty() {
        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setSpecificationUri(componentJsonUri);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:getPetById", "getPetById", component,
                Collections.emptyMap());

        assertThat(endpoint.getSpecificationUri()).isEqualTo(componentJsonUri);
    }

    @Test
    public void shouldHonourEndpointUriPathSpecificationPathProperty() {
        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setSpecificationUri(componentJsonUri);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:endpoint.json#getPetById",
                "endpoint.json#getPetById", component, Collections.emptyMap());

        assertThat(endpoint.getSpecificationUri()).isEqualTo(endpointUri);
    }

    @Test
    public void shouldHonourHostPrecedence() {
        final RestConfiguration globalRestConfiguration = new RestConfiguration();

        final CamelContext camelContext = mock(CamelContext.class);
        when(camelContext.getRestConfiguration()).thenReturn(globalRestConfiguration);

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "petstore:http://specification-uri#getPetById",
                "http://specification-uri#getPetById", component, Collections.emptyMap());

        final OpenAPI openapi = new OpenAPI();
        Operation dummyOp = new Operation();
        assertThat(endpoint.determineHost(openapi, dummyOp)).isEqualTo("http://specification-uri");

        globalRestConfiguration.setHost("global-rest");
        globalRestConfiguration.setScheme("http");
        assertThat(endpoint.determineHost(openapi, dummyOp)).isEqualTo("http://global-rest");

        globalRestConfiguration.setHost("component-rest");
        globalRestConfiguration.setScheme("http");
        assertThat(endpoint.determineHost(openapi, dummyOp)).isEqualTo("http://component-rest");

        component.setHost("http://component");
        assertThat(endpoint.determineHost(openapi, dummyOp)).isEqualTo("http://component");

        endpoint.setHost("http://endpoint");
        assertThat(endpoint.determineHost(openapi, dummyOp)).isEqualTo("http://endpoint");
    }

    @Test
    public void shouldIncludeApiKeysQueryParameters() {
        final CamelContext camelContext = mock(CamelContext.class);

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "uri", "remaining", component,
                Collections.emptyMap());
        endpoint.setHost("http://petstore.openapi.io");

        final OpenAPI openapi = new OpenAPI();
        final SecurityScheme apiKeys = new SecurityScheme().type(Type.APIKEY).in(In.HEADER).name("key");

        openapi.components(new Components().addSecuritySchemes("apiKeys", apiKeys));

        final Operation operation = new Operation().operationId("get");
        Parameter oas30Parameter = new Parameter().name("q").in("query").required(true);
        operation.addParametersItem(oas30Parameter);

        operation.addSecurityItem(new SecurityRequirement().addList("apiKeys", Collections.emptyList()));

        assertThat(endpoint.determineEndpointParameters(openapi, operation))
                .containsOnly(entry("host", "http://petstore.openapi.io"), entry("queryParameters", "q={q}"));

        apiKeys.setIn(In.QUERY);
        assertThat(endpoint.determineEndpointParameters(openapi, operation))
                .containsOnly(entry("host", "http://petstore.openapi.io"), entry("queryParameters", "key={key}&q={q}"));
    }

    @Test
    public void shouldPickBestScheme() {
        assertThat(RestOpenApiEndpoint.pickBestScheme("http", Arrays.asList("http", "https")))
                .isEqualTo("https");

        assertThat(RestOpenApiEndpoint.pickBestScheme("https", Arrays.asList("http"))).isEqualTo("http");

        assertThat(RestOpenApiEndpoint.pickBestScheme("http", Collections.emptyList())).isEqualTo("http");

        assertThat(RestOpenApiEndpoint.pickBestScheme("http", null)).isEqualTo("http");

        assertThat(RestOpenApiEndpoint.pickBestScheme(null, Collections.emptyList())).isNull();

        assertThat(RestOpenApiEndpoint.pickBestScheme(null, null)).isNull();
    }

    @Test
    public void shouldRaiseExceptionsForMissingSpecifications() {
        final CamelContext camelContext = mock(CamelContext.class);
        when(camelContext.getClassResolver()).thenReturn(new DefaultClassResolver());

        assertThrows(IllegalArgumentException.class,
                () -> RestOpenApiEndpoint.loadSpecificationFrom(camelContext, "non-existant.json"));
    }

    @Test
    public void shouldResolveUris() {
        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint();
        endpoint.parameters = new HashMap<>();
        endpoint.parameters.put("param1", "value1");

        final Map<String, Parameter> pathParameters = new HashMap<>();
        pathParameters.put("param1", new Parameter().name("param1"));
        pathParameters.put("param2", new Parameter().name("param2"));

        assertThat(endpoint.resolveUri("/path", pathParameters)).isEqualTo("/path");
        assertThat(endpoint.resolveUri("/path/{param1}", pathParameters)).isEqualTo("/path/value1");
        assertThat(endpoint.resolveUri("/{param1}/path", pathParameters)).isEqualTo("/value1/path");
        assertThat(endpoint.resolveUri("/{param1}/path/{param2}", pathParameters)).isEqualTo("/value1/path/{param2}");
        assertThat(endpoint.resolveUri("/{param1}/{param2}", pathParameters)).isEqualTo("/value1/{param2}");
        assertThat(endpoint.resolveUri("/path/{param1}/to/{param2}/rest", pathParameters))
                .isEqualTo("/path/value1/to/{param2}/rest");
    }

    @Test
    public void shouldSerializeGivenLiteralValues() {
        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint();
        endpoint.parameters = new HashMap<>();
        endpoint.parameters.put("param", "va lue");

        final Parameter queryParameter = new Parameter().name("param");

        assertThat(endpoint.literalQueryParameterValue(queryParameter)).isEqualTo("param=va%20lue");

        final Parameter pathParameter = new Parameter().name("param");
        assertThat(endpoint.literalPathParameterValue(pathParameter)).isEqualTo("va%20lue");
    }

    @Test
    public void shouldNotCrossContaminateProducersForSameOperation() throws Exception {
        final CamelContext camelContext = new DefaultCamelContext();
        camelContext.start();

        try {
            final RestOpenApiComponent component = new RestOpenApiComponent(camelContext);
            camelContext.addComponent("rest-openapi", component);

            final OpenAPI openapi = new OpenAPI();
            openapi.addServersItem(new Server().url("http://petstore.example.com"));
            final Operation operation = new Operation().operationId("findPets");

            // first endpoint: produces JSON
            final RestOpenApiEndpoint endpoint1 = new RestOpenApiEndpoint(
                    "rest-openapi:spec#findPets", "spec#findPets", component, Collections.emptyMap());
            endpoint1.setCamelContext(camelContext);
            endpoint1.setHost("http://petstore.example.com");
            endpoint1.setProduces("application/json");

            // second endpoint: produces XML
            final RestOpenApiEndpoint endpoint2 = new RestOpenApiEndpoint(
                    "rest-openapi:spec#findPets", "spec#findPets", component, Collections.emptyMap());
            endpoint2.setCamelContext(camelContext);
            endpoint2.setHost("http://petstore.example.com");
            endpoint2.setProduces("application/xml");

            endpoint1.createProducerFor(openapi, operation, "get", "/pets");
            endpoint2.createProducerFor(openapi, operation, "get", "/pets");

            // the two delegate rest: endpoints must be distinct instances
            long restEndpointCount = camelContext.getEndpoints().stream()
                    .filter(e -> e.getEndpointUri().startsWith("rest:"))
                    .count();
            assertThat(restEndpointCount)
                    .as("Two rest-openapi endpoints with different 'produces' should create two distinct rest: delegate endpoints")
                    .isEqualTo(2);

            // verify each has the correct produces value
            org.apache.camel.component.rest.RestEndpoint restEp1 = camelContext.getEndpoints().stream()
                    .filter(e -> e.getEndpointUri().startsWith("rest:"))
                    .filter(e -> e.getEndpointUri().contains("produces=application/json"))
                    .map(org.apache.camel.component.rest.RestEndpoint.class::cast)
                    .findFirst().orElseThrow();
            assertThat(restEp1.getProduces()).isEqualTo("application/json");

            org.apache.camel.component.rest.RestEndpoint restEp2 = camelContext.getEndpoints().stream()
                    .filter(e -> e.getEndpointUri().startsWith("rest:"))
                    .filter(e -> e.getEndpointUri().contains("produces=application/xml"))
                    .map(org.apache.camel.component.rest.RestEndpoint.class::cast)
                    .findFirst().orElseThrow();
            assertThat(restEp2.getProduces()).isEqualTo("application/xml");
        } finally {
            camelContext.stop();
        }
    }

    @Test
    public void shouldNotCrossContaminateQueryParameters() throws Exception {
        final CamelContext camelContext = new DefaultCamelContext();
        camelContext.start();

        try {
            final RestOpenApiComponent component = new RestOpenApiComponent(camelContext);
            camelContext.addComponent("rest-openapi", component);

            final OpenAPI openapi = new OpenAPI();
            openapi.addServersItem(new Server().url("http://petstore.example.com"));
            final Operation operation = new Operation().operationId("findPetsByStatus");

            // first endpoint: status=available
            Map<String, Object> params1 = new HashMap<>();
            params1.put("status", "available");
            final RestOpenApiEndpoint endpoint1 = new RestOpenApiEndpoint(
                    "rest-openapi:spec#findPetsByStatus", "spec#findPetsByStatus", component, params1);
            endpoint1.setCamelContext(camelContext);
            endpoint1.setHost("http://petstore.example.com");

            // second endpoint: status=sold
            Map<String, Object> params2 = new HashMap<>();
            params2.put("status", "sold");
            final RestOpenApiEndpoint endpoint2 = new RestOpenApiEndpoint(
                    "rest-openapi:spec#findPetsByStatus", "spec#findPetsByStatus", component, params2);
            endpoint2.setCamelContext(camelContext);
            endpoint2.setHost("http://petstore.example.com");

            // add a query parameter to the operation
            operation.addParametersItem(new Parameter().name("status").in("query").required(true));

            endpoint1.createProducerFor(openapi, operation, "get", "/pet/findByStatus");
            endpoint2.createProducerFor(openapi, operation, "get", "/pet/findByStatus");

            // verify two distinct delegate endpoints
            long restEndpointCount = camelContext.getEndpoints().stream()
                    .filter(e -> e.getEndpointUri().startsWith("rest:"))
                    .count();
            assertThat(restEndpointCount)
                    .as("Two rest-openapi endpoints with different queryParameters should create two distinct rest: delegate endpoints")
                    .isEqualTo(2);

            // verify each has the correct query parameter value
            org.apache.camel.component.rest.RestEndpoint restEp1 = camelContext.getEndpoints().stream()
                    .filter(e -> e.getEndpointUri().startsWith("rest:"))
                    .filter(e -> e instanceof org.apache.camel.component.rest.RestEndpoint)
                    .map(org.apache.camel.component.rest.RestEndpoint.class::cast)
                    .filter(e -> e.getQueryParameters() != null && e.getQueryParameters().contains("status=available"))
                    .findFirst().orElseThrow();
            assertThat(restEp1.getQueryParameters()).contains("status=available");

            org.apache.camel.component.rest.RestEndpoint restEp2 = camelContext.getEndpoints().stream()
                    .filter(e -> e.getEndpointUri().startsWith("rest:"))
                    .filter(e -> e instanceof org.apache.camel.component.rest.RestEndpoint)
                    .map(org.apache.camel.component.rest.RestEndpoint.class::cast)
                    .filter(e -> e.getQueryParameters() != null && e.getQueryParameters().contains("status=sold"))
                    .findFirst().orElseThrow();
            assertThat(restEp2.getQueryParameters()).contains("status=sold");
        } finally {
            camelContext.stop();
        }
    }

    @Test
    public void shouldUseDefaultSpecificationUri() {
        final RestOpenApiComponent component = new RestOpenApiComponent();

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:getPetById", "getPetById", component,
                Collections.emptyMap());

        assertThat(endpoint.getSpecificationUri()).isEqualTo(RestOpenApiComponent.DEFAULT_SPECIFICATION_URI);
    }

    @Test
    public void shouldUseDefaultSpecificationUriEvenIfHashIsPresent() {
        final RestOpenApiComponent component = new RestOpenApiComponent();

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:#getPetById", "#getPetById",
                component, Collections.emptyMap());

        assertThat(endpoint.getSpecificationUri()).isEqualTo(RestOpenApiComponent.DEFAULT_SPECIFICATION_URI);
    }

    @ParameterizedTest
    @MethodSource("serversOfSpecification")
    void shouldTakeHostAndBasePathFromSameServer(
            List<String> urls, String host, String basePath, String consumerBasePath) {
        final CamelContext camelContext = mock(CamelContext.class);
        when(camelContext.getRestConfiguration()).thenReturn(new RestConfiguration());

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:http://some-uri#getPetById",
                "http://some-uri#getPetById", component, Collections.emptyMap());

        final OpenAPI openapi = new OpenAPI();
        urls.forEach(url -> openapi.addServersItem(new Server().url(url)));

        final Operation operation = new Operation();
        assertThat(endpoint.determineHost(openapi, operation)).isEqualTo(host);
        assertThat(endpoint.determineBasePath(openapi, operation)).isEqualTo(basePath);

        // the consumer has no use for the host, so it serves the API on the path of the first server
        assertThat(endpoint.determineBasePath(openapi)).isEqualTo(consumerBasePath);
        assertThat(RestOpenApiHelper.determineBasePath(camelContext, component, endpoint, openapi))
                .isEqualTo(consumerBasePath);
    }

    static Stream<Arguments> serversOfSpecification() {
        final String prod = "https://api.example.com/v1";
        final String staging = "http://staging.example.com:8080/v2/";
        final String local = "http://localhost:9090";
        return Stream.of(
                Arguments.of(List.of(prod, staging, local), "https://api.example.com", "/v1", "/v1"),
                Arguments.of(List.of(staging, local, prod), "http://staging.example.com:8080", "/v2", "/v2"),
                Arguments.of(List.of(local, prod, staging), "http://localhost:9090", "", ""),
                // the producer needs a host, so an absolute URL is preferred
                Arguments.of(List.of("/v3", prod, staging), "https://api.example.com", "/v1", "/v3"),
                Arguments.of(List.of("{unknown}://host/v3", staging, prod), "http://staging.example.com:8080", "/v2",
                        "{unknown}://host/v3"),
                // without an absolute URL the host is the one of the specification
                Arguments.of(List.of("/v3", "/v4"), "http://some-uri", "/v3", "/v3"));
    }

    @Test
    void shouldTakeHostAndBasePathFromSameServerWithVariables() {
        final CamelContext camelContext = mock(CamelContext.class);
        when(camelContext.getRestConfiguration()).thenReturn(new RestConfiguration());

        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(camelContext);

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:getPetById", "getPetById", component, Collections.emptyMap());

        final OpenAPI openapi = new OpenAPI();
        openapi.addServersItem(new Server().url("https://{region}.example.com/{version}").variables(new ServerVariables()
                .addServerVariable("region", new ServerVariable()._default("eu"))
                .addServerVariable("version", new ServerVariable()._default("v1"))));
        openapi.addServersItem(new Server().url("https://other.example.com/v2"));

        assertThat(endpoint.determineHost(openapi, new Operation())).isEqualTo("https://eu.example.com");
        assertThat(endpoint.determineBasePath(openapi, new Operation())).isEqualTo("/v1");
    }

    @ParameterizedTest
    @CsvSource({
            "https://upload.example.com/files, https://upload.example.com, /files",
            "/files, https://api.example.com, /files" })
    void shouldTakeHostAndBasePathFromServerOfOperation(String url, String host, String basePath) throws Exception {
        final CamelContext camelContext = new DefaultCamelContext();
        final RestOpenApiComponent component = new RestOpenApiComponent(camelContext);
        camelContext.addComponent("rest-openapi", component);
        camelContext.start();

        try {
            final OpenAPI openapi = new OpenAPI();
            openapi.addServersItem(new Server().url("https://api.example.com/v1"));
            final Operation operation = new Operation().operationId("upload").addServersItem(new Server().url(url));

            final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                    "rest-openapi:spec#upload", "spec#upload", component, Collections.emptyMap());
            endpoint.setCamelContext(camelContext);
            endpoint.createProducerFor(openapi, operation, "post", "/images");

            final RestEndpoint delegate = camelContext.getEndpoints().stream()
                    .filter(RestEndpoint.class::isInstance)
                    .map(RestEndpoint.class::cast)
                    .findFirst().orElseThrow();
            assertThat(delegate.getHost()).isEqualTo(host);
            assertThat(delegate.getPath()).isEqualTo(basePath);
        } finally {
            camelContext.stop();
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "application/xml,application/json,application/x-www-form-urlencoded|application/json",
            "text/plain,application/xml|text/plain",
            "application/xml,text/plain|application/xml",
            "application/xml,Application/JSON; charset=utf-8|Application/JSON; charset=utf-8",
            "application/xml,application/json-patch+json|application/xml",
            "application/*,application/xml|application/xml",
            "application/xml|application/xml" })
    void shouldProduceOneContentTypeOfRequestBody(String contentTypes, String expected) {
        final RestOpenApiComponent component = new RestOpenApiComponent();
        component.setCamelContext(mock(CamelContext.class));

        final RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "uri", "remaining", component, Collections.emptyMap());
        endpoint.setHost("http://petstore.openapi.io");

        final Content content = new Content();
        for (String contentType : contentTypes.split(",")) {
            content.addMediaType(contentType, new MediaType());
        }
        final Operation operation = new Operation().operationId("add").requestBody(new RequestBody().content(content));

        assertThat(endpoint.determineEndpointParameters(new OpenAPI(), operation)).containsEntry("produces", expected);
    }

    private static final class RecordingRestOpenApiConsumerFactory extends DefaultComponent
            implements RestOpenApiConsumerFactory {

        private Map<String, Object> parameters;

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer createConsumer(
                CamelContext camelContext, Processor processor, String contextPath, RestConfiguration configuration,
                Map<String, Object> parameters) {
            this.parameters = new HashMap<>(parameters);
            return mock(Consumer.class);
        }

        @Override
        public boolean supportsOAuthProfile() {
            return true;
        }
    }

    private static final class NoOAuthRestOpenApiConsumerFactory extends DefaultComponent
            implements RestOpenApiConsumerFactory {

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer createConsumer(
                CamelContext camelContext, Processor processor, String contextPath, RestConfiguration configuration,
                Map<String, Object> parameters) {
            return mock(Consumer.class);
        }
        // does not override supportsOAuthProfile: the default is false
    }

}
