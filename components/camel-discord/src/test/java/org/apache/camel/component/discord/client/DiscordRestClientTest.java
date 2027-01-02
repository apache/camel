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
package org.apache.camel.component.discord.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.component.discord.MockDiscordServer;
import org.apache.camel.component.discord.MockDiscordServer.Request;
import org.apache.camel.component.discord.MockDiscordServer.Response;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class DiscordRestClientTest {

    private static final Response CREATED = new Response(200, "{\"id\":\"9\"}");

    private final HttpClient http = HttpClient.newHttpClient();
    private MockDiscordServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = new MockDiscordServer();
    }

    @AfterEach
    void stopServer() {
        server.close();
        http.close();
    }

    @Test
    void postsTheMessageWithTheExpectedHeaders() throws Exception {
        server.enqueue(CREATED);
        JsonObject payload = message();

        JsonObject result = client(3).createMessage("123", payload).get(10, TimeUnit.SECONDS);

        assertThat(result.get("id")).isEqualTo("9");
        assertThat(server.requests()).hasSize(1);
        Request request = server.requests().get(0);
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/channels/123/messages");
        assertThat(request.headers().getFirst("Authorization")).isEqualTo("Bot tok");
        assertThat(request.headers().getFirst("Content-Type")).isEqualTo("application/json");
        assertThat(request.headers().getFirst("User-Agent"))
                .isEqualTo("DiscordBot (https://camel.apache.org, 4.25.0)");
        assertThat(json(request.body()).get("content")).isEqualTo("hello");
        assertThat(payload).containsOnlyKeys("content");
    }

    @Test
    void keepsTheNonceOfTheCaller() throws Exception {
        JsonObject payload = message();
        payload.put("nonce", "mine");

        client(3).createMessage("123", payload).get(10, TimeUnit.SECONDS);

        assertThat(json(server.requests().get(0).body()).get("nonce")).isEqualTo("mine");
    }

    @Test
    void getsTheGatewayOfTheBot() throws Exception {
        server.enqueue(new Response(200, "{\"url\":\"wss://gateway.example\"}"));

        JsonObject result = client(3).getGatewayBot().get(10, TimeUnit.SECONDS);

        assertThat(result.get("url")).isEqualTo("wss://gateway.example");
        Request request = server.requests().get(0);
        assertThat(request.method()).isEqualTo("GET");
        assertThat(request.uri()).isEqualTo("/gateway/bot");
        assertThat(request.headers().getFirst("Authorization")).isEqualTo("Bot tok");
    }

    @Test
    void asksForTheGatewayOnlyOnce() throws Exception {
        server.enqueue(new Response(503, ""));

        assertThat(failure(client(3).getGatewayBot()).getStatus()).isEqualTo(503);
        assertThat(server.requests()).hasSize(1);
    }

    @Test
    void waitsForRetryAfterThenSucceeds() throws Exception {
        server.enqueue(new Response(429, "{\"retry_after\":0.05}"), CREATED);

        JsonObject result = client(3).createMessage("123", message()).get(10, TimeUnit.SECONDS);

        assertThat(result.get("id")).isEqualTo("9");
        assertThat(server.requests()).hasSize(2);
    }

    @Test
    void fallsBackToTheRetryAfterHeader() throws Exception {
        // longer than the limit: only a client that reads the header gives up, the default of 1 s would retry
        server.respondWith(request -> new Response(429, "slow down", Map.of("Retry-After", "3600")));

        assertThat(failure(client(3).createMessage("123", message())).getStatus()).isEqualTo(429);
        assertThat(server.requests()).hasSize(1);
    }

    @Test
    void aStalledBodyFailsAndReleasesTheConnection() throws Exception {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<Boolean> closedByClient = CompletableFuture.supplyAsync(() -> stallAfterOneByte(socket));
            DiscordRestClient client = new DiscordRestClient(
                    http, "http://127.0.0.1:" + socket.getLocalPort(), "tok", "4.25.0", 3, Duration.ofMillis(500));

            DiscordException error = failure(client.getGatewayBot());

            assertThat(error.getStatus()).isZero();
            // which of the two timeouts comes first depends on the Java version
            assertThat(error.getCause()).isInstanceOfAny(TimeoutException.class, HttpTimeoutException.class);
            assertThat(closedByClient.get(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void aCancelledCallIsNotSentAgain() {
        server.respondWith(request -> new Response(429, "{\"retry_after\":0.2}"));
        CompletableFuture<JsonObject> result = client(3).createMessage("123", message());
        await().atMost(Duration.ofSeconds(10)).until(() -> server.requests().size() == 1);

        result.cancel(true);

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(10))
                .until(() -> server.requests().size() == 1);
    }

    @ParameterizedTest
    @ValueSource(ints = { 500, 502, 503, 504 })
    void retriesAServerErrorWithTheSameNonce(int status) throws Exception {
        server.enqueue(new Response(status, ""), CREATED);

        client(3).createMessage("123", message()).get(10, TimeUnit.SECONDS);

        assertThat(server.requests()).hasSize(2);
        JsonObject first = json(server.requests().get(0).body());
        JsonObject second = json(server.requests().get(1).body());
        assertThat((String) first.get("nonce")).isNotEmpty().hasSizeLessThanOrEqualTo(25)
                .isEqualTo(second.get("nonce"));
        assertThat(first.get("enforce_nonce")).isEqualTo(true);
        assertThat(second.get("enforce_nonce")).isEqualTo(true);
    }

    @Test
    void stopsAfterMaxRetries() throws Exception {
        server.respondWith(request -> new Response(429, "{\"retry_after\":0.01}"));

        DiscordException error = failure(client(2).createMessage("123", message()));

        assertThat(error.getStatus()).isEqualTo(429);
        assertThat(server.requests()).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void doesNotRetryWithoutRetries(int maxRetries) throws Exception {
        server.respondWith(request -> new Response(429, "{\"retry_after\":0.01}"));

        assertThat(failure(client(maxRetries).createMessage("123", message())).getStatus()).isEqualTo(429);
        assertThat(server.requests()).hasSize(1);
    }

    @Test
    void doesNotWaitLongerThanTheLimit() throws Exception {
        server.respondWith(request -> new Response(429, "{\"retry_after\":3600}"));

        assertThat(failure(client(3).createMessage("123", message())).getStatus()).isEqualTo(429);
        assertThat(server.requests()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(ints = { 400, 401, 403, 404 })
    void doesNotRetryAClientError(int status) throws Exception {
        server.respondWith(request -> new Response(status, "{}"));

        assertThat(failure(client(3).createMessage("123", message())).getStatus()).isEqualTo(status);
        assertThat(server.requests()).hasSize(1);
    }

    @Test
    void reportsDiscordsOwnError() throws Exception {
        server.enqueue(new Response(
                400, "{\"message\":\"Invalid Form Body\",\"code\":50035,\"errors\":{\"content\":{}}}"));

        DiscordException error = failure(client(3).createMessage("123", message()));

        assertThat(error.getCode()).isEqualTo(50035);
        assertThat(error.getMessage()).contains("Invalid Form Body");
    }

    @ParameterizedTest
    @ValueSource(ints = { 401, 500 })
    void noErrorOfAnAnswerContainsTheToken(int status) throws Exception {
        server.respondWith(request -> new Response(status, "{\"message\":\"no\"}"));
        DiscordRestClient client = new DiscordRestClient(http, server.baseUrl(), "s3cr3t", "4.25.0", 0);

        assertThat(trace(failure(client.createMessage("123", message())))).doesNotContain("s3cr3t");
    }

    @Test
    void noConnectionErrorContainsTheToken() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        DiscordRestClient client = new DiscordRestClient(http, "http://127.0.0.1:" + port, "s3cr3t", "4.25.0", 3);

        DiscordException error = failure(client.createMessage("123", message()));

        assertThat(error.getStatus()).isZero();
        assertThat(error).hasCauseInstanceOf(IOException.class);
        assertThat(trace(error)).doesNotContain("s3cr3t");
    }

    @Test
    void noErrorOfAnUnusableTokenContainsIt() throws Exception {
        DiscordRestClient client = new DiscordRestClient(http, server.baseUrl(), "s3cr3t\nrest", "4.25.0", 3);

        assertThat(trace(failure(client.createMessage("123", message())))).doesNotContain("s3cr3t");
        assertThat(trace(failure(client.getGatewayBot()))).doesNotContain("s3cr3t");
        assertThat(server.requests()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "<html>", "[]", "" })
    void aBodyThatIsNotJsonIsADiscordException(String body) throws Exception {
        server.enqueue(new Response(200, body));

        assertThat(failure(client(3).createMessage("123", message())).getStatus()).isEqualTo(200);
    }

    // answers with headers and one byte of the body, then says nothing: true if the client closes the connection
    private static boolean stallAfterOneByte(ServerSocket server) {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(5000);
            InputStream in = socket.getInputStream();
            in.read(new byte[8192]);
            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n{"
                    .getBytes(StandardCharsets.US_ASCII));
            try {
                while (in.read() != -1) {
                    // the rest of the request
                }
                return true;
            } catch (SocketTimeoutException e) {
                return false;
            } catch (SocketException e) {
                return true;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private DiscordRestClient client(int maxRetries) {
        return new DiscordRestClient(http, server.baseUrl() + "/", "tok", "4.25.0", maxRetries);
    }

    private static JsonObject message() {
        JsonObject payload = new JsonObject();
        payload.put("content", "hello");
        return payload;
    }

    private static JsonObject json(String body) throws DeserializationException {
        return (JsonObject) Jsoner.deserialize(body);
    }

    // handle() on the returned future sees the exception as it was set, so a wrapped one fails the assertion
    private static DiscordException failure(CompletableFuture<?> future) throws Exception {
        Throwable failure = future.handle((value, error) -> error).get(10, TimeUnit.SECONDS);
        assertThat(failure).isInstanceOf(DiscordException.class);
        return (DiscordException) failure;
    }

    private static String trace(Throwable error) {
        StringWriter trace = new StringWriter();
        error.printStackTrace(new PrintWriter(trace));
        return trace.toString();
    }
}
