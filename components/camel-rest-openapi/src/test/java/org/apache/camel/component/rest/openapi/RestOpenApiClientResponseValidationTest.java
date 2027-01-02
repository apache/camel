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

import io.swagger.v3.oas.models.OpenAPI;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.component.platform.http.PlatformHttpEndpoint;
import org.apache.camel.component.platform.http.spi.PlatformHttpConsumer;
import org.apache.camel.component.platform.http.spi.PlatformHttpConsumerAware;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * clientResponseValidation checks the Content-Type and the required headers of the response against the specification,
 * as the Rest DSL does.
 */
class RestOpenApiClientResponseValidationTest extends ManagedCamelTestSupport {

    private static final String MISSING_HEADER = "Some of the response HTTP headers are missing.";

    private CamelContext camelContext;

    @BeforeEach
    public void createContext() throws Exception {
        initializeContextForComponent("rest-openapi");
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:getOrder")
                        .setBody(constant("{}"))
                        .setHeader(Exchange.HTTP_RESPONSE_CODE, header("code"))
                        .setHeader(Exchange.CONTENT_TYPE, header("type"));
            }
        };
    }

    @Override
    protected CamelContext createCamelContext(String componentName) {
        camelContext = new DefaultCamelContext();
        camelContext.addComponent("platform-http", mock(PlatformHttpComponent.class));
        return camelContext;
    }

    private Exchange get(int code, String contentType, String... headers) throws Exception {
        String specificationResource = "response-validation.yaml";
        OpenAPI openApi = RestOpenApiEndpoint.loadSpecificationFrom(camelContext, specificationResource);

        DefaultRestOpenapiProcessorStrategy strategy = new DefaultRestOpenapiProcessorStrategy();
        strategy.setCamelContext(camelContext);

        RestOpenApiEndpoint endpoint = new RestOpenApiEndpoint(
                "rest-openapi:" + specificationResource, specificationResource, new RestOpenApiComponent(), null);
        endpoint.setClientResponseValidation(true);

        RestOpenApiProcessor processor = new RestOpenApiProcessor(endpoint, openApi, "", null, strategy);
        processor.setCamelContext(camelContext);
        PlatformHttpConsumerAware consumerAware = mock(PlatformHttpConsumerAware.class);
        PlatformHttpConsumer consumer = mock(PlatformHttpConsumer.class);
        PlatformHttpEndpoint platformHttpEndpoint = mock(PlatformHttpEndpoint.class);
        when(consumerAware.getPlatformHttpConsumer()).thenReturn(consumer);
        when(consumer.getEndpoint()).thenReturn(platformHttpEndpoint);
        when(platformHttpEndpoint.getServiceUrl()).thenReturn("http://localhost:8080");
        processor.setPlatformHttpConsumer(consumerAware);
        processor.afterPropertiesConfigured(camelContext);

        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setHeader(Exchange.HTTP_PATH, "/orders");
        exchange.getMessage().setHeader(Exchange.HTTP_METHOD, "GET");
        exchange.getMessage().setHeader("code", code);
        exchange.getMessage().setHeader("type", contentType);
        for (String header : headers) {
            exchange.getMessage().setHeader(header, "1");
        }
        processor.process(exchange, done -> {
        });
        return exchange;
    }

    @ParameterizedTest
    @CsvSource({
            "200, application/json",
            "200, application/json; charset=utf-8",
            "200, application/xml",
            // no content in the specification, so the content of the default response does not apply
            "204, text/plain",
            // the range 4XX has precedence over the default response
            "404, text/plain",
            "409, text/csv",
            // any content type
            "202, text/plain",
            "203, application/xml",
            "500, application/problem+json" })
    void testValidContentType(int code, String contentType) throws Exception {
        Exchange exchange = get(code, contentType, "x-total", "x-reason");

        assertEquals("{}", exchange.getMessage().getBody());
        assertEquals(code, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
    }

    @ParameterizedTest
    @CsvSource({
            "200, text/plain",
            "404, application/json",
            "409, text/plain",
            "500, text/plain" })
    void testInvalidContentType(int code, String contentType) throws Exception {
        Exchange exchange = get(code, contentType, "X-Total", "X-Reason");

        assertEquals("Invalid content-type: " + contentType + " for response code: " + code,
                exchange.getMessage().getBody());
        assertEquals(500, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
    }

    @ParameterizedTest
    @CsvSource({
            "200, application/json, X-Optional, true",
            "200, application/json, X-Total, false",
            // the required header of 200 is not required for the other responses
            "204, , X-Optional, false",
            // the header of the 4XX range
            "404, text/plain, X-Total, true",
            "404, text/plain, X-Reason, false" })
    void testRequiredHeader(int code, String contentType, String header, boolean missing) throws Exception {
        Exchange exchange = get(code, contentType, header);

        assertEquals(missing ? MISSING_HEADER : "{}", exchange.getMessage().getBody());
        assertEquals(missing ? 500 : code, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
    }
}
