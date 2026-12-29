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
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Ordered;
import org.apache.camel.Route;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.SafeCopyProperty;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.SendHook;
import org.apache.camel.support.EventNotifierSupport;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * The calls to external systems that were recorded with a message, played back when {@code camel cmd replay} sends the
 * message again (CAMEL-29022): a stub then answers what the real system answered, after the time it took.
 * <p>
 * It travels with the exchange as a {@link SafeCopyProperty}, so it is also there in the routes the message goes to and
 * in its copies (a split, a multicast), which share it: each recorded call is used once. A call is matched by its
 * endpoint, and when the endpoint is called more than once, by what is sent to it.
 */
final class ReplayedCalls implements SafeCopyProperty {

    private static final String KEY = "CamelReplayedCalls";
    private static final String HTTP_EXCEPTION = "org.apache.camel.http.base.HttpOperationFailedException";
    // the value of an expression, in the endpoint of a call that a component keeps for all of its values
    private static final Pattern EXPRESSION = Pattern.compile("\\$\\{[^}]*}");
    private static final Pattern FILE_NAME = Pattern.compile("([?&])fileName=[^&]*&?");

    private final List<Call> calls = new ArrayList<>();
    private final double delay;
    private final Map<Exchange, Call> running = new IdentityHashMap<>();
    // what to tell about the replay
    private final Set<String> notRecorded = new LinkedHashSet<>();
    private final Set<String> changed = new LinkedHashSet<>();
    private final Set<String> notRestored = new LinkedHashSet<>();

    /** A recorded call; used once it is played back. */
    private static final class Call {
        private final JsonObject json;
        private final List<Pattern> endpoints;
        private boolean used;

        private Call(JsonObject json) {
            this.json = json;
            this.endpoints = endpoints(json);
        }
    }

    /**
     * @param calls the calls, as in the file of the recording
     * @param delay how long to wait for an answer: 1 is the time the system took, 0 is not at all
     */
    ReplayedCalls(Collection<?> calls, double delay) {
        for (Object call : calls) {
            if (call instanceof JsonObject jo && jo.getString("endpoint") != null) {
                this.calls.add(new Call(jo));
            }
        }
        this.delay = delay;
    }

    /** Plays the calls back for the exchange. */
    void start(Exchange exchange) {
        exchange.getContext().getCamelContextExtension().addSendHook(Hook.INSTANCE);
        exchange.getExchangeExtension().setSafeCopyProperty(KEY, this);
    }

    /**
     * Plays the calls back for the next exchange that the route gets from outside, such as an HTTP request, which
     * cannot carry them.
     *
     * @return to be removed when the exchange is done
     */
    Start startNext(CamelContext context, String routeId) {
        // before the exchange, as a route looks for a hook when it starts to send
        context.getCamelContextExtension().addSendHook(Hook.INSTANCE);
        Start answer = new Start(this, routeId);
        context.getManagementStrategy().addEventNotifier(answer);
        return answer;
    }

    /** What went differently than recorded: empty when nothing did. */
    synchronized JsonObject report() {
        JsonObject answer = new JsonObject();
        put(answer, "notRecorded", notRecorded);
        put(answer, "changed", changed);
        put(answer, "notRestored", notRestored);
        return answer;
    }

    private static void put(JsonObject answer, String key, Set<String> values) {
        if (!values.isEmpty()) {
            answer.put(key, new JsonArray(values));
        }
    }

    @Override
    public SafeCopyProperty safeCopy() {
        return this;
    }

    // before the call

    private long before(Exchange exchange, Endpoint endpoint) {
        String uri = uri(endpoint.getEndpointUri());
        JsonObject message = dump(exchange);
        synchronized (this) {
            Call call = find(uri, message);
            if (call == null) {
                notRecorded.add(text(endpoint));
                return SendHook.PROCEED;
            }
            call.used = true;
            running.put(exchange, call);
            if (call.json.get("request") instanceof JsonObject request && !isSameBody(request, message)) {
                changed.add(text(endpoint));
            }
            return Math.round(call.json.getLongOrDefault("elapsed", 0) * delay);
        }
    }

    /** The first call to the endpoint with the same message, or else with the same body, or else the first. */
    private Call find(String uri, JsonObject message) {
        Call sameBody = null;
        Call first = null;
        for (Call call : calls) {
            if (call.used || call.endpoints.stream().noneMatch(p -> p.matcher(uri).matches())) {
                continue;
            }
            if (call.json.get("request") instanceof JsonObject request && isSameBody(request, message)) {
                if (isSameHeaders(request, message)) {
                    return call;
                }
                sameBody = sameBody != null ? sameBody : call;
            }
            first = first != null ? first : call;
        }
        return sameBody != null ? sameBody : first;
    }

    private static JsonObject dump(Exchange exchange) {
        return MessageHelper.dumpAsJSonObject(exchange.getMessage(), false, false, true, true, true, true, 0)
                .getMap("message");
    }

    private static boolean isSameBody(JsonObject request, JsonObject message) {
        if (!request.containsKey("body")) {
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

    private static boolean isSameHeaders(JsonObject request, JsonObject message) {
        Map<String, String> now = new LinkedHashMap<>();
        if (message.get("headers") instanceof JsonArray headers) {
            for (Object o : headers) {
                if (o instanceof JsonObject header) {
                    now.put(header.getString("key"), text(header.get("value")));
                }
            }
        }
        // a header that is there now only does not tell the calls apart
        return !(request.get("headers") instanceof JsonObject recorded)
                || recorded.entrySet().stream().allMatch(e -> text(e.getValue()).equals(now.get(e.getKey())));
    }

    private static String text(Object value) {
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

    // after the call

    private void after(Exchange exchange, Endpoint endpoint) {
        Call call;
        synchronized (this) {
            call = running.remove(exchange);
        }
        if (call == null || exchange.getException() != null) {
            // not a recorded call, or the wait for the answer was interrupted
            return;
        }
        if (call.json.get("exception") instanceof JsonObject exception) {
            Exception made = exception(exchange.getContext(), exception);
            if (!made.getClass().getName().equals(exception.getString("type"))) {
                synchronized (this) {
                    notRestored.add("the exception of " + text(endpoint) + " (" + exception.getString("type") + ")");
                }
            }
            exchange.setException(made);
        }
        if (call.json.get("answer") instanceof JsonObject answer) {
            answer(exchange.getMessage(), answer);
            String missing = answer.getString("missing");
            if (missing != null) {
                synchronized (this) {
                    notRestored.add("the answer of " + text(endpoint) + " (" + missing + ")");
                }
            }
        }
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
            if (path != null || query != null) {
                String address = StringHelper.before(endpoint, "?", endpoint);
                String options = StringHelper.after(endpoint, "?");
                if (path != null && !path.toString().isEmpty()) {
                    address = address.replaceFirst("/+$", "") + "/" + path.toString().replaceFirst("^/+", "");
                }
                if (query != null && !query.toString().isEmpty()) {
                    options = options != null ? options + "&" + query : query.toString();
                }
                uris.add(uri(options != null ? address + "?" + options : address));
            }
        }
        return uris.stream().map(ReplayedCalls::pattern).toList();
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
    private static String uri(String endpoint) {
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

    private static String text(Endpoint endpoint) {
        return URISupport.sanitizeUri(endpoint.getEndpointUri());
    }

    private static boolean isStub(Endpoint endpoint) {
        String uri = endpoint.getEndpointUri();
        return uri != null && uri.startsWith("stub:") || "StubEndpoint".equals(endpoint.getClass().getSimpleName());
    }

    /** Gives a stub the recorded answer. It does nothing for an exchange that is not a replay. */
    private static final class Hook implements SendHook, Ordered {

        private static final Hook INSTANCE = new Hook();

        @Override
        public int getOrder() {
            // right next to the stub
            return Ordered.LOWEST;
        }

        @Override
        public long beforeSend(Exchange exchange, Endpoint endpoint) {
            ReplayedCalls calls = calls(exchange, endpoint);
            return calls != null ? calls.before(exchange, endpoint) : PROCEED;
        }

        @Override
        public void afterSend(Exchange exchange, Endpoint endpoint) {
            ReplayedCalls calls = calls(exchange, endpoint);
            if (calls != null) {
                calls.after(exchange, endpoint);
            }
        }

        private static ReplayedCalls calls(Exchange exchange, Endpoint endpoint) {
            ReplayedCalls calls = exchange.getExchangeExtension().getSafeCopyProperty(KEY, ReplayedCalls.class);
            return calls != null && isStub(endpoint) ? calls : null;
        }
    }

    /** Waits for the next exchange of the route, and gives it the calls. */
    static final class Start extends EventNotifierSupport {

        private final ReplayedCalls calls;
        private final String routeId;
        private boolean started;

        private Start(ReplayedCalls calls, String routeId) {
            this.calls = calls;
            this.routeId = routeId;
            setupIgnore(true);
            setIgnoreExchangeEvents(false);
            setIgnoreExchangeCreatedEvent(false);
        }

        JsonObject stop(CamelContext context) {
            context.getManagementStrategy().removeEventNotifier(this);
            return calls.report();
        }

        @Override
        public void notify(CamelEvent event) {
            if (event instanceof CamelEvent.ExchangeCreatedEvent created && isFromRoute(created.getExchange())) {
                synchronized (this) {
                    if (started) {
                        return;
                    }
                    started = true;
                }
                calls.start(created.getExchange());
            }
        }

        private boolean isFromRoute(Exchange exchange) {
            if (exchange.getFromRouteId() != null) {
                return routeId.equals(exchange.getFromRouteId());
            }
            // an HTTP server creates the exchange before it knows the route
            Route route = exchange.getContext().getRoute(routeId);
            Endpoint from = exchange.getFromEndpoint();
            return route != null && from != null
                    && (from == route.getEndpoint() || from == route.getConsumer().getEndpoint());
        }
    }
}
