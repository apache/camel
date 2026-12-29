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
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
import org.apache.camel.util.StopWatch;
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
 * <p>
 * It also tells what the route sent that is not as it was recorded, for the command to compare (CAMEL-29029); also for
 * a real system, which is then called and gives its own answer.
 */
final class ReplayedCalls implements SafeCopyProperty {

    private static final String KEY = "CamelReplayedCalls";
    private static final String HTTP_EXCEPTION = "org.apache.camel.http.base.HttpOperationFailedException";
    // the value of an expression, in the endpoint of a call that a component keeps for all of its values
    private static final Pattern EXPRESSION = Pattern.compile("\\$\\{[^}]*}");
    private static final Pattern FILE_NAME = Pattern.compile("([?&])fileName=[^&]*&?");
    // a wire tap can make its call after the route is done
    private static final long WAIT_FOR_CALLS = 1000;
    private static final long WAIT_FOR_CALLS_AGAIN = 100;
    // Camel makes a new one for each message
    private static final String BREADCRUMB = "breadcrumbId";

    private final List<Call> calls = new ArrayList<>();
    private final double delay;
    private final Map<Exchange, Call> running = new IdentityHashMap<>();
    // the headers the route got: a call can have them too, but it is not the route that sends them
    private Map<String, Object> incoming = Map.of();
    // what to tell about the replay
    private final Set<JsonObject> notRecorded = new LinkedHashSet<>();
    private final JsonArray changed = new JsonArray();
    private final Set<String> notRestored = new LinkedHashSet<>();

    /** A recorded call; used once it is played back. */
    private static final class Call {
        private final int index;
        private final JsonObject json;
        private final List<Pattern> endpoints;
        private boolean used;

        private Call(int index, JsonObject json) {
            this.index = index;
            this.json = json;
            this.endpoints = endpoints(json);
        }

        private boolean isTo(String uri) {
            return endpoints.stream().anyMatch(p -> p.matcher(uri).matches());
        }
    }

    /**
     * @param calls the calls, as in the file of the recording
     * @param delay how long to wait for an answer: 1 is the time the system took, 0 is not at all
     */
    ReplayedCalls(Collection<?> calls, double delay) {
        int index = 0;
        for (Object call : calls) {
            if (call instanceof JsonObject jo && jo.getString("endpoint") != null) {
                this.calls.add(new Call(index, jo));
            }
            index++;
        }
        this.delay = delay;
    }

    /** Plays the calls back for the exchange. */
    void start(Exchange exchange) {
        synchronized (this) {
            incoming = new LinkedHashMap<>(exchange.getMessage().getHeaders());
        }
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

    /**
     * What went differently than recorded: empty when nothing did.
     * <ul>
     * <li>notRecorded: the endpoints that were called and have no recorded call, or no more of them (again)</li>
     * <li>changed: the calls, by their index, that were sent another body or other headers, with what they were
     * sent</li>
     * <li>notCalled: the index of the calls that were not made</li>
     * <li>notRestored: what the route was not given as it was recorded</li>
     * </ul>
     *
     * @param gone the endpoints that the route is known not to call anymore, which are not waited for as long
     */
    synchronized JsonObject report(Collection<?> gone) {
        awaitCalls(gone);
        JsonObject answer = new JsonObject();
        put(answer, "notRecorded", notRecorded);
        put(answer, "changed", changed);
        put(answer, "notCalled", notCalled().stream().map(c -> c.index).toList());
        put(answer, "notRestored", notRestored);
        return answer;
    }

    private List<Call> notCalled() {
        return calls.stream().filter(c -> !c.used).toList();
    }

    /** The route does not wait for a wire tap: gives the calls that are missing a moment to be made. */
    private synchronized void awaitCalls(Collection<?> gone) {
        StopWatch watch = new StopWatch();
        List<Call> missing = notCalled();
        while (!missing.isEmpty()) {
            boolean known = gone != null && missing.stream().allMatch(c -> gone.contains(c.json.getString("endpoint")));
            long left = (known ? WAIT_FOR_CALLS_AGAIN : WAIT_FOR_CALLS) - watch.taken();
            if (left <= 0) {
                return;
            }
            try {
                wait(left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            missing = notCalled();
        }
    }

    private static void put(JsonObject answer, String key, Collection<?> values) {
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
                JsonObject jo = new JsonObject();
                jo.put("endpoint", text(endpoint));
                if (calls.stream().anyMatch(c -> c.isTo(uri))) {
                    jo.put("again", true);
                }
                notRecorded.add(jo);
                return SendHook.PROCEED;
            }
            call.used = true;
            notifyAll();
            if (call.json.get("request") instanceof JsonObject request) {
                JsonObject other = changed(request, message, exchange.getMessage().getHeaders());
                if (!other.isEmpty()) {
                    other.put("call", call.index);
                    changed.add(other);
                }
            }
            if (!isStub(endpoint)) {
                // the real system answers
                return SendHook.PROCEED;
            }
            running.put(exchange, call);
            return Math.round(call.json.getLongOrDefault("elapsed", 0) * delay);
        }
    }

    /**
     * What is sent now that is not what was recorded: the body, and of the headers those that the route has set,
     * changed or removed, now or when it was recorded. The others came with the message, such as the Host of an HTTP
     * request. A header that is not there now has a name only.
     */
    private JsonObject changed(JsonObject request, JsonObject message, Map<String, Object> now) {
        JsonObject answer = new JsonObject();
        if (!isSameBody(request, message)) {
            answer.put("body", message.get("body"));
        }
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        if (request.get("changedHeaders") instanceof JsonArray recorded) {
            recorded.forEach(name -> names.add(name.toString()));
        }
        for (Map<String, Object> headers : List.of(now, incoming)) {
            headers.keySet().stream().filter(k -> !Objects.deepEquals(now.get(k), incoming.get(k))).forEach(names::add);
        }
        names.remove(BREADCRUMB);
        Map<String, String> before = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (request.get("headers") instanceof JsonObject headers) {
            headers.forEach((key, value) -> before.put(key, text(value)));
        }
        Map<String, JsonObject> after = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        after.putAll(headers(message));
        JsonArray headers = new JsonArray();
        for (String name : names) {
            JsonObject header = after.get(name);
            if (!Objects.equals(before.get(name), header != null ? text(header.get("value")) : null)) {
                headers.add(header != null ? header : new JsonObject(Map.of("key", name)));
            }
        }
        if (!headers.isEmpty()) {
            answer.put("headers", headers);
        }
        return answer;
    }

    /** The first call to the endpoint with the same message, or else with the same body, or else the first. */
    private Call find(String uri, JsonObject message) {
        Call sameBody = null;
        Call first = null;
        for (Call call : calls) {
            if (call.used || !call.isTo(uri)) {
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
        Map<String, JsonObject> now = headers(message);
        // a header that is there now only does not tell the calls apart
        return !(request.get("headers") instanceof JsonObject recorded)
                || recorded.entrySet().stream().allMatch(e -> now.containsKey(e.getKey())
                        && text(e.getValue()).equals(text(now.get(e.getKey()).get("value"))));
    }

    private static Map<String, JsonObject> headers(JsonObject message) {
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

    /** A real external system, as the tracer records them: the calls that a Kamelet makes, and not the Kamelet. */
    private static boolean isRemote(Endpoint endpoint) {
        return endpoint.isRemote() && endpoint.getEndpointUri() != null
                && !endpoint.getEndpointUri().startsWith("kamelet:");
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
            return calls != null && (isStub(endpoint) || isRemote(endpoint)) ? calls : null;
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

        JsonObject stop(CamelContext context, Collection<?> gone) {
            context.getManagementStrategy().removeEventNotifier(this);
            synchronized (this) {
                if (!started) {
                    // the route did not get the request, so there is nothing to tell
                    return new JsonObject();
                }
            }
            return calls.report(gone);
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
