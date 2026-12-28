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
package org.apache.camel.component.workday;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.Exchange;
import org.apache.camel.component.workday.producer.WorkdayReportProducer;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The oauthProfile option with the refresh token grant of camel-oauth, against a local token endpoint and report.
 */
class WorkdayOAuthProfileTest extends CamelTestSupport {

    private static final String REPORT = "{\"Report_Entry\":[]}";

    private final List<String> tokenRequests = new CopyOnWriteArrayList<>();
    private final List<String> reportRequests = new CopyOnWriteArrayList<>();
    private final List<String> cookies = new CopyOnWriteArrayList<>();
    // the access tokens that Workday refuses
    private final List<String> refused = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private WorkdayReportProducer producer;

    @Override
    protected Properties useOverridePropertiesWithPropertiesComponent() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/token", this::handleToken);
        server.createContext("/ccx/service", this::handleReport);
        server.start();

        Properties properties = new Properties();
        properties.setProperty("camel.oauth.workday.grant-type", "refresh-token");
        properties.setProperty("camel.oauth.workday.client-id", "my-client");
        properties.setProperty("camel.oauth.workday.client-secret", "my-secret");
        // camel-oauth caches the tokens for all contexts, so each test has its own refresh token
        properties.setProperty("camel.oauth.workday.refresh-token", UUID.randomUUID().toString());
        properties.setProperty("camel.oauth.workday.token-endpoint", "http://" + host() + "/token");
        properties.setProperty("camel.oauth.workday.allow-insecure-http", "true");
        return properties;
    }

    @AfterEach
    void stop() throws Exception {
        if (producer != null) {
            producer.stop();
        }
        server.stop(0);
    }

    @Test
    void accessTokenIsReusedForTheNextExchange() throws Exception {
        assertEquals(REPORT, send("").getMessage().getBody(String.class));
        assertEquals(REPORT, send("").getMessage().getBody(String.class));

        assertEquals(1, tokenRequests.size());
        assertTrue(tokenRequests.get(0).startsWith("grant_type=refresh_token&"), tokenRequests.get(0));
        assertEquals(List.of("Bearer access-1", "Bearer access-1"), reportRequests);
        // Workday must not recognise the caller of the previous exchange
        assertTrue(cookies.isEmpty(), () -> "Cookies sent: " + cookies);
    }

    @Test
    void refusedAccessTokenIsReplacedOnce() throws Exception {
        send("");
        refused.add("Bearer access-1");

        assertEquals(REPORT, send("").getMessage().getBody(String.class));
        assertEquals(List.of("Bearer access-1", "Bearer access-1", "Bearer access-2"), reportRequests);

        // the new token is cached
        send("");
        assertEquals(2, tokenRequests.size());
    }

    @Test
    void secondRefusalFailsTheExchange() {
        refused.addAll(List.of("Bearer access-1", "Bearer access-2"));

        Exception e = assertThrows(IllegalStateException.class, () -> send(""));

        assertTrue(e.getMessage().contains("401"), e.getMessage());
        assertEquals(List.of("Bearer access-1", "Bearer access-2"), reportRequests);
    }

    @Test
    void oauthProfileTakesPrecedenceOverTheCredentials() throws Exception {
        send("&clientId=other&clientSecret=other&tokenRefresh=other");

        assertEquals(List.of("Bearer access-1"), reportRequests);
    }

    @Test
    void credentialsAreNotRequiredWithOauthProfile() {
        WorkdayEndpoint endpoint = context.getEndpoint(uri(""), WorkdayEndpoint.class);

        assertEquals("workday", endpoint.getWorkdayConfiguration().getOauthProfile());
        assertNull(endpoint.getWorkdayConfiguration().getClientId());
        // it is an option of the endpoint, and not a parameter of the report
        assertTrue(endpoint.getWorkdayConfiguration().getParameters().isEmpty());
    }

    private Exchange send(String options) throws Exception {
        if (producer == null) {
            producer = new WorkdayReportProducer(context.getEndpoint(uri(options), WorkdayEndpoint.class)) {
                @Override
                public String prepareUri(WorkdayConfiguration configuration) {
                    // the local server has no TLS
                    return super.prepareUri(configuration).replace("https://", "http://");
                }
            };
            producer.start();
        }
        Exchange exchange = new DefaultExchange(context);
        producer.process(exchange);
        return exchange;
    }

    private String uri(String options) {
        return "workday:report:/ISU_Camel/Employees?host=" + host() + "&tenant=camel&oauthProfile=workday" + options;
    }

    private String host() {
        return "127.0.0.1:" + server.getAddress().getPort();
    }

    private void handleToken(HttpExchange http) throws IOException {
        tokenRequests.add(new String(http.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        answer(http, 200, "{\"access_token\":\"access-" + tokenRequests.size()
                          + "\",\"token_type\":\"Bearer\",\"expires_in\":3600}");
    }

    private void handleReport(HttpExchange http) throws IOException {
        String authorization = http.getRequestHeaders().getFirst("Authorization");
        reportRequests.add(authorization);
        if (http.getRequestHeaders().containsKey("Cookie")) {
            cookies.add(http.getRequestHeaders().getFirst("Cookie"));
        }
        http.getResponseHeaders().add("Set-Cookie", "session=1; Path=/");
        boolean accepted = !refused.contains(authorization);
        answer(http, accepted ? 200 : 401, accepted ? REPORT : "{\"error\":\"invalid token\"}");
    }

    private static void answer(HttpExchange http, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        http.getResponseHeaders().add("Content-Type", "application/json");
        http.sendResponseHeaders(status, bytes.length);
        http.getResponseBody().write(bytes);
        http.close();
    }
}
