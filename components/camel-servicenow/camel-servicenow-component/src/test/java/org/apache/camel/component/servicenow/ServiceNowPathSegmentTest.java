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
package org.apache.camel.component.servicenow;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.core.MediaType;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the path of the requests that the client and the producer send, against a local server in place of the
 * ServiceNow instance.
 */
class ServiceNowPathSegmentTest {

    private static final String SYS_ID = "0123456789abcdef0123456789abcdef";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private CamelContext context;
    private HttpServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", this::handle);
        server.start();

        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath());
        authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
        exchange.getRequestBody().readAllBytes();

        // an import answers with the record that the import set inserted into its target table
        String response = HttpMethod.POST.equals(exchange.getRequestMethod())
                ? "{\"import_set\":\"ISET0001\",\"staging_table\":\"u_import\",\"result\":"
                  + "[{\"table\":\"u_target/table\",\"status\":\"inserted\",\"sys_id\":\"a%2Fb\"}]}"
                : "{\"result\":{\"sys_id\":\"" + SYS_ID + "\"}}";
        byte[] body = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private String apiUrl() {
        return "http://localhost:" + server.getAddress().getPort() + "/api";
    }

    private ServiceNowClient client() {
        ServiceNowConfiguration configuration = new ServiceNowConfiguration();
        configuration.setApiUrl(apiUrl());
        configuration.setUserName("user");
        configuration.setPassword("password");
        return new ServiceNowClient(context, configuration);
    }

    private Exchange send(String options, Map<String, Object> headers, Object body) throws Exception {
        ServiceNowEndpoint endpoint = context.getEndpoint(
                "servicenow:test?userName=user&password=password" + options, ServiceNowEndpoint.class);
        endpoint.getConfiguration().setApiUrl(apiUrl());

        try (ProducerTemplate template = context.createProducerTemplate()) {
            return template.send(endpoint, exchange -> {
                headers.forEach(exchange.getIn()::setHeader);
                exchange.getIn().setBody(body);
            });
        }
    }

    @Test
    void valuesThatAreOneSegmentAreSentAsTheyAre() throws Exception {
        client().reset()
                .types(MediaType.APPLICATION_JSON_TYPE)
                .path("now")
                .path("v1")
                .path("table")
                .path("u_my_table")
                .path(SYS_ID)
                .invoke(HttpMethod.GET);

        assertEquals(List.of("GET /api/now/v1/table/u_my_table/" + SYS_ID), requests);
        assertEquals(List.of("Basic " + Base64.getEncoder().encodeToString("user:password".getBytes(StandardCharsets.UTF_8))),
                authorizations);
    }

    @Test
    void emptyValuesAddNoSegment() throws Exception {
        client().reset()
                .types(MediaType.APPLICATION_JSON_TYPE)
                .path("now")
                .path(null)
                .path("")
                .path("table")
                .path("incident")
                .invoke(HttpMethod.GET);

        assertEquals(List.of("GET /api/now/table/incident"), requests);
    }

    @Test
    void reservedCharactersAreEncodedInTheirSegment() throws Exception {
        client().reset()
                .types(MediaType.APPLICATION_JSON_TYPE)
                .path("now")
                .path("table")
                .path("u_my/table")
                .path("a%2Fb c:d?e#f")
                .invoke(HttpMethod.GET);

        assertEquals(List.of("GET /api/now/table/u_my%2Ftable/a%252Fb%20c%3Ad%3Fe%23f"), requests);
    }

    @Test
    void tableSysIdAndApiVersionHeadersAreSentAsOneSegmentEach() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_TABLE,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.API_VERSION, "v2",
                ServiceNowConstants.PARAM_TABLE_NAME, "u_my/table",
                ServiceNowConstants.PARAM_SYS_ID, "a/b"), null);

        assertNull(exchange.getException());
        assertEquals(List.of("GET /api/now/v2/table/u_my%2Ftable/a%2Fb"), requests);
    }

    @Test
    void userIdHeaderIsSentAsOneSegment() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_SERVICE_CATALOG_CARTS,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.ACTION_SUBJECT, ServiceNowConstants.ACTION_SUBJECT_DELIVERY_ADDRESS,
                ServiceNowConstants.PARAM_USER_ID, "jane doe/1"), null);

        assertNull(exchange.getException());
        assertEquals(List.of("GET /api/sn_sc/servicecatalog/cart/delivery_address/jane%20doe%2F1"), requests);
    }

    @Test
    void importTargetRecordIsRetrievedWithTheTableAndSysIdOfTheResultAsOneSegmentEach() throws Exception {
        Exchange exchange = send("&retrieveTargetRecordOnImport=true", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_IMPORT,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_CREATE,
                ServiceNowConstants.PARAM_TABLE_NAME, "u_import"), Map.of("u_name", "value"));

        assertNull(exchange.getException());
        assertEquals(List.of("POST /api/now/import/u_import", "GET /api/now/table/u_target%2Ftable/a%252Fb"), requests);
    }

    @ParameterizedTest
    @ValueSource(strings = { ".", ".." })
    void dotSegmentFailsTheExchangeBeforeAnyRequest(String sysId) throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_TABLE,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.PARAM_TABLE_NAME, "incident",
                ServiceNowConstants.PARAM_SYS_ID, sysId), null);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(requests.isEmpty());
    }
}
