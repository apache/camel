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
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.CamelExchangeException;
import org.apache.camel.Consumer;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.NoSuchEndpointException;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.Route;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.EmbeddedHttpService;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestRegistry;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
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

    /**
     * A message to send as it is, as the body option of a caller in this JVM (the CLI connector, CAMEL-29020): its body
     * and headers can be of any type and name, where the other options are text; and what to do with the exchange
     * before it is sent (or null).
     */
    public record Input(Object body, Map<String, Object> headers, java.util.function.Consumer<Exchange> prepare) {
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
     * given. A route of the Rest DSL is called with an HTTP request to the HTTP server of the integration
     */
    @Metadata(label = "query",
              description = "Where to send: an endpoint URI, or a pattern matched against the endpoints the routes consume from and then against the route ids (a text without a colon matches as a prefix). The endpoint of the first route when not given. A route of the Rest DSL is called with an HTTP request to the HTTP server of the integration",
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
        Object body = body(options);
        String exchangePattern = optionString(options, EXCHANGE_PATTERN);
        boolean poll = optionBoolean(options, POLL, false);
        // bounds the send as well as the poll: a send to direct:nope waited for the 30 seconds of direct, longer than
        // the CLI waits for the answer (CAMEL-26929)
        int timeout = optionInt(options, POLL_TIMEOUT, pollTimeout);

        Endpoint target = null;
        Exchange out = null;
        Exception cause = null;
        try {
            target = findTarget(endpoint, poll, options);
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
        Object body = body(options);
        String exchangePattern = optionString(options, EXCHANGE_PATTERN);
        boolean poll = optionBoolean(options, POLL, false);
        // bounds the send as well as the poll: a send to direct:nope waited for the 30 seconds of direct, longer than
        // the CLI waits for the answer (CAMEL-26929)
        int timeout = optionInt(options, POLL_TIMEOUT, pollTimeout);

        Endpoint target = null;
        Exchange out = null;
        Exception cause = null;
        try {
            target = findTarget(endpoint, poll, options);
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
            Endpoint target, boolean poll, int timeout, String exchangePattern, Object body, Map<String, Object> options)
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
                if (body instanceof Input input && input.prepare() != null) {
                    input.prepare().accept(exchange);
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

    private Endpoint findTarget(String endpoint, boolean poll, Map<String, Object> options) {
        if (endpoint != null && endpoint.contains(":") && !endpoint.endsWith("*")) {
            return getCamelContext().getEndpoint(endpoint);
        }
        Route route = findRoute(endpoint);
        if (route == null) {
            return null;
        }
        if (!poll && isRestRoute(route)) {
            return restTarget(route, options);
        }
        return route.getEndpoint();
    }

    /**
     * The route to send to: the first route when no endpoint is given, or else the route with that id, or else the
     * first route whose endpoint, or else whose id, matches the pattern (a text without a colon matches as a prefix).
     */
    private Route findRoute(String endpoint) {
        List<Route> routes = getCamelContext().getRoutes();
        if (endpoint == null) {
            return routes.isEmpty() ? null : routes.get(0);
        }
        // the id of a route as it is comes first: orders is not a prefix that finds orders-eu
        for (Route route : routes) {
            if (endpoint.equals(route.getRouteId())) {
                return route;
            }
        }
        String pattern = endpoint.contains(":") ? endpoint : endpoint + "*";
        for (Route route : routes) {
            if (EndpointHelper.matchEndpoint(getCamelContext(), route.getEndpoint().getEndpointUri(), pattern)) {
                return route;
            }
        }
        // okay it may refer to a route id
        for (Route route : routes) {
            if (EndpointHelper.matchEndpoint(getCamelContext(), route.getRouteId(), pattern)) {
                return route;
            }
        }
        return null;
    }

    private static boolean isRestRoute(Route route) {
        String uri = route.getEndpoint().getEndpointUri();
        return uri != null && "rest".equals(StringHelper.before(uri, ":"));
    }

    /**
     * The endpoint to send to a Rest DSL route: the consumer endpoint of the route is rest:verb:path, and sending to it
     * makes a rest producer, an HTTP client that has no host (CAMEL-28917). Instead, the message is sent as an HTTP
     * request to the HTTP server of the integration that serves the route, so it goes through the REST layer (binding,
     * client request validation, ...) as a request of an external client does. The rest producer does no binding of its
     * own (the body is sent as it is), and the path parameters are filled from the headers.
     */
    private Endpoint restTarget(Route route, Map<String, Object> options) {
        RestRegistry.RestService service = findRestService(route);
        if (service == null) {
            // not registered (such as a route that is not started): send as before
            return route.getEndpoint();
        }
        String method = service.getMethod();
        String basePath = service.getBasePath() != null ? service.getBasePath() : "";
        String uriTemplate = service.getUriTemplate();
        String path = joinPath(basePath, uriTemplate);
        String verb = method != null ? method.toUpperCase(Locale.ENGLISH) : "";

        String contextPath = contextPath();
        String server = restServer(route);
        if (server == null) {
            throw new IllegalArgumentException(
                    "Cannot send to the REST route " + route.getRouteId() + " (" + verb + " " + contextPath + path
                                               + ") as the host and port of the HTTP server that serves it are not known."
                                               + " Send to the HTTP URL of the service instead, such as --endpoint=http://host:port"
                                               + contextPath + path);
        }
        String host = server + contextPath;

        for (String name : pathParameters(path)) {
            if (!options.containsKey(name) || !isCustomHeader(name)) {
                throw new IllegalArgumentException(
                        "The REST route " + route.getRouteId() + " (" + verb + " " + path + ") has the path parameter {"
                                                   + name + "}: give its value as the header " + name + ", such as --header="
                                                   + name + "=123");
            }
        }

        StringBuilder uri = new StringBuilder("rest:").append(method).append(':').append(basePath);
        if (uriTemplate != null) {
            uri.append(':').append(uriTemplate);
        }
        uri.append("?host=").append(host);
        // the server does the binding: the body is sent as it is
        uri.append("&bindingMode=off");
        // the producer sends produces as Content-Type and consumes as Accept, when the message does not have them
        String consumes = service.getConsumes();
        if (ObjectHelper.isNotEmpty(consumes)) {
            uri.append("&produces=").append(StringHelper.before(consumes, ",", consumes).trim());
        }
        String produces = service.getProduces();
        if (ObjectHelper.isNotEmpty(produces)) {
            uri.append("&consumes=").append(produces);
        }
        return getCamelContext().getEndpoint(uri.toString());
    }

    private RestRegistry.RestService findRestService(Route route) {
        RestRegistry registry = PluginHelper.getRestRegistry(getCamelContext());
        if (registry == null) {
            return null;
        }
        RestRegistry.RestService byId = null;
        for (RestRegistry.RestService service : registry.listAllRestServices()) {
            if (service.isSpecification()) {
                continue;
            }
            if (route.getConsumer() != null && service.getConsumer() == route.getConsumer()) {
                return service;
            }
            if (byId == null && route.getRouteId().equals(service.getRouteId())) {
                byId = service;
            }
        }
        return byId;
    }

    /**
     * The scheme, host and port of the HTTP server that serves the route: the address of the endpoint of the HTTP
     * consumer of the route (such as platform-http, jetty or undertow), or else of the embedded HTTP server (such as
     * the one of Spring Boot or Quarkus), or else of the rest configuration. A server that listens on all interfaces is
     * called on localhost.
     *
     * @return the server, such as http://localhost:8080, or null when its port is not known
     */
    private String restServer(Route route) {
        String scheme = null;
        String host = null;
        int port = 0;

        Consumer consumer = route.getConsumer();
        if (consumer != null && consumer.getEndpoint() instanceof EndpointServiceLocation location) {
            URI url = parseServerUrl(location.getServiceUrl());
            if (url != null && url.getPort() > 0) {
                scheme = url.getScheme();
                host = url.getHost();
                port = url.getPort();
            }
        }
        if (port <= 0) {
            EmbeddedHttpService server = CamelContextHelper.findSingleByType(getCamelContext(), EmbeddedHttpService.class);
            if (server != null && server.getServerPort() > 0) {
                scheme = server.getScheme();
                port = server.getServerPort();
            }
        }
        RestConfiguration config = getCamelContext().getRestConfiguration();
        if (port <= 0 && config.getPort() > 0) {
            scheme = config.getScheme();
            host = config.getHost();
            port = config.getPort();
        }
        if (port <= 0) {
            return null;
        }
        if (ObjectHelper.isEmpty(scheme)) {
            scheme = "http";
        }
        if (ObjectHelper.isEmpty(host) || "0.0.0.0".equals(host) || "::".equals(host) || "[::]".equals(host)) {
            host = "localhost";
        }
        return scheme + "://" + host + ":" + port;
    }

    /**
     * The scheme and authority of the address of an HTTP consumer, which can have a path (with {name} placeholders).
     */
    private static URI parseServerUrl(String url) {
        if (url == null || !url.contains("://")) {
            return null;
        }
        String scheme = StringHelper.before(url, "://");
        String rest = StringHelper.after(url, "://");
        int end = rest.length();
        for (char c : new char[] { '/', '?', '#' }) {
            int idx = rest.indexOf(c);
            if (idx >= 0 && idx < end) {
                end = idx;
            }
        }
        try {
            return new URI(scheme + "://" + rest.substring(0, end));
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /**
     * The context path of the rest configuration (such as /api), which the HTTP server serves the REST services under.
     */
    private String contextPath() {
        String contextPath = getCamelContext().getRestConfiguration().getContextPath();
        if (ObjectHelper.isEmpty(contextPath)) {
            return "";
        }
        contextPath = FileUtil.stripTrailingSeparator(FileUtil.stripLeadingSeparator(contextPath.trim()));
        return contextPath.isEmpty() ? "" : "/" + contextPath;
    }

    private static String joinPath(String basePath, String uriTemplate) {
        String path = basePath.startsWith("/") ? basePath : "/" + basePath;
        if (ObjectHelper.isNotEmpty(uriTemplate)) {
            path = FileUtil.stripTrailingSeparator(path) + (uriTemplate.startsWith("/") ? "" : "/") + uriTemplate;
        }
        return path;
    }

    /**
     * The names of the {name} path parameters of the path.
     */
    private static List<String> pathParameters(String path) {
        List<String> answer = new ArrayList<>();
        int start = path.indexOf('{');
        while (start >= 0) {
            int end = path.indexOf('}', start);
            if (end < 0) {
                break;
            }
            answer.add(path.substring(start + 1, end));
            start = path.indexOf('{', end);
        }
        return answer;
    }

    /** The body option: a text, or the message of a caller in this JVM. */
    private Object body(Map<String, Object> options) {
        if (options.get(BODY) instanceof Input input) {
            return input;
        }
        String text = optionString(options, BODY);
        return text != null ? text : "";
    }

    private Object prepareBody(Object value, String bodyEncoding) throws Exception {
        if (value instanceof Input input) {
            return input.body();
        }
        String body = (String) value;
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
        if (options.get(BODY) instanceof Input input) {
            return new HashMap<>(input.headers());
        }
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
