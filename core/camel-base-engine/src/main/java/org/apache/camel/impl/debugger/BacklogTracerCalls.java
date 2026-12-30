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
package org.apache.camel.impl.debugger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.SafeCopyProperty;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The calls to external systems that were made for a message while it was traced: what was sent, what the system
 * answered or the exception, and the time it took (CAMEL-29022). The trace of the steps does not have it all: the
 * answer of an enrich is only there after its aggregation strategy, and a recipient list is one step.
 * <p>
 * It is a {@link SafeCopyProperty} of the exchange: internal to Camel, not one of the properties of the exchange that a
 * route sees. The copies of the exchange (a split, a multicast, an enrich) share it, so their calls are here too.
 */
public final class BacklogTracerCalls implements SafeCopyProperty {

    /** How many calls are recorded for a message: they are kept in memory until the traces are read. */
    public static final int MAX_CALLS = 500;

    private static final String KEY = "CamelBacklogTracerCalls";
    private static final int MAX_CAUSES = 5;
    private static final String HTTP_EXCEPTION = "org.apache.camel.http.base.HttpOperationFailedException";

    private final List<JsonObject> calls = new ArrayList<>();
    // the calls an exchange has not got the answer of: a call can make another one before it is done
    private final Map<Exchange, Deque<Pending>> pending = new IdentityHashMap<>();

    private record Pending(
            String nodeId, Endpoint endpoint, Object body, JsonObject request, Throwable exception, StopWatch watch) {
    }

    private BacklogTracerCalls() {
    }

    /** The calls of the exchange, or null when it is not traced. */
    static BacklogTracerCalls get(Exchange exchange) {
        return exchange.getExchangeExtension().getSafeCopyProperty(KEY, BacklogTracerCalls.class);
    }

    /**
     * Starts to record the calls of the exchange, unless it does already in the route that called this one.
     *
     * @return how many calls there are already
     */
    public static int start(Exchange exchange) {
        BacklogTracerCalls calls = get(exchange);
        if (calls == null) {
            exchange.getExchangeExtension().setSafeCopyProperty(KEY, new BacklogTracerCalls());
            return 0;
        }
        return calls.size();
    }

    /** The calls that were made since there were that many, in the order they were done; null when there are none. */
    public static JsonArray since(Exchange exchange, int start) {
        BacklogTracerCalls calls = get(exchange);
        return calls != null ? calls.since(start) : null;
    }

    private synchronized int size() {
        return calls.size();
    }

    private synchronized JsonArray since(int start) {
        JsonArray answer = new JsonArray();
        answer.addAll(calls.subList(start, calls.size()));
        // the route does not wait for these, such as a wire tap
        pending.values().forEach(stack -> stack.forEach(call -> answer.add(json(call))));
        return answer.isEmpty() ? null : answer;
    }

    private static JsonObject json(Pending call) {
        JsonObject jo = new JsonObject();
        if (call.nodeId() != null) {
            jo.put("nodeId", call.nodeId());
        }
        jo.put("endpointUri", URISupport.sanitizeUri(call.endpoint().getEndpointUri()));
        jo.put("request", call.request());
        return jo;
    }

    void before(Exchange exchange, Endpoint endpoint, JsonObject request) {
        Pending call = new Pending(
                exchange.getExchangeExtension().getHistoryNodeId(), endpoint, exchange.getMessage().getBody(), request,
                exchange.getException(), new StopWatch());
        synchronized (this) {
            pending.computeIfAbsent(exchange, e -> new ArrayDeque<>(2)).push(call);
        }
    }

    void after(Exchange exchange, Endpoint endpoint, BacklogTracer tracer) {
        Pending call = remove(exchange, endpoint);
        if (call == null || size() >= MAX_CALLS) {
            return;
        }
        JsonObject jo = json(call);
        jo.put("elapsed", call.watch().taken());
        Throwable exception = exchange.getException();
        if (exception != null && exception != call.exception()) {
            jo.put("exception", dump(exchange, exception, tracer, 0));
        }
        // a failed call can change the message as well, such as the status code of HTTP
        JsonObject answer = dump(exchange, tracer);
        if (exchange.getMessage().getBody() == call.body()) {
            // the system gave no body, such as for a message sent to a queue
            answer.remove("body");
        }
        jo.put("answer", answer);
        synchronized (this) {
            calls.add(jo);
        }
    }

    private synchronized Pending remove(Exchange exchange, Endpoint endpoint) {
        Deque<Pending> stack = pending.get(exchange);
        if (stack != null) {
            for (Iterator<Pending> it = stack.iterator(); it.hasNext();) {
                Pending call = it.next();
                if (call.endpoint() == endpoint) {
                    it.remove();
                    if (stack.isEmpty()) {
                        pending.remove(exchange);
                    }
                    return call;
                }
            }
        }
        return null;
    }

    /** The exception and its causes, without the stack traces; and the response, when it is the one of an HTTP call. */
    private static JsonObject dump(Exchange exchange, Throwable exception, BacklogTracer tracer, int depth) {
        JsonObject jo = new JsonObject();
        jo.put("type", exception.getClass().getName());
        jo.put("message", exception.getMessage());
        if (HTTP_EXCEPTION.equals(exception.getClass().getName())) {
            BeanIntrospection introspection = PluginHelper.getBeanIntrospection(exchange.getContext());
            for (String key : List.of("uri", "statusCode", "statusText", "redirectLocation", "responseBody")) {
                Object value = introspection.getOrElseProperty(exception, key, null, false);
                if (value instanceof Integer) {
                    jo.put(key, value);
                } else if (value != null) {
                    int max = tracer.getBodyMaxChars();
                    String text = "uri".equals(key) ? URISupport.sanitizeUri(value.toString()) : value.toString();
                    jo.put(key, max > 0 && text.length() > max ? text.substring(0, max) : text);
                }
            }
            if (introspection.getOrElseProperty(exception, "responseHeaders", null, false) instanceof Map<?, ?> headers) {
                JsonObject map = new JsonObject();
                headers.forEach((key, value) -> map.put(String.valueOf(key), String.valueOf(value)));
                jo.put("responseHeaders", map);
            }
        }
        if (exception.getCause() != null && exception.getCause() != exception && depth < MAX_CAUSES) {
            jo.put("cause", dump(exchange, exception.getCause(), tracer, depth + 1));
        }
        return jo;
    }

    /** The headers and the body of the message, as the traces have them. */
    static JsonObject dump(Exchange exchange, BacklogTracer tracer) {
        JsonObject message = MessageHelper.dumpAsJSonObject(exchange.getMessage(), false, false, true, true,
                tracer.isBodyIncludeStreams(), tracer.isBodyIncludeFiles(), tracer.getBodyMaxChars()).getMap("message");
        JsonObject answer = new JsonObject();
        for (String key : List.of("headers", "body")) {
            if (message.containsKey(key)) {
                answer.put(key, message.get(key));
            }
        }
        return answer;
    }

    @Override
    public SafeCopyProperty safeCopy() {
        return this;
    }
}
