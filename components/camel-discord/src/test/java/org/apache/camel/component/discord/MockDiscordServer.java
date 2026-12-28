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
package org.apache.camel.component.discord;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A local stand-in for the REST API of Discord: it records every request and answers first with the queued responses,
 * in order, and then with what the handler returns. A handler that blocks does not hold up other requests. It listens
 * on a free port.
 */
public final class MockDiscordServer implements AutoCloseable {

    public record Request(String method, String uri, Headers headers, String body) {
    }

    public record Response(int status, String body, Map<String, String> headers, Ending ending) {
        public Response(int status, String body) {
            this(status, body, Map.of());
        }

        public Response(int status, String body, Map<String, String> headers) {
            this(status, body, headers, Ending.COMPLETE);
        }
    }

    /** How the answer to a request ends. */
    public enum Ending {
        COMPLETE,
        /** The headers and the start of the body are sent, and then nothing more. */
        STALLED,
        /** The connection is closed without an answer. */
        DROPPED
    }

    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final Queue<Response> queued = new ConcurrentLinkedQueue<>();
    private volatile Function<Request, Response> handler = request -> new Response(200, "{}");

    public MockDiscordServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.setExecutor(executor);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void enqueue(Response... responses) {
        queued.addAll(List.of(responses));
    }

    public void respondWith(Function<Request, Response> handler) {
        this.handler = handler;
    }

    public List<Request> requests() {
        return requests;
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        Request request = new Request(
                exchange.getRequestMethod(), exchange.getRequestURI().toString(), exchange.getRequestHeaders(),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        requests.add(request);
        Response response = queued.poll();
        if (response == null) {
            response = handler.apply(request);
        }
        if (response.ending() == Ending.DROPPED) {
            exchange.close();
            return;
        }
        response.headers().forEach(exchange.getResponseHeaders()::add);
        byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        if (response.ending() == Ending.STALLED) {
            exchange.sendResponseHeaders(response.status(), bytes.length + 1L);
            exchange.getResponseBody().write(bytes);
            exchange.getResponseBody().flush();
            return;
        }
        exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }
}
