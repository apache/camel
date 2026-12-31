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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.util.IOHelper;
import org.apache.camel.util.json.JsonObject;

/**
 * A route of a running integration that takes HTTP requests: it starts from platform-http, or is one of the Rest DSL
 * (CAMEL-29019). A recorded request is sent to it as an HTTP client does, to the HTTP server of the integration.
 * <p>
 * The server gives a request to the route whose path and methods fit, whatever route is asked for. A request that does
 * not fit the route is therefore not sent: it could run another route, whose external calls were not checked.
 */
final class HttpRoute {

    private static final String PLATFORM_HTTP = "platform-http";
    // {name}, or a :name of Vert.x at the start of a segment
    private static final Pattern PARAMETER = Pattern.compile("\\{([^/}]+)}|^:(\\w+)$");
    private static final Pattern NOT_URI = Pattern.compile("[^A-Za-z0-9\\-._~:/?@!$&'()*+,;=%]|%(?![0-9a-fA-F]{2})");
    // set by the HTTP client, or about the connection of the recorded request; an answer that is compressed cannot be
    // compared
    private static final Set<String> CONNECTION_HEADERS
            = Set.of("accept-encoding", "connection", "content-length", "expect", "host", "http2-settings", "keep-alive",
                    "proxy-connection", "te", "trailer", "transfer-encoding", "upgrade");

    /** A path the route serves, and the methods (empty for any), such as GET /orders/{id}. */
    private record Service(List<String> methods, String path, boolean prefix) {

        @Override
        public String toString() {
            return (methods.isEmpty() ? "" : String.join(",", methods) + " ") + path + (prefix ? "*" : "");
        }
    }

    private final String server;
    private final String serverPath;
    private final boolean unknownServerPath;
    private final List<Service> services;
    private final boolean platformHttp;

    private HttpRoute(
                      String server, String serverPath, boolean unknownServerPath, List<Service> services,
                      boolean platformHttp) {
        this.server = server;
        this.serverPath = serverPath;
        this.unknownServerPath = unknownServerPath;
        this.services = services;
        this.platformHttp = platformHttp;
    }

    /**
     * The route as one that takes HTTP requests.
     *
     * @param  status the status of the integration
     * @return        the route, or null when platform-http does not serve it, or its HTTP server is not known
     */
    static HttpRoute of(JsonObject status, String routeId) {
        JsonObject platformHttp = ExternalCalls.map(status, PLATFORM_HTTP);
        String url = platformHttp != null ? platformHttp.getString("server") : null;
        int authority = url != null ? url.indexOf("://") : -1;
        List<Service> services = services(status, routeId);
        if (authority < 0 || services.isEmpty()) {
            return null;
        }
        int slash = url.indexOf('/', authority + 3);
        String server = slash > 0 ? url.substring(0, slash) : url;
        String path = slash > 0 ? url.substring(slash) : "";
        if (!server.matches(".*:[1-9]\\d*")) {
            // Spring Boot does not tell a port that it chose itself: do not call another server on the default port
            return null;
        }
        // a server that listens on all addresses is called on localhost
        server = server.replaceFirst("://(0\\.0\\.0\\.0|\\[[0:]+])(?=:|$)", "://localhost");
        JsonObject runtime = ExternalCalls.map(status, "runtime");
        String platform = runtime != null ? runtime.getString("platform") : null;
        // Spring Boot and Quarkus do not tell the context path of their server
        boolean unknownPath = "Spring Boot".equals(platform) || "Quarkus".equals(platform);
        return new HttpRoute(server, path, unknownPath, services, isPlatformHttp(status, routeId));
    }

    /** Whether the route starts from platform-http itself. */
    static boolean isPlatformHttp(JsonObject status, String routeId) {
        return ExternalCalls.objects(status, "routes").stream()
                .anyMatch(r -> routeId.equals(r.getString("routeId")) && isPlatformHttp(r.getString("from")));
    }

    private static boolean isPlatformHttp(String from) {
        return from != null && from.startsWith(PLATFORM_HTTP + ":");
    }

    private static List<Service> services(JsonObject status, String routeId) {
        List<Service> answer = new ArrayList<>();
        for (JsonObject route : ExternalCalls.objects(status, "routes")) {
            String from = route.getString("from");
            if (routeId.equals(route.getString("routeId")) && isPlatformHttp(from)) {
                int query = from.indexOf('?');
                String path = query > 0 ? from.substring(0, query) : from;
                Map<String, String> options = parameters(query > 0 ? from.substring(query + 1) : null);
                path = "/" + path.substring(PLATFORM_HTTP.length() + 1).replaceFirst("^/+", "");
                String methods = options.getOrDefault("httpMethodRestrict", "");
                answer.add(service(methods, path, "true".equals(options.get("matchOnUriPrefix"))));
            }
        }
        // a route of the Rest DSL
        for (JsonObject rest : ExternalCalls.objects(ExternalCalls.map(status, "rests"), "rests")) {
            String url = rest.getString("url");
            if (routeId.equals(rest.getString("routeId")) && url != null
                    && !rest.getBooleanOrDefault("specification", false)) {
                answer.add(service(rest.getStringOrDefault("method", ""), url.replaceFirst("^\\w+://[^/]*", ""), false));
            }
        }
        return answer;
    }

    private static Service service(String methods, String path, boolean prefix) {
        List<String> list = Arrays.stream(methods.split(",")).map(m -> m.strip().toUpperCase(Locale.ROOT))
                .filter(m -> !m.isEmpty()).toList();
        boolean wildcard = path.endsWith("*");
        return new Service(list, decode(wildcard ? path.substring(0, path.length() - 1) : path), prefix || wildcard);
    }

    /** Whether the server gives the request to this route. */
    boolean serves(TraceRecorder.Request request) {
        return services.stream().anyMatch(s -> serves(s, request));
    }

    /** Whether the route starts from platform-http itself, so there is no other way to send to it. */
    boolean isPlatformHttp() {
        return platformHttp;
    }

    /** The HTTP server of the integration, such as http://localhost:8080. */
    String server() {
        return server;
    }

    /** What the route serves, such as GET /orders/{id}. */
    String describe() {
        return String.join(" and ", services.stream().map(Service::toString).toList());
    }

    private boolean serves(Service service, TraceRecorder.Request request) {
        if (!service.methods().isEmpty() && !service.methods().contains(request.method().toUpperCase(Locale.ROOT))) {
            return false;
        }
        List<String> actual = segments(request.path()).stream().map(HttpRoute::decode).toList();
        if (!request.path().startsWith("/") || actual.contains("..") || actual.contains(".")) {
            return false;
        }
        List<String> expected = segments(serverPath + service.path());
        int extra = actual.size() - expected.size();
        for (int start = 0; start <= (unknownServerPath ? Math.max(extra, 0) : 0); start++) {
            if (extra >= start && (extra == start || service.prefix()) && matches(expected, actual, start)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(List<String> expected, List<String> actual, int start) {
        for (int i = 0; i < expected.size(); i++) {
            if (!segment(expected.get(i)).matcher(actual.get(start + i)).matches()) {
                return false;
            }
        }
        return true;
    }

    private static Pattern segment(String segment) {
        StringBuilder sb = new StringBuilder();
        Matcher m = PARAMETER.matcher(segment);
        int last = 0;
        while (m.find()) {
            sb.append(Pattern.quote(segment.substring(last, m.start()))).append(".+");
            last = m.end();
        }
        return Pattern.compile(sb.append(Pattern.quote(segment.substring(last))).toString(), Pattern.DOTALL);
    }

    private static List<String> segments(String path) {
        return Arrays.stream(path.split("/")).filter(s -> !s.isEmpty()).toList();
    }

    /**
     * Sends a recorded request.
     *
     * @param  headers     the headers of the recorded message, in which the server also put the values of the query,
     *                     the path and the form
     * @param  body        the recorded body
     * @return             the answer: its status code and content type as the headers, and its body
     * @throws IOException when there was no answer
     */
    TraceRecorder.Reply send(
            HttpClient client, TraceRecorder.Request request, Map<String, String> headers, byte[] body, long timeout)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder
                = HttpRequest.newBuilder(URI.create(server + address(request))).timeout(Duration.ofMillis(timeout));
        builder.method(request.method(), body.length == 0
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        requestHeaders(request, headers, body).forEach((name, value) -> {
            try {
                builder.header(name, value);
            } catch (IllegalArgumentException e) {
                // not a header of HTTP: set by the integration, not by the client
            }
        });
        HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        Map<String, String> answer = new LinkedHashMap<>();
        answer.put(TraceRecorder.HTTP_CODE, String.valueOf(response.statusCode()));
        String contentType = response.headers().firstValue("Content-Type").orElse(null);
        if (contentType != null) {
            answer.put("Content-Type", contentType);
        }
        return new TraceRecorder.Reply(new String(response.body(), charset(contentType)), answer, null, null, null);
    }

    /** The headers the client sent: without those the server made of the query, the path and the form. */
    Map<String, String> requestHeaders(TraceRecorder.Request request, Map<String, String> headers, byte[] body) {
        Set<String> inPath = new TreeSet<>();
        for (Service service : services) {
            for (String segment : segments(service.path())) {
                Matcher m = PARAMETER.matcher(segment);
                while (m.find()) {
                    inPath.add(m.group(1) != null ? m.group(1) : m.group(2));
                }
            }
        }
        return requestHeaders(request, headers, body, inPath);
    }

    /**
     * The headers the client sent.
     *
     * @param inPath the names of the headers that the server made of the path
     */
    static Map<String, String> requestHeaders(
            TraceRecorder.Request request, Map<String, String> headers, byte[] body, Collection<String> inPath) {
        Set<String> skip = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        skip.addAll(CONNECTION_HEADERS);
        skip.addAll(parameters(request.query()).keySet());
        skip.addAll(inPath);
        Map<String, String> answer = new LinkedHashMap<>();
        if (TraceRecorder.isForm(headers)) {
            skip.addAll(parameters(new String(body, StandardCharsets.UTF_8)).keySet());
        }
        headers.forEach((name, value) -> {
            if (!skip.contains(name)) {
                answer.put(name, value);
            }
        });
        return answer;
    }

    /** The parameters of a query or a form, decoded; the last value of each. */
    private static Map<String, String> parameters(String query) {
        Map<String, String> answer = new LinkedHashMap<>();
        for (String parameter : query != null ? query.split("&") : new String[0]) {
            int eq = parameter.indexOf('=');
            answer.put(decode((eq >= 0 ? parameter.substring(0, eq) : parameter).replace('+', ' ')),
                    eq >= 0 ? decode(parameter.substring(eq + 1).replace('+', ' ')) : "");
        }
        return answer;
    }

    static String decode(String text) {
        try {
            // a + is a space in a query only
            return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return text;
        }
    }

    /**
     * The path and the query of a request as the client sent them, with what java.net.URI does not take, such as a |,
     * encoded.
     */
    static String address(TraceRecorder.Request request) {
        String path = request.path() + (request.query() != null ? "?" + request.query() : "");
        StringBuilder sb = new StringBuilder();
        Matcher m = NOT_URI.matcher(path);
        while (m.find()) {
            StringBuilder encoded = new StringBuilder();
            for (byte b : m.group().getBytes(StandardCharsets.UTF_8)) {
                encoded.append(String.format("%%%02X", b));
            }
            m.appendReplacement(sb, encoded.toString());
        }
        return m.appendTail(sb).toString();
    }

    private static Charset charset(String contentType) {
        try {
            String name = contentType != null ? IOHelper.getCharsetNameFromContentType(contentType) : null;
            return name != null && !name.isEmpty() ? Charset.forName(name) : StandardCharsets.UTF_8;
        } catch (IllegalArgumentException e) {
            return StandardCharsets.UTF_8;
        }
    }
}
