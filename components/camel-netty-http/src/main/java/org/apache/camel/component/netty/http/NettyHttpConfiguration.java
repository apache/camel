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

import java.util.ArrayList;
import java.util.Objects;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.netty.NettyConfiguration;
import org.apache.camel.component.netty.NettyServerBootstrapConfiguration;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Extended configuration for using HTTP with Netty.
 */
@UriParams
@Configurer
public class NettyHttpConfiguration extends NettyConfiguration {

    @UriPath(enums = "http,https,proxy",
             description = "The protocol to use: http, https (which turns on the ssl option), or proxy for a consumer that"
                           + " acts as an HTTP proxy server (consumer only).")
    @Metadata(required = true)
    private String protocol;
    @UriPath(description = "The local hostname such as localhost, or 0.0.0.0 when being a consumer. The remote HTTP "
                           + "server hostname when using producer.")
    @Metadata(required = true)
    private String host;
    @UriPath(name = "port",
             description = "The port number. If not set, 80 is used for http, 443 for https and 3128 for proxy.")
    private int dummy;
    @UriPath(description = "The context path of the endpoint, such as /foo. The consumer receives the requests to this"
                           + " path, and the producer sends its requests to it.")
    private String path;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer URL decodes the values it maps to message headers, such as %20 to a"
                            + " space: the values of the HTTP headers and query parameters, and the names and values of"
                            + " the fields of a form POST. The Content-Type header is not decoded. A custom"
                            + " nettyHttpBinding must apply this option itself.")
    private boolean urlDecodeHeaders;
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether to map the HTTP headers to message headers: those of the request on the consumer,"
                            + " with its query parameters and form fields, and those of the response on the producer."
                            + " When disabled, the Camel headers such as CamelHttpMethod and CamelHttpResponseCode are"
                            + " not set either, and the Netty HttpRequest or HttpResponse is available from the"
                            + " NettyHttpMessage with getHttpRequest() or getHttpResponse().")
    private boolean mapHeaders = true;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer compresses the response body with the Netty HttpContentCompressor, in"
                            + " an encoding that the client accepts in its Accept-Encoding header: gzip, deflate or"
                            + " snappy, or brotli and zstd when their libraries are on the classpath.")
    private boolean compression;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the producer throws a NettyHttpOperationFailedException when the status code of the"
                            + " response is not in okStatusCodeRange. Set to false to get every response as the message,"
                            + " whatever its status code.")
    private boolean throwExceptionOnFailure = true;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "If enabled and an exchange failed processing on the consumer side, the exception is sent back"
                            + " serialized in the response, with the content type application/x-java-serialized-object"
                            + " (only when muteException is false). On the producer side, such a response is deserialized"
                            + " and the exception is thrown as is, instead of the NettyHttpOperationFailedException. The"
                            + " exception must be serializable. This is turned off by default. If you enable it, be aware"
                            + " that Java deserializes the data of the response, which can be a potential security risk.")
    private boolean transferException;
    @UriParam(label = "advanced,security",
              description = "Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied when deserializing "
                            + "Java objects from HTTP responses with Content-Type "
                            + "application/x-java-serialized-object. This is used when transferException is enabled "
                            + "and the remote side returns a serialized exception. When not set, the filter "
                            + "configured via the JVM system property jdk.serialFilter is used when present; "
                            + "otherwise a conservative default filter denying java.net. and otherwise allowing "
                            + "java., javax. and org.apache.camel. packages is applied.")
    private String deserializationFilter;
    @UriParam(label = "consumer",
              description = "Whether or not Camel should try to find a target consumer by matching the URI prefix "
                            + "if no exact match is found.")
    private boolean matchOnUriPrefix;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether Netty HTTP server should log a WARN if the HTTP request cannot be decoded, or cannot be "
                            + "turned into a message, and a HTTP Status 400 (bad request) is returned.")
    private boolean logWarnOnBadRequest = true;
    @UriParam(description = "Whether the endpoint is used as a bridge between HTTP endpoints, such as in a proxy route."
                            + " The producer then does not send the Host header, nor the message headers that repeat the"
                            + " query parameters of the CamelHttpQuery header. The consumer does not map the fields of a"
                            + " form POST to headers, and sets the exchange properties that tell a later camel-http producer"
                            + " to skip the gzip and form encoding of the body. Set throwExceptionOnFailure to false as well,"
                            + " to send back every response as it is.")
    private boolean bridgeEndpoint;
    @UriParam(label = "advanced",
              description = "Whether to keep the body as the raw Netty ByteBuf (or as an InputStream for a chunked"
                            + " message), instead of reading it into a stream cache (consumer) or a byte array (producer)."
                            + " The raw body can be read only once, and it is released when the exchange is done. When"
                            + " enabled, an InputStream body is also sent as a chunked request (producer) or reply"
                            + " (consumer).")
    private boolean disableStreamCache;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to answer with HTTP status code 503 (Service Unavailable) while the consumer is"
                            + " suspended. If false, the consumer is removed from the server while it is suspended, and"
                            + " the server stops listening on the port when no other consumer uses it.")
    private boolean send503whenSuspended = true;
    @UriParam(label = "advanced", defaultValue = "" + 1024 * 1024,
              description = "The maximum length in bytes of the content of a received HTTP message, whether it is sent"
                            + " in one piece or in chunks, which the Netty HttpObjectAggregator collects into one message."
                            + " Applies to the requests of the consumer and the responses of the producer.")
    private int chunkedMaxContentLength = 1024 * 1024;
    @UriParam(label = "advanced", defaultValue = "8192",
              description = "The maximum length of all headers. If the sum of the length of each header exceeds "
                            + "this value, a io.netty.handler.codec.TooLongFrameException will be raised. Applies to "
                            + "the requests that the consumer receives and to the responses that the producer "
                            + "receives. A consumer that uses a shared server applies the limits of the shared server "
                            + "instead.")
    private int maxHeaderSize = 8192;
    @UriParam(label = "advanced", defaultValue = "4096",
              description = "The maximum length of the initial line (e.g. GET / HTTP/1.0 or HTTP/1.0 200 OK) If the "
                            + "length of the initial line exceeds this value, a TooLongFrameException will be raised. "
                            + "Applies to the requests that the consumer receives and to the responses that the "
                            + "producer receives. A consumer that uses a shared server applies the limits of the "
                            + "shared server instead. See io.netty.handler.codec.http.HttpObjectDecoder")
    private int maxInitialLineLength = 4096;
    @UriParam(label = "advanced", defaultValue = "8192",
              description = "The maximum length of the content or each chunk. If the content length (or the length "
                            + "of each chunk) exceeds this value, the content or chunk will be split into multiple "
                            + "io.netty.handler.codec.http.HttpContents whose length is maxChunkSize at maximum. "
                            + "Applies to the requests that the consumer receives and to the responses that the "
                            + "producer receives. A consumer that uses a shared server applies the limits of the "
                            + "shared server instead. See io.netty.handler.codec.http.HttpObjectDecoder")
    private int maxChunkSize = 8192;
    @UriParam(label = "producer,advanced", defaultValue = "200-299",
              description = "The status codes which are considered a success response. The values are inclusive. "
                            + "Multiple ranges can be defined, separated by comma, e.g. 200-204,209,301-304. Each "
                            + "range must be a single number or from-to with the dash included. The default range is "
                            + "200-299")
    private String okStatusCodeRange = "200-299";
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer sends the request target as the path and query only, such as"
                            + " /foo?a=b, instead of the absolute URL.")
    private boolean useRelativePath = true;
    @UriParam(defaultValue = "false", label = "producer,advanced",
              description = "Whether the producer processes the exchange synchronously: the calling thread waits for the"
                            + " response, instead of the routing continuing asynchronously when the response arrives.")
    private boolean synchronous;

    public NettyHttpConfiguration() {
        // we need sync=true as http is request/reply by nature
        setSync(true);
        setReuseAddress(true);
        setServerInitializerFactory(new HttpServerInitializerFactory());
        setClientInitializerFactory(new HttpClientInitializerFactory());
    }

    @Override
    public NettyHttpConfiguration copy() {
        try {
            // clone as NettyHttpConfiguration
            NettyHttpConfiguration answer = (NettyHttpConfiguration) clone();
            // make sure the lists is copied in its own instance
            answer.setEncodersAsList(new ArrayList<>(getEncodersAsList()));
            answer.setDecodersAsList(new ArrayList<>(getDecodersAsList()));
            return answer;
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    /**
     * Checks if the other configuration is compatible with this, as the consumers bound on the same port share the same
     * Netty HTTP pipeline, which is created from the options of the first consumer. Besides the options of
     * {@link NettyServerBootstrapConfiguration}, the options of the HTTP pipeline must be identical.
     */
    @Override
    public boolean compatible(NettyServerBootstrapConfiguration other) {
        if (!super.compatible(other)) {
            return false;
        }
        if (other instanceof NettyHttpConfiguration http) {
            return compression == http.compression
                    && maxHeaderSize == http.maxHeaderSize
                    && maxInitialLineLength == http.maxInitialLineLength
                    && maxChunkSize == http.maxChunkSize
                    && chunkedMaxContentLength == http.chunkedMaxContentLength
                    && disableStreamCache == http.disableStreamCache
                    && sameCodecs(http);
        }
        return true;
    }

    private boolean sameCodecs(NettyHttpConfiguration other) {
        if (isDefaultStringCodec() && other.isDefaultStringCodec()) {
            // each endpoint creates its own instances of the default codec
            return true;
        }
        return isDefaultStringCodec() == other.isDefaultStringCodec()
                && Objects.equals(getDecodersAsList(), other.getDecodersAsList())
                && Objects.equals(getEncodersAsList(), other.getEncodersAsList());
    }

    @Override
    public String toStringBootstrapConfiguration() {
        return super.toStringBootstrapConfiguration()
               + ", NettyHttpConfiguration{"
               + "compression=" + compression
               + ", maxHeaderSize=" + maxHeaderSize
               + ", maxInitialLineLength=" + maxInitialLineLength
               + ", maxChunkSize=" + maxChunkSize
               + ", chunkedMaxContentLength=" + chunkedMaxContentLength
               + ", disableStreamCache=" + disableStreamCache
               + ", decoders=" + (isDefaultStringCodec() ? "default" : getDecodersAsList())
               + ", encoders=" + (isDefaultStringCodec() ? "default" : getEncodersAsList())
               + '}';
    }

    @Override
    public String getProtocol() {
        return protocol;
    }

    /**
     * The protocol to use: http, https (which turns on the ssl option), or proxy for a consumer that acts as an HTTP
     * proxy server (consumer only).
     */
    @Override
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    @Override
    public String getHost() {
        // override to setup better documentation for netty-http
        return super.getHost();
    }

    /**
     * The local hostname such as localhost, or 0.0.0.0 when being a consumer. The remote HTTP server hostname when
     * using producer.
     */
    @Override
    public void setHost(String host) {
        // override to setup better documentation for netty-http
        super.setHost(host);
    }

    @Override
    public int getPort() {
        // override to setup better documentation for netty-http
        return super.getPort();
    }

    @Override
    public void setPort(int port) {
        // override to setup better documentation for netty-http
        super.setPort(port);
    }

    public boolean isCompression() {
        return compression;
    }

    /**
     * Whether the consumer compresses the response body with the Netty HttpContentCompressor, in an encoding that the
     * client accepts in its Accept-Encoding header: gzip, deflate or snappy, or brotli and zstd when their libraries
     * are on the classpath.
     */
    public void setCompression(boolean compression) {
        this.compression = compression;
    }

    public boolean isThrowExceptionOnFailure() {
        return throwExceptionOnFailure;
    }

    /**
     * Whether the producer throws a NettyHttpOperationFailedException when the status code of the response is not in
     * okStatusCodeRange. Set to false to get every response as the message, whatever its status code.
     */
    public void setThrowExceptionOnFailure(boolean throwExceptionOnFailure) {
        this.throwExceptionOnFailure = throwExceptionOnFailure;
    }

    public boolean isTransferException() {
        return transferException;
    }

    /**
     * If enabled and an exchange failed processing on the consumer side, the exception is sent back serialized in the
     * response, with the content type application/x-java-serialized-object (only when muteException is false). On the
     * producer side, such a response is deserialized and the exception is thrown as is, instead of the
     * NettyHttpOperationFailedException. The exception must be serializable. This is turned off by default. If you
     * enable it, be aware that Java deserializes the data of the response, which can be a potential security risk.
     */
    public void setTransferException(boolean transferException) {
        this.transferException = transferException;
    }

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    /**
     * Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied when deserializing Java objects from HTTP
     * responses with Content-Type application/x-java-serialized-object. This is used when transferException is enabled
     * and the remote side returns a serialized exception. When not set, the filter configured via the JVM system
     * property jdk.serialFilter is used when present; otherwise a conservative default filter denying java.net. and
     * otherwise allowing java., javax. and org.apache.camel. packages is applied.
     */
    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
    }

    public boolean isUrlDecodeHeaders() {
        return urlDecodeHeaders;
    }

    /**
     * Whether the consumer URL decodes the values it maps to message headers, such as %20 to a space: the values of the
     * HTTP headers and query parameters, and the names and values of the fields of a form POST. The Content-Type header
     * is not decoded. A custom nettyHttpBinding must apply this option itself.
     */
    public void setUrlDecodeHeaders(boolean urlDecodeHeaders) {
        this.urlDecodeHeaders = urlDecodeHeaders;
    }

    public boolean isMapHeaders() {
        return mapHeaders;
    }

    /**
     * Whether to map the HTTP headers to message headers: those of the request on the consumer, with its query
     * parameters and form fields, and those of the response on the producer. When disabled, the Camel headers such as
     * CamelHttpMethod and CamelHttpResponseCode are not set either, and the Netty HttpRequest or HttpResponse is
     * available from the NettyHttpMessage with getHttpRequest() or getHttpResponse().
     */
    public void setMapHeaders(boolean mapHeaders) {
        this.mapHeaders = mapHeaders;
    }

    public boolean isMatchOnUriPrefix() {
        return matchOnUriPrefix;
    }

    /**
     * Whether or not Camel should try to find a target consumer by matching the URI prefix if no exact match is found.
     */
    public void setMatchOnUriPrefix(boolean matchOnUriPrefix) {
        this.matchOnUriPrefix = matchOnUriPrefix;
    }

    public boolean isLogWarnOnBadRequest() {
        return logWarnOnBadRequest;
    }

    /**
     * Whether Netty HTTP server should log a WARN if the HTTP request cannot be decoded, or cannot be turned into a
     * message, and a HTTP Status 400 (bad request) is returned.
     */
    public void setLogWarnOnBadRequest(boolean logWarnOnBadRequest) {
        this.logWarnOnBadRequest = logWarnOnBadRequest;
    }

    public boolean isBridgeEndpoint() {
        return bridgeEndpoint;
    }

    /**
     * Whether the endpoint is used as a bridge between HTTP endpoints, such as in a proxy route. The producer then does
     * not send the Host header, nor the message headers that repeat the query parameters of the CamelHttpQuery header.
     * The consumer does not map the fields of a form POST to headers, and sets the exchange properties that tell a
     * later camel-http producer to skip the gzip and form encoding of the body. Set throwExceptionOnFailure to false as
     * well, to send back every response as it is.
     */
    public void setBridgeEndpoint(boolean bridgeEndpoint) {
        this.bridgeEndpoint = bridgeEndpoint;
    }

    public String getPath() {
        return path;
    }

    /**
     * The context path of the endpoint, such as /foo. The consumer receives the requests to this path, and the producer
     * sends its requests to it.
     */
    public void setPath(String path) {
        this.path = path;
    }

    public boolean isDisableStreamCache() {
        return disableStreamCache;
    }

    /**
     * Whether to keep the body as the raw Netty ByteBuf (or as an InputStream for a chunked message), instead of
     * reading it into a stream cache (consumer) or a byte array (producer). The raw body can be read only once, and it
     * is released when the exchange is done. When enabled, an InputStream body is also sent as a chunked request
     * (producer) or reply (consumer).
     */
    public void setDisableStreamCache(boolean disableStreamCache) {
        this.disableStreamCache = disableStreamCache;
    }

    public boolean isSend503whenSuspended() {
        return send503whenSuspended;
    }

    /**
     * Whether to answer with HTTP status code 503 (Service Unavailable) while the consumer is suspended. If false, the
     * consumer is removed from the server while it is suspended, and the server stops listening on the port when no
     * other consumer uses it.
     */
    public void setSend503whenSuspended(boolean send503whenSuspended) {
        this.send503whenSuspended = send503whenSuspended;
    }

    public int getChunkedMaxContentLength() {
        return chunkedMaxContentLength;
    }

    /**
     * The maximum length in bytes of the content of a received HTTP message, whether it is sent in one piece or in
     * chunks, which the Netty HttpObjectAggregator collects into one message. Applies to the requests of the consumer
     * and the responses of the producer.
     */
    public void setChunkedMaxContentLength(int chunkedMaxContentLength) {
        this.chunkedMaxContentLength = chunkedMaxContentLength;
    }

    public int getMaxHeaderSize() {
        return maxHeaderSize;
    }

    /**
     * The maximum length of the initial line (e.g. GET / HTTP/1.0 or HTTP/1.0 200 OK) If the length of the initial line
     * exceeds this value, a TooLongFrameException will be raised. Applies to the requests that the consumer receives
     * and to the responses that the producer receives. A consumer that uses a shared server applies the limits of the
     * shared server instead. See io.netty.handler.codec.http.HttpObjectDecoder
     */
    public void setMaxInitialLineLength(int maxInitialLineLength) {
        this.maxInitialLineLength = maxInitialLineLength;
    }

    public int getMaxInitialLineLength() {
        return maxInitialLineLength;
    }

    /**
     * The maximum length of the content or each chunk. If the content length (or the length of each chunk) exceeds this
     * value, the content or chunk will be split into multiple io.netty.handler.codec.http.HttpContents whose length is
     * maxChunkSize at maximum. Applies to the requests that the consumer receives and to the responses that the
     * producer receives. A consumer that uses a shared server applies the limits of the shared server instead. See
     * io.netty.handler.codec.http.HttpObjectDecoder
     */
    public void setMaxChunkSize(int maxChunkSize) {
        this.maxChunkSize = maxChunkSize;
    }

    public int getMaxChunkSize() {
        return maxChunkSize;
    }

    /**
     * The maximum length of all headers. If the sum of the length of each header exceeds this value, a
     * io.netty.handler.codec.TooLongFrameException will be raised. Applies to the requests that the consumer receives
     * and to the responses that the producer receives. A consumer that uses a shared server applies the limits of the
     * shared server instead.
     */
    public void setMaxHeaderSize(int maxHeaderSize) {
        this.maxHeaderSize = maxHeaderSize;
    }

    public String getOkStatusCodeRange() {
        return okStatusCodeRange;
    }

    /**
     * The status codes which are considered a success response. The values are inclusive. Multiple ranges can be
     * defined, separated by comma, e.g. 200-204,209,301-304. Each range must be a single number or from-to with the
     * dash included. The default range is 200-299
     */
    public void setOkStatusCodeRange(String okStatusCodeRange) {
        this.okStatusCodeRange = okStatusCodeRange;
    }

    /**
     * Whether the producer sends the request target as the path and query only, such as /foo?a=b, instead of the
     * absolute URL.
     */
    public void setUseRelativePath(boolean useRelativePath) {
        this.useRelativePath = useRelativePath;
    }

    public boolean isUseRelativePath() {
        return this.useRelativePath;
    }

    public boolean isHttpProxy() {
        return "proxy".equals(super.protocol);
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the producer processes the exchange synchronously: the calling thread waits for the response, instead of
     * the routing continuing asynchronously when the response arrives.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }
}
