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
package org.apache.camel.component.platform.http.vertx;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import io.netty.handler.codec.http.HttpHeaderValues;
import io.vertx.core.Context;
import io.vertx.core.Future;
import io.vertx.core.MultiMap;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.net.SocketAddress;
import io.vertx.ext.web.RoutingContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.TypeConverter;
import org.apache.camel.http.base.HttpHelper;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.TlsPeerCertificateSupport;
import org.apache.camel.support.http.HttpUtil;
import org.apache.camel.util.IOHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.support.http.HttpUtil.determineResponseCode;
import static org.apache.camel.util.CollectionHelper.appendEntry;

/*
 * Supporting class for the platform-http-vertx component.
 *
 * Please note that many of the methods in this class are part of the component's hot-path, therefore, please be mindful
 * about the performance implications of the code (i.e.: keep methods small, avoid costly operations, etc).
 */
public final class VertxPlatformHttpSupport {
    private static final Logger LOGGER = LoggerFactory.getLogger(VertxPlatformHttpSupport.class);
    public static final String DEFAULT_CONTENT_TYPE_ON_EXCEPTION = "text/plain; charset=utf-8";

    private VertxPlatformHttpSupport() {
    }

    static Object toHttpResponse(
            RoutingContext ctx, Message message, HeaderFilterStrategy headerFilterStrategy,
            boolean muteExceptions) {
        final Exchange exchange = message.getExchange();

        HttpServerResponse response = ctx.response();
        final int code = determineResponseCode(exchange, message.getBody());
        response.setStatusCode(code);

        // copy headers from Message to Response
        if (headerFilterStrategy != null) {
            copyMessageHeadersToResponse(response, ctx.pathParams(), message, headerFilterStrategy, exchange);
        }

        final Object body = getBody(message, muteExceptions, exchange);

        // set the content-length if it can be determined, or chunked encoding
        final Integer length = determineContentLength(body);
        if (length != null) {
            response.putHeader("Content-Length", String.valueOf(length));
        } else {
            response.setChunked(true);
        }

        // set the content type in the response.
        final String contentType = MessageHelper.getContentType(message);
        if (contentType != null) {
            // set content-type
            response.putHeader("Content-Type", contentType);
        }
        return body;
    }

    private static Object getBody(Message message, boolean muteExceptions, Exchange exchange) {
        final Exception exception = exchange.getException();

        if (exception != null) {
            return handleExceptions(message, muteExceptions, exception, exchange);
        }
        return message.getBody();
    }

    private static Object handleExceptions(Message message, boolean muteExceptions, Exception exception, Exchange exchange) {
        Object body;
        if (muteExceptions) {
            body = ""; // do not include stacktrace in body
            // force content type to be text/plain as that is what the stacktrace is
            message.setHeader(Exchange.CONTENT_TYPE, DEFAULT_CONTENT_TYPE_ON_EXCEPTION);
        } else {
            // we failed due an exception so print it as plain text
            final String stackTrace = ExceptionHelper.stackTraceToString(exception);

            // the body should then be the stacktrace
            body = ByteBuffer.wrap(stackTrace.getBytes(StandardCharsets.UTF_8));
            // force content type to be text/plain as that is what the stacktrace is
            message.setHeader(Exchange.CONTENT_TYPE, DEFAULT_CONTENT_TYPE_ON_EXCEPTION);
        }

        return body;
    }

    private static void copyMessageHeadersToResponse(
            HttpServerResponse response, Map<String, String> pathParams,
            Message message, HeaderFilterStrategy headerFilterStrategy, Exchange exchange) {
        final TypeConverter tc = exchange.getContext().getTypeConverter();

        for (Map.Entry<String, Object> entry : message.getHeaders().entrySet()) {
            final String key = entry.getKey();

            // skip headers that are path-params as we do not want to leak them back to the caller
            if (pathParams.containsKey(key)) {
                continue;
            }

            if (!HttpHelper.isValidHeaderName(key)) {
                // a message header can have any name, for example a form field or a query parameter mapped to a
                // header, but it cannot be sent as an HTTP header, and the route has already run
                if (LOGGER.isDebugEnabled()) {
                    LOGGER.debug("Skipping header {} in the response, as its name is not a valid HTTP header name",
                            HttpHelper.sanitizeLog(key));
                }
                continue;
            }

            final Object value = entry.getValue();
            // use an iterator as there can be multiple values. (must not use a delimiter)
            final Iterator<?> it = ObjectHelper.createIterator(value, null, true);

            putHeader(response, headerFilterStrategy, exchange, it, tc, key);
        }
    }

    private static void putHeader(
            HttpServerResponse response, HeaderFilterStrategy headerFilterStrategy, Exchange exchange, Iterator<?> it,
            TypeConverter tc, String key) {

        HttpUtil.applyHeader(headerFilterStrategy, exchange, it, tc, key,
                (values, firstValue) -> applyHeader(response, key, values, firstValue));
    }

    private static void applyHeader(HttpServerResponse response, String key, List<String> values, String firstValue) {
        if (values != null) {
            response.putHeader(key, values);
        } else if (firstValue != null) {
            response.putHeader(key, firstValue);
        }
    }

    static Integer determineContentLength(Object body) {
        if (body instanceof byte[] byteArray) {
            return byteArray.length;
        } else if (body instanceof ByteBuffer bytebuffer) {
            return bytebuffer.remaining();
        }
        return null;
    }

    static Future<Void> writeResponse(
            RoutingContext ctx, Exchange camelExchange, HeaderFilterStrategy headerFilterStrategy, boolean muteExceptions) {
        final Promise<Void> promise = Promise.promise();

        // Nothing to do if the response is already ended due to request timeout etc
        if (ctx.response().ended()) {
            promise.complete();
            return promise.future();
        }

        try {
            final Object body = asText(toHttpResponse(ctx, camelExchange.getMessage(), headerFilterStrategy, muteExceptions));
            if (body == null) {
                LOGGER.trace("No payload to send as reply for exchange: {}", camelExchange);
                StreamingMultipartBody.responseWriting(ctx, ctx.end());
                promise.complete();
            } else if (body instanceof String string) {
                // write the text in the charset declared by the response Content-Type (vert.x writes a String as UTF-8)
                String charset = responseCharset(ctx);
                if (charset != null) {
                    StreamingMultipartBody.responseWriting(ctx, ctx.end(Buffer.buffer(string, charset)));
                } else {
                    StreamingMultipartBody.responseWriting(ctx, ctx.end(string));
                }
                promise.complete();
            } else if (body instanceof InputStream inputstream) {
                writeResponseAs(promise, ctx, inputstream);
            } else if (body instanceof Buffer buffer) {
                StreamingMultipartBody.responseWriting(ctx, ctx.end(buffer));
                promise.complete();
            } else if (body instanceof ByteBuffer bb) {
                writeResponseAs(promise, ctx, bb);
            } else {
                writeResponseAsFallback(promise, camelExchange, body, ctx);
            }
        } catch (Exception e) {
            promise.fail(e);
        }

        return promise.future();
    }

    /**
     * Text and a single value (a number, a boolean, a character or an enum) become a String, written as text in the
     * charset of the response Content-Type: the type converter would write a number in its binary form (an Integer as 4
     * bytes), and a StringBuilder in the charset of the exchange.
     */
    private static Object asText(Object body) {
        if (body instanceof CharSequence || body instanceof Number || body instanceof Boolean
                || body instanceof Character || body instanceof Enum<?>) {
            return body.toString();
        }
        return body;
    }

    /**
     * The charset declared by the response Content-Type header, or null when there is no Content-Type header, it
     * declares no charset, or the charset is not supported.
     */
    private static String responseCharset(RoutingContext ctx) {
        String contentType = ctx.response().headers().get("Content-Type");
        if (contentType == null) {
            return null;
        }
        String charset = IOHelper.getCharsetNameFromContentType(contentType);
        if (charset == null || charset.isEmpty()) {
            return null;
        }
        try {
            return Charset.isSupported(charset) ? charset : null;
        } catch (IllegalCharsetNameException e) {
            return null;
        }
    }

    private static void writeResponseAsFallback(Promise<Void> promise, Exchange camelExchange, Object body, RoutingContext ctx)
            throws NoTypeConversionAvailableException {
        final TypeConverter tc = camelExchange.getContext().getTypeConverter();

        // favour input stream first
        InputStream is = tc.tryConvertTo(InputStream.class, camelExchange, body);
        if (is != null) {
            writeResponseAs(promise, ctx, is);
            return;
        }
        // then fallback to byte buffer
        ByteBuffer bb = tc.tryConvertTo(ByteBuffer.class, camelExchange, body);
        if (bb != null) {
            writeResponseAs(promise, ctx, bb);
            return;
        }
        throw noTypeConversion(camelExchange, body, ExchangeHelper.getContentType(camelExchange));
    }

    /**
     * A Map, a List or an object (a body unmarshalled from JSON, XML or CSV, or built in the route) cannot become the
     * response, and the converter's message only names the conversion: say what the body is, the step that set it, and
     * the marshal that writes it, in the data format the Content-Type names (CAMEL-25751, CAMEL-25749).
     */
    static NoTypeConversionAvailableException noTypeConversion(Exchange exchange, Object body, String contentType) {
        String hint = BodyFacts.hint(exchange, BodyFacts.Need.BYTES, contentType);
        if (hint == null) {
            return new NoTypeConversionAvailableException(body, InputStream.class);
        }
        // the REST binding writes json and xml
        String format = BodyFacts.dataFormatOf(contentType);
        String binding = format == null ? "; or let the REST binding write it (bindingMode: json or xml)"
                : "json".equals(format) ? "; or let the REST binding write it (bindingMode: json)"
                : "jacksonXml".equals(format) ? "; or let the REST binding write it (bindingMode: xml)" : "";
        return new NoTypeConversionAvailableException(
                NoTypeConversionAvailableException.createMessage(body, InputStream.class) + ": "
                                                      + BodyFacts.describe(exchange) + ", which is not an HTTP response body: "
                                                      + hint + ", as the last step of the route" + binding,
                body, InputStream.class);
    }

    private static void writeResponseAs(Promise<Void> promise, RoutingContext ctx, ByteBuffer bb) {
        final Buffer b = Buffer.buffer(bb.capacity());
        b.setBytes(0, bb);
        StreamingMultipartBody.responseWriting(ctx, ctx.end(b));
        promise.complete();
    }

    private static void writeResponseAs(Promise<Void> promise, RoutingContext ctx, InputStream is) {
        // the promise completes once the response has been written
        StreamingMultipartBody.responseWriting(ctx, promise.future());
        HttpServerResponse response = ctx.response();
        Vertx vertx = ctx.vertx();
        Context context = vertx.getOrCreateContext();

        // For SSE streams, flush each chunk immediately instead of greedily filling the buffer
        String contentType = response.headers().get("Content-Type");
        boolean eagerFlush = contentType != null && contentType.startsWith("text/event-stream");

        // Process the InputStream async to avoid blocking the Vert.x event loop on large responses
        AsyncInputStream asyncInputStream = new AsyncInputStream(vertx, context, is, eagerFlush);
        context.runOnContext(event -> asyncInputStream.pipe()
                .endOnFailure(false)
                .to(response)
                .onComplete(result -> asyncInputStream.close(closeResult -> {
                    if (result.failed()) {
                        Throwable cause = result.cause();
                        if (cause == asyncInputStream.getReadFailure()) {
                            promise.fail(cause);
                        } else {
                            // The InputStream did not fail, so writing to the response did. That happens when the
                            // client has gone away, possibly before the response has been flagged as closed.
                            promise.fail(new ResponseWriteException(cause));
                        }
                    } else {
                        promise.complete();
                    }
                })));
    }

    static void populateTlsPeer(Exchange exchange, HttpServerRequest request) {
        TlsPeerCertificateSupport.populateFromSession(exchange, request.sslSession());
    }

    static void populateCamelHeaders(
            RoutingContext ctx,
            Map<String, Object> headersMap,
            Exchange exchange,
            HeaderFilterStrategy headerFilterStrategy) {

        final HttpServerRequest request = ctx.request();
        populateTlsPeer(exchange, request);
        headersMap.put(Exchange.HTTP_PATH, ctx.normalizedPath());

        if (headerFilterStrategy != null) {
            applyHeaderFilterStrategy(ctx, headersMap, exchange, headerFilterStrategy, request);
        }

        // Path parameters: the value from the path wins over an incoming header of that name. A path parameter is
        // single-valued and part of the route's contract, so appending would turn ${header.sku} into a list and a
        // correct value would fail (CAMEL-24910); a query parameter may repeat and is still appended.
        for (Map.Entry<String, String> en : ctx.pathParams().entrySet()) {
            headersMap.put(en.getKey(), en.getValue());
        }

        SocketAddress localAddress = request.localAddress();
        if (localAddress != null) {
            headersMap.put(VertxPlatformHttpConstants.LOCAL_ADDRESS, localAddress);
        }

        SocketAddress remoteAddress = request.remoteAddress();
        if (remoteAddress != null) {
            headersMap.put(VertxPlatformHttpConstants.REMOTE_ADDRESS, remoteAddress);
        }

        // NOTE: these headers is applied using the same logic as camel-http/camel-jetty to be consistent
        headersMap.put(Exchange.HTTP_METHOD, request.method().toString());
        // strip query parameters from the uri
        headersMap.put(Exchange.HTTP_URL, request.absoluteURI());
        // uri is without the host and port
        headersMap.put(Exchange.HTTP_URI, request.uri());
        headersMap.put(Exchange.HTTP_QUERY, request.query());
        headersMap.put(Exchange.HTTP_RAW_QUERY, request.query());
    }

    // Note: this is in the hot path of the platform http, so be mindful with performance here
    private static void applyHeaderFilterStrategy(
            RoutingContext ctx, Map<String, Object> headersMap, Exchange exchange, HeaderFilterStrategy headerFilterStrategy,
            HttpServerRequest request) {
        final MultiMap requestHeaders = request.headers();
        applyAuthHeaders(headersMap, exchange, headerFilterStrategy, requestHeaders);
        applyHeaders(headersMap, exchange, headerFilterStrategy, requestHeaders);

        // process uri parameters as headers
        final MultiMap pathParameters = ctx.queryParams();
        // continue if the map is not empty, otherwise there are no params
        if (!pathParameters.isEmpty()) {
            applyHeaders(headersMap, exchange, headerFilterStrategy, pathParameters);
        }
    }

    private static void applyHeaders(
            Map<String, Object> headersMap, Exchange exchange, HeaderFilterStrategy headerFilterStrategy,
            MultiMap requestHeaders) {

        final List<Map.Entry<String, String>> entries = requestHeaders.entries();
        for (var entry : entries) {
            final String name = entry.getKey();
            final String value = entry.getValue();

            // add the headers one by one, and use the header filter strategy
            if (!headerFilterStrategy.applyFilterToExternalHeaders(name, value, exchange)) {
                appendEntry(headersMap, name, value);
            }
        }
    }

    private static void applyAuthHeaders(
            Map<String, Object> headersMap, Exchange exchange, HeaderFilterStrategy headerFilterStrategy,
            MultiMap requestHeaders) {
        final String authorization = requestHeaders.get("authorization");
        // store a special header that this request was authenticated using HTTP Basic
        if (authorization != null && authorization.trim().startsWith("Basic")) {
            if (!headerFilterStrategy.applyFilterToExternalHeaders(Exchange.AUTHENTICATION, "Basic", exchange)) {
                appendEntry(headersMap, Exchange.AUTHENTICATION, "Basic");
            }
        }
    }

    static boolean isMultiPartFormData(RoutingContext ctx) {
        return isContentTypeMatching(ctx, HttpHeaderValues.MULTIPART_FORM_DATA.toString());
    }

    static boolean isFormUrlEncoded(RoutingContext ctx) {
        return isContentTypeMatching(ctx, HttpHeaderValues.APPLICATION_X_WWW_FORM_URLENCODED.toString());
    }

    private static boolean isContentTypeMatching(RoutingContext ctx, String expectedContentType) {
        String contentType = ctx.parsedHeaders().contentType().value();
        boolean match = false;
        if (org.apache.camel.util.ObjectHelper.isNotEmpty(contentType)) {
            String lowerCaseContentType = contentType.toLowerCase();
            match = lowerCaseContentType.startsWith(expectedContentType);
        }
        return match;
    }
}
