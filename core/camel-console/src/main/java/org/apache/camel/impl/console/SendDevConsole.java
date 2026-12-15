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
package org.apache.camel.impl.console;

import java.io.File;
import java.nio.file.Files;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.CamelExchangeException;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.NoSuchEndpointException;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.Route;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "send", displayName = "Camel Send",
            description = "Sends a message to an endpoint or route, or polls one from an endpoint, and returns the reply when the exchange pattern is InOut",
            readOnly = false)
@Configurer(extended = true)
public class SendDevConsole extends AbstractDevConsole {

    public record Response(
            @Metadata(description = "Epoch time in milliseconds when the send was performed") long timestamp,
            @Metadata(description = "The send status, success/error/timeout") String status,
            @Metadata(description = "Elapsed time in milliseconds") long elapsed,
            @Metadata(description = "The endpoint URI (only present when known)") String endpoint,
            @Metadata(description = "The exception, as an opaque JSON object (only present on error)") Map<String, Object> exception,
            @Metadata(description = "The exchange ID (only present when polling, or sending InOut, returned a message)") String exchangeId,
            @Metadata(description = "The returned message, as an opaque JSON object (only present when polling, or sending InOut, returned a message)") Map<String, Object> message) {
    }

    private ProducerTemplate producer;
    private ConsumerTemplate consumer;

    @Metadata(defaultValue = "32768",
              description = "Default maximum number of characters of the body of the returned message (0 means no limit, a negative value leaves the body out)")
    private int bodyMaxChars = 32 * 1024;

    @Metadata(defaultValue = "20000", label = "advanced",
              description = "Timeout of the send, or of the poll in poll mode, in millis")
    private int pollTimeout = 20000;

    /**
     * Maximum number of characters of the body of the returned message (0 means no limit, a negative value leaves the
     * body out)
     */
    @Metadata(label = "query",
              description = "Maximum number of characters of the body of the returned message (0 means no limit, a negative value leaves the body out)",
              javaType = "java.lang.Integer", defaultValue = "32768")
    public static final String BODY_MAX_CHARS = "bodyMaxChars";

    /**
     * The message body to send (empty when not given). With the file: prefix the content of that file is sent. Any
     * other option of the call is sent as a message header
     */
    @Metadata(label = "query",
              description = "The message body to send (empty when not given). With the file: prefix the content of that file is sent. Any other option of the call is sent as a message header",
              javaType = "java.lang.String")
    public static final String BODY = "body";

    /**
     * Encoding of the body option. Use base64 to send binary content, which is decoded and sent as byte[].
     */
    @Metadata(label = "query",
              description = "Encoding of the body option. Use base64 to send binary content, which is decoded and sent as byte[].",
              javaType = "java.lang.String", enums = "base64")
    public static final String BODY_ENCODING = "bodyEncoding";

    /**
     * Whether to poll one message from the endpoint instead of sending, waiting up to pollTimeout
     */
    @Metadata(label = "query",
              description = "Whether to poll one message from the endpoint instead of sending, waiting up to pollTimeout",
              javaType = "java.lang.Boolean")
    public static final String POLL = "poll";

    /**
     * Timeout of the send, or of the poll in poll mode, in millis
     */
    @Metadata(label = "query", description = "Timeout of the send, or of the poll in poll mode, in millis",
              javaType = "java.lang.Integer", defaultValue = "20000")
    public static final String POLL_TIMEOUT = "pollTimeout";

    /**
     * The exchange pattern of the send: InOnly (default) or InOut. With InOut the reply message is returned
     */
    @Metadata(label = "query",
              description = "The exchange pattern of the send: InOnly (default) or InOut. With InOut the reply message is returned",
              javaType = "java.lang.String", enums = "InOnly,InOut")
    public static final String EXCHANGE_PATTERN = "exchangePattern";

    /**
     * Where to send: an endpoint URI, or a pattern matched against the endpoints the routes consume from and then
     * against the route ids (a text without a colon matches as a prefix). The endpoint of the first route when not
     * given
     */
    @Metadata(label = "query",
              description = "Where to send: an endpoint URI, or a pattern matched against the endpoints the routes consume from and then against the route ids (a text without a colon matches as a prefix). The endpoint of the first route when not given",
              javaType = "java.lang.String")
    public static final String ENDPOINT = "endpoint";

    public SendDevConsole() {
        super("camel", "send", "Camel Send",
              "Sends a message to an endpoint or route, or polls one from an endpoint, and returns the reply when the exchange pattern is InOut");
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        consumer = getCamelContext().createConsumerTemplate();
        producer = getCamelContext().createProducerTemplate();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(consumer, producer);
    }

    public int getBodyMaxChars() {
        return bodyMaxChars;
    }

    public void setBodyMaxChars(int bodyMaxChars) {
        this.bodyMaxChars = bodyMaxChars;
    }

    public int getPollTimeout() {
        return pollTimeout;
    }

    public void setPollTimeout(int pollTimeout) {
        this.pollTimeout = pollTimeout;
    }

    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        StopWatch watch = new StopWatch();
        String endpoint = optionString(options, ENDPOINT);
        String body = optionString(options, BODY);
        if (body == null) {
            body = "";
        }
        String exchangePattern = optionString(options, EXCHANGE_PATTERN);
        boolean poll = optionBoolean(options, POLL, false);
        // bounds the send as well as the poll: a send to direct:nope waited for the 30 seconds of direct, longer than
        // the CLI waits for the answer (CAMEL-26929)
        int timeout = optionInt(options, POLL_TIMEOUT, pollTimeout);

        Endpoint target = null;
        Exchange out = null;
        Exception cause = null;
        try {
            target = findTarget(endpoint);
            out = findToTarget(target, poll, timeout, exchangePattern, body, options);
        } catch (Exception e) {
            cause = e;
        }
        if (target == null) {
            cause = noTarget(endpoint);
        }
        if (out != null && out.getException() != null) {
            cause = out.getException();
        }
        long taken = watch.taken();
        String status = "success";
        if (cause instanceof SendTimeoutException) {
            status = "timeout";
        } else if (cause != null) {
            status = "error";
        } else if (poll && out == null) {
            status = "timeout";
        }

        if (target != null) {
            sb.append(String.format("%n    Endpoint: %s", target));
        } else if (endpoint != null) {
            sb.append(String.format("%n    Endpoint: %s", endpoint));
        }
        sb.append(String.format("%n    Status: %s", status));
        sb.append(String.format("%n    Elapsed: %s", TimeUtils.printDuration(taken)));
        if (cause != null) {
            sb.append(String.format("%n    Error Message: %s", cause.getMessage()));
            final String stackTrace = ExceptionHelper.stackTraceToString(cause);
            sb.append("\n\n");
            sb.append(stackTrace);
            sb.append("\n\n");
        }
        if (out != null && (poll || "InOut".equals(exchangePattern))) {
            sb.append("\n    Response Message:\n\n");
            int maxChars = optionInt(options, BODY_MAX_CHARS, bodyMaxChars);
            String json
                    = MessageHelper.dumpAsJSon(out.getMessage(), true, true, true, 2, true, true, true,
                            maxChars, true);
            sb.append(json);
            sb.append("\n");
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        StopWatch watch = new StopWatch();
        long timestamp = System.currentTimeMillis();
        String endpoint = optionString(options, ENDPOINT);
        String body = optionString(options, BODY);
        if (body == null) {
            body = "";
        }
        String exchangePattern = optionString(options, EXCHANGE_PATTERN);
        boolean poll = optionBoolean(options, POLL, false);
        // bounds the send as well as the poll: a send to direct:nope waited for the 30 seconds of direct, longer than
        // the CLI waits for the answer (CAMEL-26929)
        int timeout = optionInt(options, POLL_TIMEOUT, pollTimeout);

        Endpoint target = null;
        Exchange out = null;
        Exception cause = null;
        try {
            target = findTarget(endpoint);
            out = findToTarget(target, poll, timeout, exchangePattern, body, options);
        } catch (Exception e) {
            cause = e;
        }
        if (cause == null && target == null) {
            cause = noTarget(endpoint);
        }
        if (out != null && out.getException() != null) {
            cause = out.getException();
        }
        long taken = watch.taken();
        String status = "success";
        if (cause instanceof SendTimeoutException) {
            status = "timeout";
        } else if (cause != null) {
            status = "error";
        } else if (poll && out == null) {
            status = "timeout";
        }

        String endpointStr = null;
        if (target != null) {
            endpointStr = target.toString();
        } else if (endpoint != null) {
            endpointStr = endpoint;
        }

        Map<String, Object> exception = null;
        if (cause != null) {
            // avoid double wrap
            exception = MessageHelper.dumpExceptionAsJSonObject(cause).getMap("exception");
        }

        String exchangeId = null;
        Map<String, Object> message = null;
        if (out != null && (poll || "InOut".equals(exchangePattern))) {
            exchangeId = out.getExchangeId();
            int maxChars = optionInt(options, BODY_MAX_CHARS, bodyMaxChars);
            // avoid double wrap
            message = MessageHelper.dumpAsJSonObject(out.getMessage(), true, true, true, true, true, true, maxChars)
                    .getMap("message");
        }

        Response response = new Response(timestamp, status, taken, endpointStr, exception, exchangeId, message);
        return JsonRecordSupport.toJsonObject(response);
    }

    private Exchange findToTarget(
            Endpoint target, boolean poll, int timeout, String exchangePattern, String body, Map<String, Object> options)
            throws Exception {
        Exchange out = null;
        if (target != null) {
            final Object inputBody = prepareBody(body, optionString(options, BODY_ENCODING));
            final Map<String, Object> inputHeaders = prepareHeaders(options);
            if (poll) {
                out = consumer.receive(target, timeout);
            } else {
                Exchange exchange = target.createExchange(
                        "InOut".equals(exchangePattern) ? ExchangePattern.InOut : ExchangePattern.InOnly);
                exchange.getMessage().setBody(inputBody);
                if (!inputHeaders.isEmpty()) {
                    exchange.getMessage().setHeaders(inputHeaders);
                }
                if (isDirectWithoutConsumer(target)) {
                    // direct waits 30 seconds for a consumer by default: no route will start to consume it now
                    throw new CamelExchangeException("No consumers available on endpoint: " + target, exchange);
                }
                CompletableFuture<Exchange> future = producer.asyncSend(target, exchange);
                try {
                    out = future.get(timeout, TimeUnit.MILLISECONDS);
                } catch (TimeoutException e) {
                    // the exchange goes on in the integration, but the caller has its answer
                    throw new SendTimeoutException(exchange, timeout);
                } catch (ExecutionException e) {
                    throw e.getCause() instanceof Exception ex ? ex : e;
                } catch (InterruptedException e) {
                    // keep the interrupt for the caller, such as a console call that is stopped
                    Thread.currentThread().interrupt();
                    throw new CamelExchangeException("The send was interrupted", exchange, e);
                }
            }
        }
        return out;
    }

    /**
     * Whether the endpoint is a direct endpoint that no route consumes from.
     */
    private boolean isDirectWithoutConsumer(Endpoint target) {
        String key = target.getEndpointKey();
        if (key == null || !key.startsWith("direct:")) {
            return false;
        }
        String path = StringHelper.before(key, "?", key);
        for (Route route : getCamelContext().getRoutes()) {
            String consumer = route.getEndpoint().getEndpointKey();
            if (consumer != null && path.equals(StringHelper.before(consumer, "?", consumer))) {
                return false;
            }
        }
        return true;
    }

    /**
     * The send did not complete within the timeout.
     */
    private static final class SendTimeoutException extends CamelExchangeException {

        SendTimeoutException(Exchange exchange, long timeout) {
            super("The send did not complete within " + timeout + " millis (the exchange goes on in the integration)",
                  exchange);
        }
    }

    /**
     * Why nothing was sent: no endpoint matches, or, without an endpoint, there is no route to send to (before, that
     * was reported as sent).
     */
    private static Exception noTarget(String endpoint) {
        if (endpoint != null) {
            return new NoSuchEndpointException(endpoint);
        }
        return new IllegalArgumentException("No endpoint to send to: give the endpoint, as there are no routes");
    }

    private Endpoint findTarget(String endpoint) {
        Endpoint target = null;
        if (endpoint == null) {
            List<Route> routes = getCamelContext().getRoutes();
            if (!routes.isEmpty()) {
                // grab endpoint from 1st route
                target = routes.get(0).getEndpoint();
            }
        } else {
            // is the endpoint a pattern or route id
            boolean scheme = endpoint.contains(":");
            boolean pattern = endpoint.endsWith("*");
            if (!scheme || pattern) {
                if (!scheme) {
                    endpoint = endpoint + "*";
                }
                for (Route route : getCamelContext().getRoutes()) {
                    Endpoint e = route.getEndpoint();
                    if (EndpointHelper.matchEndpoint(getCamelContext(), e.getEndpointUri(), endpoint)) {
                        target = e;
                        break;
                    }
                }
                if (target == null) {
                    // okay it may refer to a route id
                    for (Route route : getCamelContext().getRoutes()) {
                        String id = route.getRouteId();
                        Endpoint e = route.getEndpoint();
                        if (EndpointHelper.matchEndpoint(getCamelContext(), id, endpoint)) {
                            target = e;
                            break;
                        }
                    }
                }
            } else {
                target = getCamelContext().getEndpoint(endpoint);
            }
        }
        return target;
    }

    private Object prepareBody(String body, String bodyEncoding) throws Exception {
        if (bodyEncoding != null) {
            if (!"base64".equalsIgnoreCase(bodyEncoding)) {
                throw new IllegalArgumentException("Unsupported bodyEncoding: " + bodyEncoding + " (supported: base64)");
            }
            return Base64.getDecoder().decode(body);
        }
        Object b = body;
        if (body.startsWith("file:")) {
            // the content of the file, not a stream: an endpoint that hands the message to another thread (seda, a
            // stub) reads the body after the send returns, when a stream would be closed already
            b = Files.readAllBytes(new File(body.substring(5)).toPath());
        }
        return b;
    }

    private Map<String, Object> prepareHeaders(Map<String, Object> options) {
        Map<String, Object> answer = new HashMap<>();
        options.forEach((k, v) -> {
            if (isCustomHeader(k)) {
                answer.put(k, v);
            }
        });
        return answer;
    }

    private static boolean isCustomHeader(String key) {
        return !BODY.equals(key) && !BODY_ENCODING.equals(key) && !BODY_MAX_CHARS.equals(key) && !POLL.equals(key)
                && !POLL_TIMEOUT.equals(key)
                && !EXCHANGE_PATTERN.equals(key) && !ENDPOINT.equals(key)
                && !"CamelHttpPath".equals(key); // do not include ourself /q/dev/send
    }

}
