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
package org.apache.camel.cli.connector;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * A call to an external system as it was recorded (001.calls.json): the endpoint, what was sent to it, how long it took
 * and what it answered, or the exception.
 */
class RecordedCall {

    private static final String HTTP_EXCEPTION = "org.apache.camel.http.base.HttpOperationFailedException";
    // the value of an expression, in the endpoint of a call that a component keeps for all of its values
    private static final Pattern EXPRESSION = Pattern.compile("\\$\\{[^}]*}");
    private static final Pattern HTTP = Pattern.compile("(https?|vertx-http|netty-http|undertow|jetty):.*", Pattern.DOTALL);
    private static final Pattern FILE_NAME = Pattern.compile("([?&])fileName=[^&]*&?");

    private final JsonObject json;
    private final JsonObject request;
    private final List<Pattern> endpoints;
    // with the path and query of the headers
    private final Pattern address;

    RecordedCall(JsonObject json) {
        this.json = json;
        this.request = json.get("request") instanceof JsonObject jo ? jo : null;
        this.endpoints = endpoints(json);
        this.address = endpoints.get(endpoints.size() - 1);
    }

    final String endpoint() {
        return json.getString("endpoint");
    }

    /** What was sent, or null when that is not in the recording. */
    final JsonObject request() {
        return request;
    }

    /** The headers that were sent. */
    final Map<String, Object> headers() {
        return request != null && request.get("headers") instanceof JsonObject headers ? headers : Map.of();
    }

    /** The names of the headers that the route itself had set, changed or removed. */
    final List<String> changedHeaders() {
        return request != null && request.get("changedHeaders") instanceof JsonArray names
                ? names.stream().map(Object::toString).toList() : List.of();
    }

    /** How long to wait for the answer, in millis: with a delay of 1 as long as the system took. */
    final long elapsed(double delay) {
        return Math.round(json.getLongOrDefault("elapsed", 0) * delay);
    }

    /** Whether the call was to that endpoint, as {@link #uri(String)} writes it. */
    final boolean isTo(String uri) {
        return endpoints.stream().anyMatch(p -> p.matcher(uri).matches());
    }

    /** Whether the call was to that {@link #address(String, JsonObject)}. */
    final boolean isToAddress(String address) {
        return this.address.matcher(address).matches();
    }

    /**
     * The endpoint with what the message adds to its address: an HTTP component takes the path and the query from
     * headers, also for a dynamic address (toD). Any other endpoint is as {@link #uri(String)} writes it.
     */
    static String address(String endpoint, JsonObject message) {
        String uri = uri(endpoint);
        if (!HTTP.matcher(uri).matches()) {
            return uri;
        }
        Map<String, JsonObject> headers = headers(message);
        return address(uri, value(headers, "CamelHttpPath"), value(headers, "CamelHttpQuery"));
    }

    private static Object value(Map<String, JsonObject> headers, String name) {
        return headers.containsKey(name) ? headers.get(name).get("value") : null;
    }

    /** The message as the recording has it. */
    static JsonObject dump(Exchange exchange) {
        return MessageHelper.dumpAsJSonObject(exchange.getMessage(), false, false, true, true, true, true, 0)
                .getMap("message");
    }

    final boolean isSameBody(JsonObject message) {
        if (request == null || !request.containsKey("body")) {
            // it was not recorded in full
            return true;
        }
        Object recorded = request.get("body");
        JsonObject body = message.getMap("body");
        Object now = body.get("json") != null ? body.get("json") : body.get("value");
        if (now instanceof String text) {
            now = unescape(text);
        }
        return text(recorded).equals(text(now));
    }

    final boolean isSameHeaders(JsonObject message) {
        Map<String, JsonObject> now = headers(message);
        // a header that is there now only does not tell the calls apart
        return headers().keySet().stream().allMatch(name -> isSameHeader(name, now));
    }

    /** Whether the message has the header with the recorded value. */
    final boolean isSameHeader(String name, Map<String, JsonObject> now) {
        return now.containsKey(name) && text(headers().get(name)).equals(text(now.get(name).get("value")));
    }

    static Map<String, JsonObject> headers(JsonObject message) {
        Map<String, JsonObject> answer = new LinkedHashMap<>();
        if (message.get("headers") instanceof JsonArray headers) {
            for (Object o : headers) {
                if (o instanceof JsonObject header) {
                    answer.put(header.getString("key"), header);
                }
            }
        }
        return answer;
    }

    static String text(Object value) {
        return value instanceof JsonObject || value instanceof JsonArray
                ? Jsoner.serialize(value) : value != null ? value.toString() : "";
    }

    private static String unescape(String text) {
        try {
            // the body is escaped in the JSON
            return Jsoner.unescape(text);
        } catch (RuntimeException e) {
            return text;
        }
    }

    // the answer

    /**
     * Gives the message the recorded answer, or the exchange the recorded exception.
     *
     * @return what is not as it was recorded
     */
    final List<String> answer(Exchange exchange, Endpoint endpoint) {
        List<String> lost = new ArrayList<>();
        if (json.get("exception") instanceof JsonObject exception) {
            Exception made = exception(exchange.getContext(), exception);
            if (!made.getClass().getName().equals(exception.getString("type"))) {
                lost.add("the exception of " + text(endpoint) + " (" + exception.getString("type") + ")");
            }
            exchange.setException(made);
        }
        if (json.get("answer") instanceof JsonObject answer) {
            answer(exchange.getMessage(), answer);
            String missing = answer.getString("missing");
            if (missing != null) {
                lost.add("the answer of " + text(endpoint) + " (" + missing + ")");
            }
        }
        return lost;
    }

    private static void answer(Message message, JsonObject answer) {
        RecordedTypes types = new RecordedTypes(answer.get("types") instanceof JsonObject map ? map : Map.of());
        if (answer.get("removed") instanceof JsonArray removed) {
            removed.forEach(name -> message.removeHeader(name.toString()));
        }
        if (answer.get("headers") instanceof JsonObject headers) {
            headers.forEach((name, value) -> message.setHeader(name, types.header(name, value)));
        }
        if (answer.containsKey("body")) {
            message.setBody(types.content(answer.get("body")));
        }
    }

    /**
     * The exception as it was: of the same class when the application has it and it is made of a message, or else of
     * the nearest class it extends that is, or else a general one with the text.
     */
    private static Exception exception(CamelContext context, JsonObject json) {
        String type = json.getString("type");
        String message = json.getString("message");
        Class<?> clazz = type != null ? context.getClassResolver().resolveClass(type) : null;
        Throwable made = null;
        if (clazz != null && HTTP_EXCEPTION.equals(type)) {
            made = httpException(clazz, json);
        }
        while (made == null && clazz != null && Exception.class.isAssignableFrom(clazz) && clazz != Exception.class
                && clazz != RuntimeException.class) {
            made = exception(clazz, message);
            clazz = clazz.getSuperclass();
        }
        if (made == null) {
            made = RuntimeException.class.getName().equals(type)
                    ? new RuntimeException(message)
                    : Exception.class.getName().equals(type)
                            ? new Exception(message)
                    : new RuntimeCamelException(type + ": " + message);
        }
        if (json.get("cause") instanceof JsonObject cause && made.getCause() == null) {
            try {
                made.initCause(exception(context, cause));
            } catch (IllegalStateException e) {
                // it takes no cause
            }
        }
        return (Exception) made;
    }

    private static Throwable exception(Class<?> clazz, String message) {
        if (Modifier.isAbstract(clazz.getModifiers())) {
            return null;
        }
        try {
            return (Throwable) clazz.getConstructor(String.class).newInstance(message);
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    private static Throwable httpException(Class<?> clazz, JsonObject json) {
        try {
            Constructor<?> constructor = clazz.getConstructor(
                    String.class, int.class, String.class, String.class, Map.class, String.class);
            Map<String, String> headers = new LinkedHashMap<>();
            if (json.get("responseHeaders") instanceof JsonObject map) {
                map.forEach((key, value) -> headers.put(key, text(value)));
            }
            return (Throwable) constructor.newInstance(
                    json.getString("uri"), json.getIntegerOrDefault("statusCode", 500), json.getString("statusText"),
                    json.getString("redirectLocation"), headers, json.getString("responseBody"));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    // the endpoint

    /**
     * The endpoints that a recorded call is found by. A component that keeps one endpoint for a dynamic address (toD)
     * is called with a shorter one, and the rest of it in a header; its stub gets the whole address.
     */
    private static List<Pattern> endpoints(JsonObject call) {
        String endpoint = call.getString("endpoint");
        List<String> uris = new ArrayList<>();
        uris.add(uri(endpoint));
        if (call.get("request") instanceof JsonObject request && request.get("headers") instanceof JsonObject headers) {
            Object path = headers.get("CamelHttpPath");
            Object query = headers.get("CamelHttpQuery");
            if ((path != null || query != null) && HTTP.matcher(uris.get(0)).matches()) {
                uris.add(address(endpoint, path, query));
            }
        }
        return uris.stream().map(RecordedCall::pattern).toList();
    }

    private static String address(String endpoint, Object path, Object query) {
        String address = StringHelper.before(endpoint, "?", endpoint);
        String options = StringHelper.after(endpoint, "?");
        if (path != null && !path.toString().isEmpty()) {
            address = address.replaceFirst("/+$", "") + "/" + path.toString().replaceFirst("^/+", "");
        }
        if (query != null && !query.toString().isEmpty()) {
            options = options != null ? options + "&" + query : query.toString();
        }
        return uri(options != null ? address + "?" + options : address);
    }

    private static Pattern pattern(String uri) {
        StringBuilder sb = new StringBuilder();
        int last = 0;
        var matcher = EXPRESSION.matcher(uri);
        while (matcher.find()) {
            sb.append(Pattern.quote(uri.substring(last, matcher.start()))).append(".+");
            last = matcher.end();
        }
        return Pattern.compile(sb.append(Pattern.quote(uri.substring(last))).toString(), Pattern.DOTALL);
    }

    /** The endpoint in one way of writing it, without passwords, and as the real one when it is the one of a stub. */
    static String uri(String endpoint) {
        String uri = endpoint;
        try {
            uri = URISupport.normalizeUri(uri);
        } catch (Exception e) {
            // as it is
        }
        uri = URISupport.sanitizeUri(uri).replaceFirst("^stub:(//)?", "").replaceFirst("^([\\w.+-]+):/+", "$1:");
        try {
            uri = URLDecoder.decode(uri.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // it has a % of its own
        }
        String scheme = StringHelper.before(uri, ":", "").toLowerCase(Locale.ROOT);
        if (scheme.equals("file") || scheme.endsWith("ftp")) {
            // the name of the file is in a header when it is dynamic
            uri = FILE_NAME.matcher(uri).replaceFirst("$1").replaceFirst("[?&]$", "");
        }
        return uri;
    }

    static String text(Endpoint endpoint) {
        return URISupport.sanitizeUri(endpoint.getEndpointUri());
    }

    static boolean isStub(Endpoint endpoint) {
        String uri = endpoint.getEndpointUri();
        return uri != null && uri.startsWith("stub:") || "StubEndpoint".equals(endpoint.getClass().getSimpleName());
    }
}
