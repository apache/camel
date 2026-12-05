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
package org.apache.camel.component.microsoft.teams.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.component.microsoft.teams.MicrosoftTeamsException;
import org.apache.camel.component.microsoft.teams.auth.StaticTokenProvider;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

public class GraphClientTest {

    private static final String TOKEN = "SECRET-TOKEN";

    private HttpServer server;
    private String origin;
    private GraphClient client;

    private volatile int status = 200;
    private volatile String responseBody = "{\"value\":[]}";
    private volatile String retryAfter;
    private final AtomicReference<Headers> lastHeaders = new AtomicReference<>();
    private final AtomicReference<String> lastMethod = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final List<String> requests = new ArrayList<>();

    @BeforeEach
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            synchronized (requests) {
                requests.add(exchange.getRequestURI().toString());
            }
            lastHeaders.set(exchange.getRequestHeaders());
            lastMethod.set(exchange.getRequestMethod());
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (retryAfter != null) {
                exchange.getResponseHeaders().add("Retry-After", retryAfter);
            }
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, status == 204 ? -1 : bytes.length);
            if (status != 204) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        origin = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new GraphClient(HttpClient.newHttpClient(), origin + "/v1.0", new StaticTokenProvider(TOKEN));
    }

    @AfterEach
    public void stop() {
        server.stop(0);
    }

    @Test
    public void getSendsBearerToken() {
        JsonObject result = client.get("/teams/t/channels/c/messages");
        assertThat(lastHeaders.get().getFirst("Authorization")).isEqualTo("Bearer " + TOKEN);
        assertThat(lastMethod.get()).isEqualTo("GET");
        assertThat(result.get("value")).isNotNull();
    }

    @Test
    public void relativePathResolvedAgainstBase() {
        client.get("/teams/t/channels/c/messages");
        assertThat(requests.get(0)).isEqualTo("/v1.0/teams/t/channels/c/messages");
    }

    @Test
    public void absoluteUrlOfSameOriginNotRebased() {
        client.get(origin + "/v1.0/next?$skiptoken=abc");
        assertThat(requests.get(0)).isEqualTo("/v1.0/next?$skiptoken=abc");
    }

    @Test
    public void absoluteUrlOfOtherOriginRejectedWithoutSendingToken() {
        assertThatThrownBy(() -> client.get("https://evil.example/steal")).isInstanceOf(MicrosoftTeamsException.class);
        assertThat(requests).isEmpty();
    }

    @Test
    public void postSendsJsonBody() {
        status = 201;
        responseBody = "{\"id\":\"m1\"}";
        JsonObject result = client.post("/teams/t/channels/c/messages", "{\"a\":1}");
        assertThat(lastMethod.get()).isEqualTo("POST");
        assertThat(lastBody.get()).isEqualTo("{\"a\":1}");
        assertThat(lastHeaders.get().getFirst("Content-Type")).startsWith("application/json");
        assertThat(result.getString("id")).isEqualTo("m1");
    }

    @Test
    public void errorMapsStatusAndGraphCode() {
        status = 403;
        responseBody = "{\"error\":{\"code\":\"Forbidden\",\"message\":\"no access\"}}";
        MicrosoftTeamsException e = catchThrowableOfType(MicrosoftTeamsException.class, () -> client.get("/x"));
        assertThat(e.getStatus()).isEqualTo(403);
        assertThat(e.getGraphCode()).isEqualTo("Forbidden");
        assertThat(e.getMessage()).contains("no access");
    }

    @Test
    public void nonJsonErrorBodyStillMapsStatus() {
        status = 500;
        responseBody = "oops";
        MicrosoftTeamsException e = catchThrowableOfType(MicrosoftTeamsException.class, () -> client.get("/x"));
        assertThat(e.getStatus()).isEqualTo(500);
        assertThat(e.getGraphCode()).isNull();
    }

    @Test
    public void throttleCarriesRetryAfter() {
        status = 429;
        retryAfter = "7";
        MicrosoftTeamsException e = catchThrowableOfType(MicrosoftTeamsException.class, () -> client.get("/x"));
        assertThat(e.getStatus()).isEqualTo(429);
        assertThat(e.getRetryAfterSeconds()).isEqualTo(7);
    }

    @Test
    public void throttleWithoutHeaderDefaultsToThirtySeconds() {
        status = 429;
        MicrosoftTeamsException e = catchThrowableOfType(MicrosoftTeamsException.class, () -> client.get("/x"));
        assertThat(e.getRetryAfterSeconds()).isEqualTo(30);
    }

    @Test
    public void throttleRetryAfterIsCapped() {
        status = 429;
        retryAfter = "99999";
        MicrosoftTeamsException e = catchThrowableOfType(MicrosoftTeamsException.class, () -> client.get("/x"));
        assertThat(e.getRetryAfterSeconds()).isEqualTo(3600);
    }

    @Test
    public void emptyBodyGivesEmptyObject() {
        status = 204;
        assertThat(client.get("/x")).isEmpty();
    }

    @Test
    public void webhookPostHasNoAuthHeader() {
        status = 202;
        responseBody = "";
        client.postWebhook(origin + "/hook", "{\"text\":\"hi\"}");
        assertThat(lastHeaders.get().getFirst("Authorization")).isNull();
        assertThat(lastBody.get()).isEqualTo("{\"text\":\"hi\"}");
    }

    @Test
    public void webhookErrorMapsStatus() {
        status = 400;
        responseBody = "bad";
        MicrosoftTeamsException e
                = catchThrowableOfType(MicrosoftTeamsException.class, () -> client.postWebhook(origin + "/hook", "{}"));
        assertThat(e.getStatus()).isEqualTo(400);
    }

    @Test
    public void exceptionMessageHasNoToken() {
        status = 401;
        responseBody = "{\"error\":{\"code\":\"InvalidAuthenticationToken\",\"message\":\"bad\"}}";
        MicrosoftTeamsException e = catchThrowableOfType(MicrosoftTeamsException.class, () -> client.get("/x"));
        assertThat(e.getMessage()).doesNotContain(TOKEN);
    }

    @Test
    public void nonObjectErrorFieldStillGivesTypedThrottleException() {
        status = 429;
        retryAfter = "5";
        responseBody = "{\"error\":\"throttled\"}";
        MicrosoftTeamsException e = catchThrowableOfType(MicrosoftTeamsException.class, () -> client.get("/x"));
        assertThat(e.getStatus()).isEqualTo(429);
        assertThat(e.getRetryAfterSeconds()).isEqualTo(5);
    }

    @Test
    public void invalidWebhookUrlErrorDoesNotRevealTheUrl() {
        MicrosoftTeamsException e = catchThrowableOfType(MicrosoftTeamsException.class,
                () -> client.postWebhook("https://h.example/invoke?sig=SECRETSIG &x=1", "{}"));
        assertThat(e).hasMessageNotContaining("SECRETSIG");
    }
}
