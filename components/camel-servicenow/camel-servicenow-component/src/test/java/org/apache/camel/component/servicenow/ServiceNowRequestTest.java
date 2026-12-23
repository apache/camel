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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Checks the method, path, query and body of the requests that the producer sends for a resource and action, against a
 * local server in place of the ServiceNow instance.
 */
class ServiceNowRequestTest {

    private static final String SYS_ID = "0123456789abcdef0123456789abcdef";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> queries = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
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
        queries.add(String.valueOf(exchange.getRequestURI().getRawQuery()));
        bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

        String response = "{\"result\":{\"sys_id\":\"" + SYS_ID + "\"}}";
        byte[] body = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private Exchange send(String options, Map<String, Object> headers, Object body) throws Exception {
        ServiceNowEndpoint endpoint = context.getEndpoint(
                "servicenow:test?userName=user&password=password" + options, ServiceNowEndpoint.class);
        endpoint.getConfiguration().setApiUrl("http://localhost:" + server.getAddress().getPort() + "/api");

        try (ProducerTemplate template = context.createProducerTemplate()) {
            return template.send(endpoint, exchange -> {
                headers.forEach(exchange.getIn()::setHeader);
                exchange.getIn().setBody(body);
            });
        }
    }

    @Test
    void retrieveCartWithoutSubjectGetsTheCart() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_SERVICE_CATALOG_CARTS,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE), null);

        assertNull(exchange.getException());
        assertEquals(List.of("GET /api/sn_sc/servicecatalog/cart"), requests);
    }

    @Test
    void retrieveCartWithCheckoutSubjectChecksOutTheCart() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_SERVICE_CATALOG_CARTS,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.ACTION_SUBJECT, ServiceNowConstants.ACTION_SUBJECT_CHECKOUT), null);

        assertNull(exchange.getException());
        assertEquals(List.of("POST /api/sn_sc/servicecatalog/cart/checkout"), requests);
    }

    @Test
    void retrieveItemBySysIdUsesTheServiceCatalogPath() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_SERVICE_CATALOG_ITEMS,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.PARAM_SYS_ID, SYS_ID), null);

        assertNull(exchange.getException());
        assertEquals(List.of("GET /api/sn_sc/servicecatalog/items/" + SYS_ID), requests);
    }

    @Test
    void checkoutGuidePostsToCheckoutGuide() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_SERVICE_CATALOG_ITEMS,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.ACTION_SUBJECT, ServiceNowConstants.ACTION_SUBJECT_CHECKOUT_GUIDE,
                ServiceNowConstants.PARAM_SYS_ID, SYS_ID), Map.of("variables", Map.of()));

        assertNull(exchange.getException());
        assertEquals(List.of("POST /api/sn_sc/servicecatalog/items/" + SYS_ID + "/checkout_guide"), requests);
    }

    @Test
    void submitGuidePostsToSubmitGuide() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_SERVICE_CATALOG_ITEMS,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.ACTION_SUBJECT, ServiceNowConstants.ACTION_SUBJECT_SUBMIT_GUIDE,
                ServiceNowConstants.PARAM_SYS_ID, SYS_ID), Map.of("variables", Map.of()));

        assertNull(exchange.getException());
        assertEquals(List.of("POST /api/sn_sc/servicecatalog/items/" + SYS_ID + "/submit_guide"), requests);
    }

    @Test
    void addToCartSendsTheBody() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_SERVICE_CATALOG_ITEMS,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_CREATE,
                ServiceNowConstants.ACTION_SUBJECT, ServiceNowConstants.ACTION_SUBJECT_CART,
                ServiceNowConstants.PARAM_SYS_ID, SYS_ID), Map.of("sysparm_quantity", "2"));

        assertNull(exchange.getException());
        assertEquals(List.of("POST /api/sn_sc/servicecatalog/items/" + SYS_ID + "/add_to_cart"), requests);
        assertEquals(List.of("{\"sysparm_quantity\":\"2\"}"), bodies);
    }

    @ParameterizedTest
    @ValueSource(strings = { "FUJI", "HELSINKI" })
    void aggregateSendsTheQueryOnce(String release) throws Exception {
        Exchange exchange = send("&table=incident&release=" + release, Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_AGGREGATE,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.SYSPARM_QUERY, "active=true"), null);

        assertNull(exchange.getException());
        assertEquals(List.of("GET /api/now/stats/incident"), requests);
        assertEquals(1, queries.get(0).split("sysparm_query=active%3Dtrue", -1).length - 1, queries.get(0));
    }

    @Test
    void fujiImportRetrieveUsesTheActionAndApiVersionHeaders() throws Exception {
        Exchange exchange = send("&table=u_import&release=FUJI", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_IMPORT,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.API_VERSION, "v1",
                ServiceNowConstants.PARAM_SYS_ID, SYS_ID), null);

        assertNull(exchange.getException());
        assertEquals(List.of("GET /api/now/v1/import/u_import/" + SYS_ID), requests);
    }

    @Test
    void attachmentUploadUsesTheTableOption() throws Exception {
        Exchange exchange = send("&table=incident", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_ATTACHMENT,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_UPLOAD,
                ServiceNowConstants.CONTENT_TYPE, "text/plain",
                ServiceNowConstants.PARAM_FILE_NAME, "my-content.txt",
                ServiceNowConstants.PARAM_TABLE_SYS_ID, SYS_ID), "hello");

        assertNull(exchange.getException());
        assertEquals(List.of("POST /api/now/attachment/file"), requests);
        assertEquals(List.of("file_name=my-content.txt&table_name=incident&table_sys_id=" + SYS_ID), queries);
    }

    @Test
    void responseModelHeaderSelectsTheResponseModel() throws Exception {
        Exchange exchange = send("", Map.of(
                ServiceNowConstants.RESOURCE, ServiceNowConstants.RESOURCE_SERVICE_CATALOG_CARTS,
                ServiceNowConstants.ACTION, ServiceNowConstants.ACTION_RETRIEVE,
                ServiceNowConstants.REQUEST_MODEL, Map.class,
                ServiceNowConstants.RESPONSE_MODEL, String.class), null);

        assertNull(exchange.getException());
        assertEquals("{\"sys_id\":\"" + SYS_ID + "\"}", exchange.getMessage().getBody());
    }

    @Test
    void unsupportedReleaseFailsWithAClearMessage() {
        ServiceNowEndpoint endpoint = context.getEndpoint(
                "servicenow:test?userName=user&password=password&release=GENEVA", ServiceNowEndpoint.class);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::createProducer);
        assertEquals("The ServiceNow release GENEVA is not supported, use FUJI or HELSINKI", e.getMessage());
    }
}
