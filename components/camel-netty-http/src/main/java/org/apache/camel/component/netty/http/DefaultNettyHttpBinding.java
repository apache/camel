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
package org.apache.camel.component.netty.http;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.ObjectOutputStream;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.DefaultHttpHeadersFactory;
import io.netty.handler.codec.http.DefaultHttpRequest;
import io.netty.handler.codec.http.DefaultHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.util.ReferenceCountUtil;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.TypeConverter;
import org.apache.camel.component.netty.NettyConverter;
import org.apache.camel.http.base.HttpHeaderFilterStrategy;
import org.apache.camel.http.base.HttpHelper;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static io.netty.handler.codec.http.HttpHeaderNames.TRANSFER_ENCODING;
import static io.netty.handler.codec.http.HttpHeaderValues.CHUNKED;
import static org.apache.camel.support.http.HttpUtil.determineResponseCode;

/**
 * Default {@link NettyHttpBinding}.
 */
public class DefaultNettyHttpBinding implements NettyHttpBinding, Cloneable {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultNettyHttpBinding.class);
    private HeaderFilterStrategy headerFilterStrategy = new HttpHeaderFilterStrategy();

    public DefaultNettyHttpBinding() {
    }

    public DefaultNettyHttpBinding(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public DefaultNettyHttpBinding copy() {
        try {
            return (DefaultNettyHttpBinding) this.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    @Override
    public Message toCamelMessage(FullHttpRequest request, Exchange exchange, NettyHttpConfiguration configuration)
            throws Exception {
        LOG.trace("toCamelMessage: {}", request);

        NettyHttpMessage answer = new NettyHttpMessage(exchange.getContext(), request, null);
        answer.setExchange(exchange);
        if (configuration.isMapHeaders()) {
            populateCamelHeaders(request, answer.getHeaders(), exchange, configuration);
        }

        if (configuration.isHttpProxy() || configuration.isDisableStreamCache()) {
            // keep the body as is, and use type converters
            // for proxy use case pass the request body buffer directly to the response to avoid additional processing
            // we need to retain it so that the request can be released and we can keep the content
            answer.setBody(request.content().retain());
            answer.getExchange().getExchangeExtension().setStreamCacheDisabled(true);
            exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                @Override
                public void onDone(Exchange exchange) {
                    if (request.content().refCnt() > 0) {
                        LOG.debug("Releasing Netty HttpResponse ByteBuf");
                        ReferenceCountUtil.release(request.content());
                    }
                }
            });
        } else {
            // turn the body into stream cached (on the client/consumer side we can facade the netty stream instead of converting to byte array)
            NettyChannelBufferStreamCache cache = new NettyChannelBufferStreamCache(request.content());
            // add on completion to the cache which is needed for Camel to keep track of the lifecycle of the cache
            exchange.getExchangeExtension().addOnCompletion(new NettyChannelBufferStreamCacheOnCompletion(cache));
            answer.setBody(cache);
        }
        return answer;
    }

    @Override
    public Message toCamelMessage(InboundStreamHttpRequest request, Exchange exchange, NettyHttpConfiguration configuration)
            throws Exception {
        LOG.trace("toCamelMessage: {}", request);

        NettyHttpMessage answer = new NettyHttpMessage(exchange.getContext(), null, null);
        answer.setExchange(exchange);
        if (configuration.isMapHeaders()) {
            populateCamelHeaders(request.getHttpRequest(), answer.getHeaders(), exchange, configuration);
        }

        answer.setBody(request.getInputStream());
        return answer;
    }

    @Override
    public void populateCamelHeaders(
            HttpRequest request, Map<String, Object> headers, Exchange exchange, NettyHttpConfiguration configuration)
            throws Exception {
        LOG.trace("populateCamelHeaders: {}", request);

        // NOTE: these headers is applied using the same logic as camel-http/camel-jetty to be consistent

        headers.put(NettyHttpConstants.HTTP_METHOD, request.method().name());
        // strip query parameters from the uri
        String s = request.uri();
        if (s.contains("?")) {
            s = StringHelper.before(s, "?");
        }

        // we want the full path for the url, as the client may provide the url in the HTTP headers as absolute or relative, eg
        //   /foo
        //   http://servername/foo
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            String http = configuration.isSsl() ? "https://" : "http://";
            if (configuration.getPort() != 80 && configuration.getPort() != 443) {
                s = http + configuration.getHost() + ":" + configuration.getPort() + s;
            } else {
                s = http + configuration.getHost() + s;
            }
        }

        headers.put(NettyHttpConstants.HTTP_URL, s);
        // uri is without the host and port
        URI uri = new URI(request.uri());
        // uri is path and query parameters
        headers.put(NettyHttpConstants.HTTP_URI, uri.getPath());
        headers.put(NettyHttpConstants.HTTP_QUERY, uri.getQuery());
        headers.put(NettyHttpConstants.HTTP_RAW_QUERY, uri.getRawQuery());
        // when the request URI is relative (e.g. /foo?x=1), uri.getScheme() and
        // uri.getHost() return null; fall back to the endpoint configuration.
        // For absolute URIs (e.g. proxy-style: GET http://example.com/foo HTTP/1.1),
        // use the URI's own values so the proxy forwards to the correct target.
        final boolean isRelativeUri = uri.getHost() == null;
        final boolean ssl = configuration.isSsl() || "https".equals(uri.getScheme());
        headers.put(NettyHttpConstants.HTTP_SCHEME, uri.getScheme() != null ? uri.getScheme() : (ssl ? "https" : "http"));
        if (isRelativeUri) {
            // Relative request line: prefer the Host HTTP header (sent by all HTTP/1.1 clients),
            // then fall back to configuration.getHost() (consistent with platform-http-vertx).
            String hostHeader = request.headers().get(HttpHeaderNames.HOST);
            if (hostHeader != null && !hostHeader.isEmpty()) {
                // Strip optional port from the Host header value (e.g. "example.com:8080" -> "example.com").
                // Guard against IPv6 literals: for "Host: [::1]" lastIndexOf(':') hits a colon inside the
                // brackets, not a port separator.  Only strip when the colon comes after the closing ']'
                // (or when there is no '[' at all), per RFC 7230 §5.4.
                int colonIdx = hostHeader.lastIndexOf(':');
                if (colonIdx > 0 && !(hostHeader.startsWith("[") && colonIdx <= hostHeader.lastIndexOf(']'))) {
                    hostHeader = hostHeader.substring(0, colonIdx);
                }
            }
            headers.put(NettyHttpConstants.HTTP_HOST,
                    hostHeader != null && !hostHeader.isEmpty() ? hostHeader : configuration.getHost());
        } else {
            headers.put(NettyHttpConstants.HTTP_HOST, uri.getHost());
        }
        final int port = uri.getPort();
        // For relative URIs the request line has no port; use the consumer's configured port.
        // For absolute URIs without an explicit port (e.g. GET http://example.com/foo) keep
        // the conventional 80/443 default so proxy forwarding targets the correct port.
        headers.put(NettyHttpConstants.HTTP_PORT,
                port > 0 ? port : isRelativeUri ? configuration.getPort() : (ssl ? 443 : 80));

        // strip the starting endpoint path so the path is relative to the endpoint uri
        final String path = stripPath(configuration, uri);
        // keep the path uri using the case the request provided (do not convert to lower case)
        headers.put(NettyHttpConstants.HTTP_PATH, path);

        if (LOG.isTraceEnabled()) {
            LOG.trace("HTTP-Method {}", request.method().name());
            LOG.trace("HTTP-Uri {}", request.uri());
        }

        for (String name : request.headers().names()) {
            // mapping the content-type
            if (name.equalsIgnoreCase("content-type")) {
                name = NettyHttpConstants.CONTENT_TYPE;
            }

            // add the headers one by one, and use the header filter strategy
            List<String> values = request.headers().getAll(name);
            Iterator<?> it = ObjectHelper.createIterator(values, ",", true);
            while (it.hasNext()) {
                Object extracted = it.next();
                Object decoded = shouldUrlDecodeHeader(configuration, name, extracted, StandardCharsets.UTF_8);
                LOG.trace("HTTP-header: {}", extracted);
                if (headerFilterStrategy != null
                        && !headerFilterStrategy.applyFilterToExternalHeaders(name, decoded, exchange)) {
                    NettyHttpHelper.appendHeader(headers, name, decoded);
                }
            }
        }

        // add uri parameters as headers to the Camel message;
        // when acting as a HTTP proxy we don't want to place query
        // parameters in Camel message headers as the query parameters
        // will be passed via NettyHttpConstants.HTTP_QUERY, otherwise we could have
        // both the NettyHttpConstants.HTTP_QUERY and the values from the message
        // headers, so we end up with two values for the same query
        // parameter
        if (!configuration.isHttpProxy() && request.uri().contains("?")) {
            String query = StringHelper.after(request.uri(), "?");
            Map<String, Object> uriParameters = URISupport.parseQuery(query, false, true);

            for (Map.Entry<String, Object> entry : uriParameters.entrySet()) {
                String name = entry.getKey();
                Object values = entry.getValue();
                Iterator<?> it = ObjectHelper.createIterator(values, ",", true);
                while (it.hasNext()) {
                    Object extracted = it.next();
                    Object decoded = shouldUrlDecodeHeader(configuration, name, extracted, StandardCharsets.UTF_8);
                    LOG.trace("URI-Parameter: {}", extracted);
                    if (headerFilterStrategy != null
                            && !headerFilterStrategy.applyFilterToExternalHeaders(name, decoded, exchange)) {
                        NettyHttpHelper.appendHeader(headers, name, decoded);
                    }
                }
            }
        }

        // if body is application/x-www-form-urlencoded then extract the body as query string and append as headers
        // if it is a bridgeEndpoint we need to skip this part of work
        // if we're proxying the body is a buffer that we do not want to consume directly
        if (request.method().name().equals("POST") && request.headers().get(NettyHttpConstants.CONTENT_TYPE) != null
                && request.headers().get(NettyHttpConstants.CONTENT_TYPE)
                        .startsWith(NettyHttpConstants.CONTENT_TYPE_WWW_FORM_URLENCODED)
                && !configuration.isBridgeEndpoint() && !configuration.isHttpProxy()
                && request instanceof FullHttpRequest fullHttpRequest) {

            // Push POST form params into the headers to retain compatibility with DefaultHttpBinding
            String body;
            ByteBuf buffer = fullHttpRequest.content().retain();
            try {
                body = buffer.toString(StandardCharsets.UTF_8);
            } finally {
                buffer.release();
            }
            if (org.apache.camel.util.ObjectHelper.isNotEmpty(body)) {
                for (String param : body.split("&")) {
                    if (param.isEmpty()) {
                        // an empty field, as in a=1&&b=2, has no name
                        continue;
                    }
                    // a field without = is a name with an empty value, as in the URL-encoded form parser
                    // of the WHATWG URL standard, which is what browsers and Vert.x do
                    int pos = param.indexOf('=');
                    String name = decodeFormField(configuration, "", pos < 0 ? param : param.substring(0, pos));
                    String value = pos < 0 ? "" : decodeFormField(configuration, name, param.substring(pos + 1));
                    if (headerFilterStrategy != null
                            && !headerFilterStrategy.applyFilterToExternalHeaders(name, value, exchange)) {
                        NettyHttpHelper.appendHeader(headers, name, value);
                    }
                }
            }
        }

    }

    /**
     * Converts a String body with the charset that the content type of the message declares, so the bytes match the
     * Content-Type header. Returns <tt>null</tt> when the body is not a String or no supported charset is declared, and
     * the body is then converted with the type converter (the charset of the exchange).
     */
    private static ByteBuf toByteBufWithContentTypeCharset(Message message, Object body) {
        if (body instanceof String str) {
            String charset = NettyHttpHelper.getCharsetFromContentType(MessageHelper.getContentType(message));
            if (charset != null) {
                try {
                    return NettyConverter.toByteBuffer(str.getBytes(Charset.forName(charset)));
                } catch (IllegalArgumentException e) {
                    // unsupported or illegal charset name: keep the conversion with the exchange charset
                    LOG.debug("Cannot use charset {} of the content type: {}", charset, e.getMessage());
                }
            }
        }
        return null;
    }

    private static String stripPath(NettyHttpConfiguration configuration, URI uri) {
        String path = uri.getRawPath();
        if (configuration.getPath() != null) {
            // need to match by lower case as we want to ignore case on context-path
            String matchPath = path.toLowerCase(Locale.US);
            String match = configuration.getPath() != null ? configuration.getPath().toLowerCase(Locale.US) : null;
            if (match != null && matchPath.startsWith(match)) {
                path = path.substring(configuration.getPath().length());
            }
        }
        return path;
    }

    /**
     * Copy camel header from exchange to headers map.
     *
     * @param headers  the map headers
     * @param exchange the exchange
     */
    protected void copyCamelHeaders(Map<String, Object> headers, Exchange exchange) {
        exchange.getIn().getHeaders().keySet()
                .stream()
                .filter(key -> StringHelper.startsWithIgnoreCase(key, "Camel"))
                .forEach(key -> headers.put(key, exchange.getIn().getHeaders().get(key)));

    }

    /**
     * Decodes a name or a value of a form field as a header with {@link #shouldUrlDecodeHeader}. A % that is not
     * followed by two hex digits, as in a text such as "50% off" sent as form data, is kept as it is, as in the
     * URL-encoded form parser of the WHATWG URL standard, instead of failing the request. The fallback is used for any
     * IllegalArgumentException from shouldUrlDecodeHeader, so a subclass that overrides it to reject a value by
     * throwing one gets the fallback decoding instead.
     */
    private String decodeFormField(NettyHttpConfiguration configuration, String headerName, String value) {
        try {
            return shouldUrlDecodeHeader(configuration, headerName, value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return HttpHelper.decodeFormComponent(value, StandardCharsets.UTF_8);
        }
    }

    /**
     * Decodes the header if needed to, or returns the header value as is.
     *
     * @param      configuration                the configuration
     * @param      headerName                   the header name
     * @param      value                        the current header value
     * @param      charset                      the charset to use for decoding
     * @deprecated                              use
     *                                          {@link #shouldUrlDecodeHeader(NettyHttpConfiguration, String, Object, Charset)}
     * @return                                  the decoded value (if decoded was needed) or a <tt>toString</tt>
     *                                          representation of the value.
     * @throws     UnsupportedEncodingException is thrown if error decoding.
     */
    @Deprecated(since = "4.4.0")
    protected String shouldUrlDecodeHeader(
            NettyHttpConfiguration configuration, String headerName, Object value, String charset)
            throws UnsupportedEncodingException {
        return shouldUrlDecodeHeader(configuration, headerName, value, Charset.forName(charset));
    }

    /**
     * Decodes the header if needed to, or returns the header value as is.
     *
     * @param  configuration the configuration
     * @param  headerName    the header name
     * @param  value         the current header value
     * @param  charset       the charset to use for decoding
     * @return               the decoded value (if decoded was needed) or a <tt>toString</tt> representation of the
     *                       value.
     */
    protected String shouldUrlDecodeHeader(
            NettyHttpConfiguration configuration, String headerName, Object value, Charset charset) {
        // do not decode Content-Type
        if (NettyHttpConstants.CONTENT_TYPE.equalsIgnoreCase(headerName)) {
            return value.toString();
        } else if (configuration.isUrlDecodeHeaders()) {
            return URLDecoder.decode(value.toString(), charset);
        } else {
            return value.toString();
        }
    }

    @Override
    public Message toCamelMessage(FullHttpResponse response, Exchange exchange, NettyHttpConfiguration configuration) {
        LOG.trace("toCamelMessage: {}", response);

        NettyHttpMessage answer = new NettyHttpMessage(exchange.getContext(), null, response);
        answer.setExchange(exchange);
        if (configuration.isMapHeaders()) {
            populateCamelHeaders(response, answer.getHeaders(), exchange, configuration);
        }

        if (configuration.isDisableStreamCache() || configuration.isHttpProxy()) {
            // keep the body as is, and use type converters
            answer.setBody(response.content());
            // turn off stream cache as we use the raw body as-is
            answer.getExchange().getExchangeExtension().setStreamCacheDisabled(true);
        } else {
            // stores as byte array as the netty ByteBuf will be freed when the producer is done, and then we can no longer access the message body
            response.retain();
            try {
                byte[] bytes = exchange.getContext().getTypeConverter().convertTo(byte[].class, exchange, response.content());
                answer.setBody(bytes);
            } finally {
                response.release();
            }
        }
        return answer;
    }

    @Override
    public Message toCamelMessage(InboundStreamHttpResponse response, Exchange exchange, NettyHttpConfiguration configuration) {
        LOG.trace("toCamelMessage: {}", response);

        NettyHttpMessage answer = new NettyHttpMessage(exchange.getContext(), null, null);
        answer.setExchange(exchange);
        if (configuration.isMapHeaders()) {
            populateCamelHeaders(response.getHttpResponse(), answer.getHeaders(), exchange, configuration);
        }

        answer.setBody(response.getInputStream());
        return answer;
    }

    @Override
    public void populateCamelHeaders(
            HttpResponse response, Map<String, Object> headers, Exchange exchange, NettyHttpConfiguration configuration) {
        LOG.trace("populateCamelHeaders: {}", response);

        copyCamelHeaders(headers, exchange);

        headers.put(NettyHttpConstants.HTTP_RESPONSE_CODE, response.status().code());
        headers.put(NettyHttpConstants.HTTP_RESPONSE_TEXT, response.status().reasonPhrase());

        for (String name : response.headers().names()) {
            // mapping the content-type
            if (name.equalsIgnoreCase("content-type")) {
                name = NettyHttpConstants.CONTENT_TYPE;
            }
            // add the headers one by one, and use the header filter strategy
            List<String> values = response.headers().getAll(name);
            Iterator<?> it = ObjectHelper.createIterator(values);
            while (it.hasNext()) {
                Object extracted = it.next();
                LOG.trace("HTTP-header: {}", extracted);
                if (headerFilterStrategy != null
                        && !headerFilterStrategy.applyFilterToExternalHeaders(name, extracted, exchange)) {
                    NettyHttpHelper.appendHeader(headers, name, extracted);
                }
            }
        }
    }

    @Override
    public HttpResponse toNettyResponse(Message message, NettyHttpConfiguration configuration) throws Exception {
        LOG.trace("toNettyResponse: {}", message);

        if (message instanceof NettyHttpMessage nettyHttpMessage) {
            final FullHttpResponse response = nettyHttpMessage.getHttpResponse();

            if (response != null && nettyHttpMessage.getBody() == null) {
                return response.retain();
            }
        }

        // the message body may already be a Netty HTTP response
        if (message.getBody() instanceof HttpResponse httpResponse) {
            return httpResponse;
        }

        Object body = message.getBody();
        Exception cause = message.getExchange().getException();
        // support bodies as native Netty
        ByteBuf buffer;

        int code = determineResponseCode(message.getExchange(), body);
        LOG.trace("HTTP Status Code: {}", code);

        // if there was an exception then use that as body
        if (cause != null && !configuration.isMuteException()) {
            if (configuration.isTransferException()) {
                // we failed due an exception, and transfer it as java serialized object
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                ObjectOutputStream oos = new ObjectOutputStream(bos);
                oos.writeObject(cause);
                oos.flush();
                IOHelper.close(oos, bos);

                // the body should be the serialized java object of the exception
                body = NettyConverter.toByteBuffer(bos.toByteArray());
                // force content type to be serialized java object
                message.setHeader(NettyHttpConstants.CONTENT_TYPE, NettyHttpConstants.CONTENT_TYPE_JAVA_SERIALIZED_OBJECT);
            } else {
                // we failed due an exception so print it as plain text
                final String stackTrace = ExceptionHelper.stackTraceToString(cause);

                // the body should then be the stacktrace
                body = NettyConverter.toByteBuffer(stackTrace.getBytes());
                // force content type to be text/plain as that is what the stacktrace is
                message.setHeader(NettyHttpConstants.CONTENT_TYPE, "text/plain");
            }

            // and mark the exception as failure handled, as we handled it by returning it as the response
            ExchangeHelper.setFailureHandled(message.getExchange());
        } else if (cause != null && configuration.isMuteException()) {
            // empty body
            body = NettyConverter.toByteBuffer("".getBytes());
            // force content type to be text/plain
            message.setHeader(NettyHttpConstants.CONTENT_TYPE, "text/plain");

            // and mark the exception as failure handled, as we handled it by actively muting it
            ExchangeHelper.setFailureHandled(message.getExchange());
        }

        HttpResponse response = null;
        // the request body (with disableStreamCache) when the reply sends it back
        ByteBuf requestBody = null;

        if (body instanceof InputStream inputStream && configuration.isDisableStreamCache()) {
            response = new OutboundStreamHttpResponse(
                    inputStream, new DefaultHttpResponse(
                            HttpVersion.HTTP_1_1, HttpResponseStatus.valueOf(code),
                            DefaultHttpHeadersFactory.headersFactory().withValidation(true)));
            response.headers().set(TRANSFER_ENCODING, CHUNKED);
        }

        if (response == null) {
            if (body instanceof ByteBuf byteBuf) {
                if (isRequestBody(message, byteBuf)) {
                    // the request body is released when the exchange is done, and writing the response releases it
                    // too, so the reply writes a duplicate that gets a reference of its own once the response is built
                    requestBody = byteBuf;
                    buffer = byteBuf.duplicate();
                } else {
                    buffer = byteBuf;
                }
            } else {
                // a String body is written in the charset of the content type
                buffer = toByteBufWithContentTypeCharset(message, body);
                if (buffer == null) {
                    // try to convert to buffer first
                    buffer = message.getBody(ByteBuf.class);
                }
                if (buffer == null) {
                    // fallback to byte array as last resort
                    byte[] data = message.getBody(byte[].class);
                    if (data != null) {
                        buffer = NettyConverter.toByteBuffer(data);
                    } else {
                        // and if byte array fails then try String
                        String str;
                        if (body != null) {
                            str = message.getMandatoryBody(String.class);
                        } else {
                            str = "";
                        }
                        buffer = NettyConverter.toByteBuffer(str.getBytes());
                    }
                }
            }

            if (buffer != null) {
                response = new DefaultFullHttpResponse(
                        HttpVersion.HTTP_1_1, HttpResponseStatus.valueOf(code), buffer,
                        DefaultHttpHeadersFactory.headersFactory().withValidation(true),
                        DefaultHttpHeadersFactory.trailersFactory().withValidation(true));
                // We just need to reset the readerIndex this time
                if (buffer.readerIndex() == buffer.writerIndex()) {
                    buffer.setIndex(0, buffer.writerIndex());
                }
                // TODO How to enable the chunk transport
                int len = buffer.readableBytes();
                // set content-length
                response.headers().set(HttpHeaderNames.CONTENT_LENGTH.toString(), len);
                LOG.trace("Content-Length: {}", len);
            } else {
                response = new DefaultFullHttpResponse(
                        HttpVersion.HTTP_1_1, HttpResponseStatus.valueOf(code), Unpooled.buffer(0),
                        DefaultHttpHeadersFactory.headersFactory().withValidation(false),
                        DefaultHttpHeadersFactory.trailersFactory().withValidation(false));
            }
        }

        TypeConverter tc = message.getExchange().getContext().getTypeConverter();

        // append headers
        // must use entrySet to ensure case of keys is preserved
        for (Map.Entry<String, Object> entry : message.getHeaders().entrySet()) {
            String key = entry.getKey();
            if (!HttpHelper.isValidHeaderName(key)) {
                // a message header can have any name, for example a form field mapped to a header,
                // but it cannot be sent as an HTTP header, and the route has already run
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Skipping header {} in the response, as its name is not a valid HTTP header name",
                            HttpHelper.sanitizeLog(key));
                }
                continue;
            }
            Object value = entry.getValue();
            // use an iterator as there can be multiple values. (must not use a delimiter)
            final Iterator<?> it = ObjectHelper.createIterator(value, null, true);
            while (it.hasNext()) {
                String headerValue = tc.convertTo(String.class, it.next());
                if (headerValue != null && headerFilterStrategy != null
                        && !headerFilterStrategy.applyFilterToCamelHeaders(key, headerValue, message.getExchange())) {
                    LOG.trace("HTTP-Header: {}={}", key, headerValue);
                    response.headers().add(key, headerValue);
                }
            }
        }

        // set the content type in the response.
        String contentType = MessageHelper.getContentType(message);
        if (contentType != null) {
            // set content-type
            LOG.trace("Content-Type: {}", contentType);
            response.headers().set(HttpHeaderNames.CONTENT_TYPE.toString(), contentType);
        }

        // configure connection to accordingly to keep alive configuration
        // favor using the header from the message
        String connection = message.getHeader(NettyHttpConstants.CONNECTION, String.class);
        // Read the connection header from the exchange property
        if (connection == null) {
            connection = message.getExchange().getProperty(NettyHttpConstants.CONNECTION, String.class);
        }
        if (connection == null) {
            // fallback and use the keep alive from the configuration
            if (configuration.isKeepAlive()) {
                connection = HttpHeaderValues.KEEP_ALIVE.toString();
            } else {
                connection = HttpHeaderValues.CLOSE.toString();
            }
        }
        response.headers().set(NettyHttpConstants.CONNECTION, connection);
        // Just make sure we close the channel when the connection value is close
        if (connection.equalsIgnoreCase(HttpHeaderValues.CLOSE.toString())) {
            message.setHeader(NettyHttpConstants.NETTY_CLOSE_CHANNEL_WHEN_COMPLETE, true);
        }
        LOG.trace("Connection: {}", connection);

        if (requestBody != null) {
            // taken last, so a response that fails to build (such as a header Netty rejects) keeps no reference
            requestBody.retain();
        }
        return response;
    }

    /**
     * Whether the buffer is the body of the HTTP request of the exchange.
     */
    private static boolean isRequestBody(Message message, ByteBuf buffer) {
        return message.getExchange().getIn() instanceof NettyHttpMessage in && in.getHttpRequest() != null
                && in.getHttpRequest().content() == buffer;
    }

    @Override
    public HttpRequest toNettyRequest(Message message, String fullUri, NettyHttpConfiguration configuration) throws Exception {
        LOG.trace("toNettyRequest: {}", message);

        Object body = message.getBody();
        // the message body may already be a Netty HTTP response
        if (body instanceof HttpRequest) {
            return (HttpRequest) message.getBody();
        }

        String uriForRequest = fullUri;
        if (configuration.isUseRelativePath()) {
            final URI uri = new URI(uriForRequest);
            final String rawPath = uri.getRawPath();
            if (rawPath != null) {
                uriForRequest = rawPath;
            }
            final String rawQuery = uri.getRawQuery();
            if (rawQuery != null) {
                uriForRequest += "?" + rawQuery;
            }
        }

        final String headerProtocolVersion = message.getHeader(NettyHttpConstants.HTTP_PROTOCOL_VERSION, String.class);
        final HttpVersion protocol;
        if (headerProtocolVersion == null) {
            protocol = HttpVersion.HTTP_1_1;
        } else {
            protocol = HttpVersion.valueOf(headerProtocolVersion);
        }

        final String headerMethod = message.getHeader(NettyHttpConstants.HTTP_METHOD, String.class);

        final HttpMethod httpMethod;
        if (headerMethod == null) {
            httpMethod = HttpMethod.GET;
        } else {
            httpMethod = HttpMethod.valueOf(headerMethod);
        }

        HttpRequest request = null;
        if (message instanceof NettyHttpMessage nettyHttpMessage) {
            // if the request is already given we should set the values
            // from message headers and pass on the same request
            final FullHttpRequest givenRequest = nettyHttpMessage.getHttpRequest();
            // we need to make sure that the givenRequest is the original
            // request received by the proxy, only when the body wasn't
            // modified by a processor on route
            if (givenRequest != null && givenRequest.content() == body) {
                request = givenRequest
                        .setProtocolVersion(protocol)
                        .setMethod(httpMethod)
                        .setUri(uriForRequest);
            }
        }

        if (request == null && body instanceof InputStream inputStream && configuration.isDisableStreamCache()) {
            request = new OutboundStreamHttpRequest(
                    inputStream, new DefaultHttpRequest(protocol, httpMethod, uriForRequest));
            request.headers().set(TRANSFER_ENCODING, CHUNKED);
        }

        if (request == null) {
            request = new DefaultFullHttpRequest(protocol, httpMethod, uriForRequest);

            if (body != null) {
                // support bodies as native Netty
                ByteBuf buffer;
                if (body instanceof ByteBuf byteBuf) {
                    buffer = byteBuf;
                } else {
                    // a String body is written in the charset of the content type
                    buffer = toByteBufWithContentTypeCharset(message, body);
                    if (buffer == null) {
                        // try to convert to buffer first
                        buffer = message.getBody(ByteBuf.class);
                    }
                    if (buffer == null) {
                        // fallback to byte array as last resort
                        byte[] data = message.getMandatoryBody(byte[].class);

                        if (data.length > 0) {
                            buffer = NettyConverter.toByteBuffer(data);
                        }
                    }
                }

                if (buffer != null) {
                    if (buffer.readableBytes() > 0) {
                        request = ((DefaultFullHttpRequest) request).replace(buffer);
                        int len = buffer.readableBytes();
                        // set content-length
                        request.headers().set(HttpHeaderNames.CONTENT_LENGTH.toString(), len);
                        LOG.trace("Content-Length: {}", len);
                    } else {
                        buffer.release();
                    }
                }
            }
        }

        // update HTTP method accordingly as we know if we have a body or not
        HttpMethod method = NettyHttpHelper.createMethod(message, body != null);
        request.setMethod(method);

        TypeConverter tc = message.getExchange().getContext().getTypeConverter();

        // if we bridge endpoint then we need to skip matching headers with the HTTP_QUERY to avoid sending
        // duplicated headers to the receiver, so use this skipRequestHeaders as the list of headers to skip
        Map<String, Object> skipRequestHeaders = null;
        if (configuration.isBridgeEndpoint()) {
            String queryString = message.getHeader(NettyHttpConstants.HTTP_QUERY, String.class);
            if (queryString != null) {
                skipRequestHeaders = URISupport.parseQuery(queryString, false, true);
            }
            // Need to remove the Host key as it should be not used
            message.getHeaders().remove("host");
        }

        // append headers
        // must use entrySet to ensure case of keys is preserved
        for (Map.Entry<String, Object> entry : message.getHeaders().entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            // we should not add headers for the parameters in the uri if we bridge the endpoint
            // as then we would duplicate headers on both the endpoint uri, and in HTTP headers as well
            if (skipRequestHeaders != null && skipRequestHeaders.containsKey(key)) {
                continue;
            }
            if (!HttpHelper.isValidHeaderName(key)) {
                // a message header can have any name, for example a form field mapped to a header by a consumer,
                // but it cannot be sent as an HTTP header
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Skipping header {} in the request, as its name is not a valid HTTP header name",
                            HttpHelper.sanitizeLog(key));
                }
                continue;
            }

            // use an iterator as there can be multiple values. (must not use a delimiter)
            final Iterator<?> it = ObjectHelper.createIterator(value, null, true);
            while (it.hasNext()) {
                String headerValue = tc.convertTo(String.class, it.next());

                if (headerValue != null && headerFilterStrategy != null
                        && !headerFilterStrategy.applyFilterToCamelHeaders(key, headerValue, message.getExchange())) {
                    LOG.trace("HTTP-Header: {}={}", key, headerValue);
                    request.headers().add(key, headerValue);
                }
            }
        }

        // set the content type in the response.
        String contentType = MessageHelper.getContentType(message);
        if (contentType != null) {
            // set content-type
            request.headers().set(HttpHeaderNames.CONTENT_TYPE.toString(), contentType);
            LOG.trace("Content-Type: {}", contentType);
        }

        // must include HOST header as required by HTTP 1.1
        // use URI as its faster than URL (no DNS lookup)
        URI u = new URI(fullUri);
        int port = u.getPort();
        String hostHeader = u.getHost() + (port == 80 || port == -1 ? "" : ":" + u.getPort());
        request.headers().set(HttpHeaderNames.HOST.toString(), hostHeader);
        LOG.trace("Host: {}", hostHeader);

        // configure connection to accordingly to keep alive configuration
        // favor using the header from the message
        String connection = message.getHeader(NettyHttpConstants.CONNECTION, String.class);
        if (connection == null) {
            // fallback and use the keep alive from the configuration
            if (configuration.isKeepAlive()) {
                connection = HttpHeaderValues.KEEP_ALIVE.toString();
            } else {
                connection = HttpHeaderValues.CLOSE.toString();
            }
        }

        request.headers().set(NettyHttpConstants.CONNECTION, connection);
        LOG.trace("Connection: {}", connection);

        return request;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }
}
