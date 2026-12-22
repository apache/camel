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
package org.apache.camel.component.http;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serializable;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.stream.Stream;

import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.LineNumberAware;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.TypeConverter;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.http.helper.HttpMethodHelper;
import org.apache.camel.http.base.HttpOperationFailedException;
import org.apache.camel.http.base.HttpProtocolHeaderFilterStrategy;
import org.apache.camel.http.base.cookie.CookieHandler;
import org.apache.camel.http.common.HttpHelper;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.GZIPHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.OAuthHelper;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.support.builder.OutputStreamBuilder;
import org.apache.camel.support.http.HttpUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.MimeTypeHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;
import org.apache.hc.client5.http.classic.HttpClient;
import org.apache.hc.client5.http.classic.methods.HttpUriRequest;
import org.apache.hc.client5.http.cookie.CookieStore;
import org.apache.hc.client5.http.entity.mime.MultipartEntityBuilder;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.client5.http.utils.URIUtils;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HeaderElements;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpVersion;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.FileEntity;
import org.apache.hc.core5.http.io.entity.InputStreamEntity;
import org.apache.hc.core5.http.io.entity.NullEntity;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.http.protocol.HttpCoreContext;
import org.apache.hc.core5.net.WWWFormCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.util.ObjectHelper.isNotEmpty;

public class HttpProducer extends DefaultProducer implements LineNumberAware {

    private static final Logger LOG = LoggerFactory.getLogger(HttpProducer.class);
    private static final CookieStore NOOP_COOKIE_STORE = new NoopCookieStore();

    private static final Integer OK_RESPONSE_CODE = 200;

    private HttpClient httpClient;
    private final HttpContext httpContext;
    private final boolean throwException;
    private final boolean transferException;
    private final HeaderFilterStrategy httpProtocolHeaderFilterStrategy = new HttpProtocolHeaderFilterStrategy();
    private int minOkRange;
    private int maxOkRange;
    private String defaultUrl;
    private URI defaultUri;
    private HttpHost defaultHttpHost;

    public HttpProducer(HttpEndpoint endpoint) {
        super(endpoint);
        this.httpContext = endpoint.getHttpContext();
        this.throwException = endpoint.isThrowExceptionOnFailure();
        this.transferException = endpoint.isTransferException();
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        this.httpClient = getEndpoint().getHttpClient();

        String range = getEndpoint().getOkStatusCodeRange();
        parseStatusRange(range);

        // optimize and build default url when there are no override headers
        String url = getEndpoint().getHttpUri().toASCIIString();
        url = UnsafeUriCharactersEncoder.encodeHttpURI(url);
        URI uri = new URI(url);
        String queryString = getEndpoint().getHttpUri().getRawQuery();
        if (queryString == null) {
            queryString = uri.getRawQuery();
        }
        if (queryString != null) {
            queryString = UnsafeUriCharactersEncoder.encodeHttpURI(queryString);
            uri = URISupport.createURIWithQuery(uri, queryString);
        }
        defaultUri = uri;
        defaultUrl = uri.toASCIIString();
        defaultHttpHost = URIUtils.extractHost(uri);
    }

    private void parseStatusRange(String range) {
        if (!range.contains(",")) {
            if (!HttpUtil.parseStatusRange(range, this::setRanges)) {
                minOkRange = Integer.parseInt(range);
                maxOkRange = minOkRange;
            }
        }
    }

    private void setRanges(int minOkRange, int maxOkRange) {
        this.minOkRange = minOkRange;
        this.maxOkRange = maxOkRange;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        boolean cookies = !getEndpoint().getComponent().isCookieManagementDisabled();
        CookieStore cookieStore = getEndpoint().getCookieStore();
        if (cookies && cookieStore != null && getEndpoint().isClearExpiredCookies() && !getEndpoint().isBridgeEndpoint()) {
            // create the cookies before the invocation
            cookieStore.clearExpired(Instant.now());
        }

        // if we bridge endpoint then we need to skip matching headers with the HTTP_QUERY to avoid sending
        // duplicated headers to the receiver, so use this skipRequestHeaders as the list of headers to skip
        Map<String, Object> skipRequestHeaders = null;

        if (getEndpoint().isBridgeEndpoint()) {
            exchange.setProperty(Exchange.SKIP_GZIP_ENCODING, Boolean.TRUE);
            String queryString = exchange.getIn().getHeader(HttpConstants.HTTP_QUERY, String.class);
            if (queryString != null) {
                skipRequestHeaders = URISupport.parseQuery(queryString, false, true);
            }
        }

        HttpUriRequest httpRequest = createMethod(exchange);
        HttpHost httpHost = createHost(httpRequest);

        Message in = exchange.getIn();
        String httpProtocolVersion = null;
        if (!getEndpoint().isSkipControlHeaders()) {
            httpProtocolVersion = in.getHeader(HttpConstants.HTTP_PROTOCOL_VERSION, String.class);
        }
        if (httpProtocolVersion != null) {
            // set the HTTP protocol version
            int[] version = HttpHelper.parserHttpVersion(httpProtocolVersion);
            httpRequest.setVersion(new HttpVersion(version[0], version[1]));
        }

        HeaderFilterStrategy strategy = getEndpoint().getHeaderFilterStrategy();
        if (!getEndpoint().isSkipRequestHeaders()) {
            // propagate headers as HTTP headers
            if (strategy != null) {
                final TypeConverter tc = exchange.getContext().getTypeConverter();
                for (Map.Entry<String, Object> entry : in.getHeaders().entrySet()) {
                    String key = entry.getKey();
                    // we should not add headers for the parameters in the uri if we bridge the endpoint
                    // as then we would duplicate headers on both the endpoint uri, and in HTTP headers as well
                    if (skipRequestHeaders != null && skipRequestHeaders.containsKey(key)) {
                        continue;
                    }
                    if (!org.apache.camel.http.base.HttpHelper.isValidHeaderName(key)) {
                        // a message header can have any name, for example a form field mapped to a header by a
                        // consumer, but it cannot be sent as an HTTP header
                        if (LOG.isDebugEnabled()) {
                            LOG.debug("Skipping header {} in the request, as its name is not a valid HTTP header name",
                                    HttpHelper.sanitizeLog(key));
                        }
                        continue;
                    }
                    Object headerValue = entry.getValue();

                    if (headerValue != null) {
                        if (headerValue instanceof String || headerValue instanceof Integer || headerValue instanceof Long
                                || headerValue instanceof Boolean || headerValue instanceof Date) {
                            // optimise for common types
                            String value = headerValue.toString();
                            if (!strategy.applyFilterToCamelHeaders(key, value, exchange)) {
                                httpRequest.addHeader(key, value);
                            }
                            continue;
                        }

                        if (isSentAsOneJoinedHeader(headerValue)) {
                            // a primitive array (other than byte[] and char[]), an Iterator, a Stream, or an Iterable
                            // that is not a Collection is sent as one header in the form [a, b], as before
                            final Iterator<?> it = ObjectHelper.createIterator(headerValue, null, true);
                            HttpUtil.applyHeader(strategy, exchange, it, tc, key,
                                    (multiValues, prev) -> applyJoinedHeader(httpRequest, key, multiValues, prev));
                        } else {
                            // a collection or an object array is sent as one header per value; any other value
                            // is converted to one String and sent as a single header
                            HttpUtil.applyHeaderValue(strategy, exchange, headerValue, tc, key,
                                    (multiValues, prev) -> applyHeader(httpRequest, key, multiValues, prev));
                        }
                    }
                }
            }
        }

        if (getEndpoint().getCookieHandler() != null) {
            Map<String, List<String>> cookieHeaders
                    = getEndpoint().getCookieHandler().loadCookies(exchange, httpRequest.getUri());
            for (Map.Entry<String, List<String>> entry : cookieHeaders.entrySet()) {
                String key = entry.getKey();
                if (!entry.getValue().isEmpty()) {
                    // join multi-values separated by semi-colon
                    httpRequest.addHeader(key, String.join(";", entry.getValue()));
                }
            }
        }

        if (getEndpoint().getCustomHostHeader() != null) {
            httpRequest.setHeader(HttpConstants.HTTP_HEADER_HOST, getEndpoint().getCustomHostHeader());
        }
        //In reverse proxy applications it can be desirable for the downstream service to see the original Host header
        //if this option is set, and the exchange Host header is not null, we will set it's current value on the httpRequest
        if (getEndpoint().isPreserveHostHeader()) {
            String hostHeader = exchange.getIn().getHeader(HttpConstants.HTTP_HEADER_HOST, String.class);
            if (hostHeader != null) {
                httpRequest.setHeader(HttpConstants.HTTP_HEADER_HOST, hostHeader);
            }
        }

        if (getEndpoint().isConnectionClose()) {
            httpRequest.addHeader("Connection", HeaderElements.CLOSE);
        }

        // lets store the result in the output message.
        try {
            executeMethod(exchange,
                    httpHost, httpRequest,
                    httpResponse -> {
                        try {
                            if (LOG.isDebugEnabled()) {
                                LOG.debug("Executing http {} method: {}", httpRequest.getMethod(), httpRequest.getUri());
                            }
                            int responseCode = httpResponse.getCode();
                            if (LOG.isDebugEnabled()) {
                                LOG.debug("Http responseCode: {}", responseCode);
                            }
                            // httpclient 5.6+ auto-decompresses but no longer removes the stale
                            // Content-Encoding, Content-Length, and Content-MD5 headers.
                            // Strip them here to restore the 5.5.2 invariant for all downstream code.
                            removeStaleCompressionHeaders(httpResponse);
                            if (!throwException) {
                                // if we do not use failed exception then populate response for all response codes
                                HttpProducer.this.populateResponse(exchange, httpRequest, httpResponse, strategy, responseCode);
                            } else {
                                boolean ok;
                                if (minOkRange > 0) {
                                    ok = responseCode >= minOkRange && responseCode <= maxOkRange;
                                } else {
                                    ok = HttpHelper.isStatusCodeOk(responseCode,
                                            HttpProducer.this.getEndpoint().getOkStatusCodeRange());
                                }
                                if (ok) {
                                    // only populate response for OK response
                                    HttpProducer.this.populateResponse(exchange, httpRequest, httpResponse, strategy,
                                            responseCode);
                                } else {
                                    // also store response code when throwing exception
                                    populateResponseCode(exchange.getMessage(), httpResponse, responseCode);

                                    // operation failed so populate exception to throw
                                    throw HttpProducer.this.populateHttpOperationFailedException(exchange, httpRequest,
                                            httpResponse, responseCode);
                                }
                            }
                        } catch (IOException | HttpException | RuntimeCamelException e) {
                            throw e;
                        } catch (Exception e) {
                            throw new RuntimeCamelException(e);
                        } finally {
                            if (httpResponse != null && HttpProducer.this.getEndpoint().isDisableStreamCache()) {
                                // close the stream at the end of the exchange to ensure it gets eventually closed later
                                exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                                    @Override
                                    public void onDone(Exchange exchange1) {
                                        try {
                                            EntityUtils.consume(httpResponse.getEntity());
                                        } catch (Exception e) {
                                            // ignore
                                        } finally {
                                            try {
                                                EntityUtils.consume(httpRequest.getEntity());
                                            } catch (Exception e) {
                                                // ignore
                                            }
                                        }
                                    }
                                });
                            } else if (httpResponse != null) {
                                // close the stream now
                                try {
                                    EntityUtils.consume(httpResponse.getEntity());
                                } catch (Exception e) {
                                    // ignore
                                } finally {
                                    try {
                                        EntityUtils.consume(httpRequest.getEntity());
                                    } catch (Exception e) {
                                        // ignore
                                    }
                                }
                            }
                        }
                        return null;
                    });
        } catch (RuntimeCamelException e) {
            if (e.getCause() instanceof Exception ex) {
                // Rethrow the embedded exception to simulate the same behavior as with version 4
                throw ex;
            }
            throw e;
        }
    }

    private static void applyHeader(HttpUriRequest httpRequest, String key, List<String> multiValues, String prev) {
        // add the value(s) as http request header(s), one header line per value
        if (multiValues != null) {
            for (String value : multiValues) {
                httpRequest.addHeader(key, value);
            }
        } else if (prev != null) {
            httpRequest.addHeader(key, prev);
        }
    }

    private static boolean isSentAsOneJoinedHeader(Object value) {
        if (value instanceof Iterator || value instanceof Stream
                || (value instanceof Iterable && !(value instanceof Collection))) {
            return true;
        }
        Class<?> type = value.getClass();
        return type.isArray() && type.getComponentType().isPrimitive()
                && type != byte[].class && type != char[].class;
    }

    private static void applyJoinedHeader(HttpUriRequest httpRequest, String key, List<String> multiValues, String prev) {
        // two or more values are sent as one header in the form [a, b], one value as it is
        if (multiValues != null) {
            httpRequest.addHeader(key, multiValues.toString());
        } else if (prev != null) {
            httpRequest.addHeader(key, prev);
        }
    }

    @Override
    public HttpEndpoint getEndpoint() {
        return (HttpEndpoint) super.getEndpoint();
    }

    protected void populateResponse(
            Exchange exchange, HttpUriRequest httpRequest, ClassicHttpResponse httpResponse,
            HeaderFilterStrategy strategy, int responseCode)
            throws IOException, ClassNotFoundException {

        Message answer = exchange.getOut();
        populateResponseCode(answer, httpResponse, responseCode);

        // We just make the out message is not create when extractResponseBody throws exception
        Object response = extractResponseBody(httpResponse, exchange, getEndpoint().isIgnoreResponseBody());
        answer.setBody(response);

        if (!getEndpoint().isSkipResponseHeaders()) {

            // propagate HTTP response headers
            Map<String, List<String>> cookieHeaders = null;
            CookieHandler cookieHandler = getEndpoint().getCookieHandler();
            if (cookieHandler != null) {
                cookieHeaders = new HashMap<>();
            }

            // optimize to walk headers with an iterator which does not create a new array as getAllHeaders does
            boolean found = false;
            Iterator<Header> it = httpResponse.headerIterator();
            while (it.hasNext()) {
                Header header = it.next();
                String name = header.getName();
                String value = header.getValue();
                if (cookieHeaders != null) {
                    cookieHeaders.computeIfAbsent(name, k -> new ArrayList<>()).add(value);
                }
                if (!found && name.equalsIgnoreCase("content-type")) {
                    name = Exchange.CONTENT_TYPE;
                    exchange.setProperty(ExchangePropertyKey.CHARSET_NAME, IOHelper.getCharsetNameFromContentType(value));
                    found = true;
                }
                // use http helper to extract parameter value as it may contain multiple values
                Object extracted = HttpHelper.extractHttpParameterValue(value);
                if (strategy != null && !strategy.applyFilterToExternalHeaders(name, extracted, exchange)) {
                    HttpHelper.appendHeader(answer.getHeaders(), name, extracted);
                }
            }
            // handle cookies
            if (cookieHandler != null) {
                try {
                    cookieHandler.storeCookies(exchange, httpRequest.getUri(), cookieHeaders);
                } catch (URISyntaxException e) {
                    throw new RuntimeCamelException(e);
                }
            }
        }

        // endpoint might be configured to copy headers from in to out
        // to avoid overriding existing headers with old values just
        // filter the http protocol headers
        if (getEndpoint().isCopyHeaders()) {
            MessageHelper.copyHeaders(exchange.getIn(), answer, httpProtocolHeaderFilterStrategy, false);
        }
    }

    private static void populateResponseCode(Message message, ClassicHttpResponse httpResponse, int responseCode) {
        // optimize for 200 response code as the boxing is outside the cached integers
        if (responseCode == 200) {
            message.setHeader(HttpConstants.HTTP_RESPONSE_CODE, OK_RESPONSE_CODE);
        } else {
            message.setHeader(HttpConstants.HTTP_RESPONSE_CODE, responseCode);
        }
        if (httpResponse.getReasonPhrase() != null) {
            message.setHeader(HttpConstants.HTTP_RESPONSE_TEXT, httpResponse.getReasonPhrase());
        }
    }

    protected Exception populateHttpOperationFailedException(
            Exchange exchange, HttpUriRequest httpRequest, ClassicHttpResponse httpResponse, int responseCode)
            throws IOException, ClassNotFoundException {
        Exception answer;

        String statusText = httpResponse.getReasonPhrase() != null ? httpResponse.getReasonPhrase() : null;
        Map<String, String> headers = extractResponseHeaders(httpResponse.getHeaders());
        // handle cookies
        CookieHandler cookieHandler = getEndpoint().getCookieHandler();
        if (cookieHandler != null) {
            Map<String, List<String>> m = new HashMap<>();
            for (Entry<String, String> e : headers.entrySet()) {
                m.put(e.getKey(), Collections.singletonList(e.getValue()));
            }
            try {
                cookieHandler.storeCookies(exchange, httpRequest.getUri(), m);
            } catch (URISyntaxException e) {
                throw new RuntimeCamelException(e);
            }
        }

        Object responseBody = extractResponseBody(httpResponse, exchange, getEndpoint().isIgnoreResponseBody());
        if (transferException && responseBody instanceof Exception ex) {
            // if the response was a serialized exception then use that
            return ex;
        }

        // make a defensive copy of the response body in the exception so its detached from the cache
        String copy = null;
        if (responseBody != null) {
            copy = exchange.getContext().getTypeConverter().convertTo(String.class, exchange, responseBody);
        }

        Header locationHeader = httpResponse.getFirstHeader("location");
        try {
            String uri = httpRequest.getUri().toString();
            if (locationHeader != null && responseCode >= 300 && responseCode < 400) {
                answer = new HttpOperationFailedException(
                        uri, responseCode, statusText, locationHeader.getValue(), headers, copy);
            } else {
                answer = new HttpOperationFailedException(uri, responseCode, statusText, null, headers, copy);
            }
        } catch (URISyntaxException e) {
            throw new RuntimeCamelException(e);
        }

        return answer;
    }

    /**
     * Strategy when executing the method (calling the remote server).
     *
     * @param  httpHost    the http host to call
     * @param  httpRequest the http request to execute
     * @param  handler     the response handler
     * @return             the response
     * @throws IOException can be thrown
     */
    protected <T> T executeMethod(
            Exchange exchange, HttpHost httpHost, HttpUriRequest httpRequest, HttpClientResponseHandler<T> handler)
            throws IOException, HttpException {
        // use a local context per execution
        HttpContext localContext = new HttpCoreContext(httpContext);
        // read by the activity listener, and by the oauthProfile interceptor, which resolves the token for this exchange
        if (getEndpoint().getHttpActivityListener() != null || isNotEmpty(getEndpoint().getOauthProfile())) {
            localContext.setAttribute("org.apache.camel.Exchange", exchange);
            localContext.setAttribute("org.apache.hc.core5.http.HttpHost", httpHost);
        }
        String oauthProfile = getEndpoint().getOauthProfile();
        if (isNotEmpty(oauthProfile) && actsOnBehalfOfCaller(exchange, oauthProfile)) {
            // the cookies an API sets for one caller must not reach it with the request of the next: this overrides the
            // cookie store of the endpoint and of a custom httpContext
            HttpClientContext.cast(localContext).setCookieStore(NOOP_COOKIE_STORE);
        }
        // execute open that does not automatic close response input-stream (this is done in exchange on-completion by Camel)
        ClassicHttpResponse res = httpClient.executeOpen(httpHost, httpRequest, localContext);
        return handler.handleResponse(res);
    }

    private static boolean actsOnBehalfOfCaller(Exchange exchange, String oauthProfile) throws HttpException {
        try {
            return OAuthHelper.isOnBehalfOfCaller(exchange.getContext(), oauthProfile);
        } catch (Exception e) {
            throw new HttpException(
                    "Failed to resolve OAuth token for profile '" + oauthProfile + "': " + e.getMessage(), e);
        }
    }

    /**
     * Extracts the response headers
     *
     * @param  responseHeaders the headers
     * @return                 the extracted headers or an empty map if no headers existed
     */
    protected static Map<String, String> extractResponseHeaders(Header[] responseHeaders) {
        if (responseHeaders == null || responseHeaders.length == 0) {
            return Map.of();
        }

        Map<String, String> answer = new HashMap<>();
        for (Header header : responseHeaders) {
            answer.put(header.getName(), header.getValue());
        }

        return answer;
    }

    /**
     * httpclient 5.6+ auto-decompresses response bodies but no longer strips the stale Content-Encoding, Content-Length
     * (compressed byte count), and Content-MD5 headers. Remove them here so every downstream reader sees the same
     * invariant as 5.5.2.
     */
    private static void removeStaleCompressionHeaders(ClassicHttpResponse httpResponse) {
        HttpEntity entity = httpResponse.getEntity();
        if (entity != null && entity.getContentEncoding() == null
                && httpResponse.containsHeader(Exchange.CONTENT_ENCODING)) {
            httpResponse.removeHeaders(Exchange.CONTENT_ENCODING);
            httpResponse.removeHeaders(Exchange.CONTENT_LENGTH);
            httpResponse.removeHeaders(HttpHeaders.CONTENT_MD5);
        }
    }

    /**
     * Extracts the response from the method as a InputStream.
     */
    protected Object extractResponseBody(
            ClassicHttpResponse httpResponse, Exchange exchange, boolean ignoreResponseBody)
            throws IOException, ClassNotFoundException {
        HttpEntity entity = httpResponse.getEntity();
        if (entity == null) {
            return null;
        }

        InputStream is = entity.getContent();
        if (is == null) {
            return null;
        }

        String contentEncoding = entity.getContentEncoding();

        final boolean gzipEncoding = exchange.getProperty(Exchange.SKIP_GZIP_ENCODING, Boolean.FALSE, Boolean.class);
        if (!gzipEncoding) {
            is = GZIPHelper.uncompressGzip(contentEncoding, is);
        }
        // Honor the character encoding
        String contentType = null;
        Header header = httpResponse.getFirstHeader("content-type");
        if (header != null) {
            contentType = header.getValue();
            // find the charset and set it to the Exchange
            HttpHelper.setCharsetFromContentType(contentType, exchange);
        }

        if (ignoreResponseBody) {
            // ignore response
            return null;
        }

        // if content type is a serialized java object then de-serialize it back to a Java object
        if (contentType != null && contentType.equals(HttpConstants.CONTENT_TYPE_JAVA_SERIALIZED_OBJECT)) {
            // only deserialize java if allowed
            if (getEndpoint().getComponent().isAllowJavaSerializedObject() || getEndpoint().isTransferException()) {
                return HttpHelper.deserializeJavaObjectFromStream(is, exchange.getContext(),
                        getEndpoint().getComponent().getDeserializationFilter());
            } else {
                // empty response
                return null;
            }
        } else {
            if (entity.isStreaming()) {
                if (getEndpoint().isDisableStreamCache()) {
                    // use the response as-is
                    return is;
                } else {
                    int max = getEndpoint().getComponent().getResponsePayloadStreamingThreshold();
                    if (max > 0) {
                        // optimize when we have content-length for small sizes to avoid creating streaming objects
                        long len = entity.getContentLength();
                        if (len > 0 && len <= max) {
                            int i = (int) len;
                            byte[] arr = new byte[i];
                            int read;
                            int offset = 0;
                            int remain = i;
                            while ((read = is.read(arr, offset, remain)) > 0 && remain > 0) {
                                offset += read;
                                remain -= read;
                            }
                            IOHelper.close(is);
                            return arr;
                        }
                    }
                    // else for bigger payloads then wrap the response in a stream cache so its re-readable
                    return doExtractResponseBodyAsStream(is, exchange);
                }
            } else {
                // use the response as-is
                return is;
            }
        }
    }

    private Object doExtractResponseBodyAsStream(InputStream is, Exchange exchange) throws IOException {
        // As httpclient is using a AutoCloseInputStream, it will be closed when the connection is closed
        // we need to cache the stream for it.
        OutputStreamBuilder osb = OutputStreamBuilder.withExchange(exchange);
        IOHelper.copy(is, osb);
        return osb.build();
    }

    /**
     * Creates the HttpHost to use to call the remote server
     */
    protected HttpHost createHost(HttpUriRequest httpRequest) {
        try {
            URI uri = httpRequest.getUri();
            if (uri.equals(defaultUri)) {
                return defaultHttpHost;
            }
            return HttpHost.create(uri);
        } catch (URISyntaxException e) {
            throw new RuntimeCamelException(e);
        }
    }

    /**
     * Creates the HttpMethod to use to call the remote server, either its GET or POST.
     *
     * @param  exchange           the exchange
     * @return                    the created method as either GET or POST
     * @throws URISyntaxException is thrown if the URI is invalid
     * @throws Exception          is thrown if error creating RequestEntity
     */
    protected HttpUriRequest createMethod(Exchange exchange) throws Exception {
        if (defaultUri == null || defaultUrl == null) {
            throw new IllegalArgumentException("Producer must be started");
        }
        String url = defaultUrl;
        URI uri = defaultUri;

        // the exchange can have some headers that override the default url and forces to create
        // a new url that is dynamic based on header values
        // these checks are checks that is done in HttpHelper.createURL and HttpHelper.createURI methods
        final boolean create = !getEndpoint().isSkipControlHeaders() && isCreateNewURL(exchange);

        if (create) {
            // creating the url to use takes 2-steps
            url = HttpHelper.createURL(exchange, getEndpoint());
            uri = HttpHelper.createURI(exchange, url, getEndpoint());
            // get the url from the uri
            url = uri.toASCIIString();
        }

        // create http holder objects for the request
        HttpMethods methodToUse = HttpMethodHelper.createMethod(exchange, getEndpoint());
        HttpUriRequest method = methodToUse.createMethod(url);

        // special for HTTP DELETE/GET if the message body should be included
        if (getEndpoint().isDeleteWithBody() && "DELETE".equals(method.getMethod())
                || getEndpoint().isGetWithBody() && "GET".equals(method.getMethod())) {
            method.setEntity(createRequestEntity(exchange));
        }

        LOG.trace("Using URL: {} with method: {}", url, method);

        if (methodToUse.isEntityEnclosing()) {
            // only create entity for http payload if the HTTP method carries payload (such as POST)
            HttpEntity requestEntity = createRequestEntity(exchange);
            method.setEntity(requestEntity);
            if (requestEntity != null && requestEntity.getContentType() == null) {
                LOG.debug("No Content-Type provided for URL: {} with exchange: {}", url, exchange);
            }
        }

        // there must be a host on the method
        if (uri.getScheme() == null || uri.getHost() == null) {
            throw new IllegalArgumentException(
                    "Invalid url: " + url + ". If you are forwarding/bridging http endpoints, then enable the bridgeEndpoint option on the endpoint: "
                                               + getEndpoint());
        }

        return method;
    }

    private boolean isCreateNewURL(Exchange exchange) {
        boolean create = false;
        Message in = exchange.getIn();
        if (in.getHeader(HttpConstants.REST_HTTP_URI) != null) {
            create = true;
        } else if (in.getHeader(HttpConstants.HTTP_URI) != null && !getEndpoint().isBridgeEndpoint()) {
            create = true;
        } else if (in.getHeader(HttpConstants.HTTP_PATH) != null) {
            create = true;
        } else if (in.getHeader(HttpConstants.REST_HTTP_QUERY) != null) {
            create = true;
        } else if (in.getHeader(HttpConstants.HTTP_RAW_QUERY) != null) {
            create = true;
        } else if (in.getHeader(HttpConstants.HTTP_QUERY) != null) {
            create = true;
        }
        return create;
    }

    /**
     * The body as a stream for the request entity. A Map, a List or an object (a body unmarshalled from JSON, XML or
     * CSV, or built in the route) cannot become one, and the converter's message only names the conversion: say what
     * the body is, the step that set it, and the marshal that writes it, in the data format the Content-Type names
     * (CAMEL-25309, CAMEL-25749). When neither the httpMethod option nor the CamelHttpMethod header set the method, the
     * body made the call a POST, which is often meant as a GET (a lookup for each line of a split order): say that too
     * (CAMEL-25745).
     */
    private InputStream mandatoryBodyStream(Exchange exchange, Message in) throws InvalidPayloadException {
        try {
            return in.getMandatoryBody(InputStream.class);
        } catch (InvalidPayloadException e) {
            // what the body is, the step that set it, and the marshal that writes it (CAMEL-25309, CAMEL-25749)
            String hint = BodyFacts.hint(exchange, BodyFacts.Need.BYTES, ExchangeHelper.getContentType(exchange));
            if (hint != null) {
                String message = BodyFacts.describe(exchange) + ", which is not an HTTP request body";
                if (getEndpoint().getHttpMethod() == null && in.getHeader(HttpConstants.HTTP_METHOD) == null) {
                    // the body made the call a POST (CAMEL-25745)
                    message += ". The call is a POST because the message has a body and neither the httpMethod option"
                               + " nor the CamelHttpMethod header sets the method: for a GET, set httpMethod GET on the"
                               + " endpoint (a GET sends no body); for a POST, " + hint;
                } else {
                    message += ": " + hint;
                }
                InvalidPayloadException answer = new InvalidPayloadException(exchange, InputStream.class, in, message);
                answer.initCause(e.getCause() != null ? e.getCause() : e);
                throw answer;
            }
            throw e;
        }
    }

    /**
     * Creates a holder object for the data to send to the remote server.
     *
     * @param  exchange               the exchange with the IN message with data to send
     * @return                        the data holder
     * @throws CamelExchangeException is thrown if error creating RequestEntity
     */
    protected HttpEntity createRequestEntity(Exchange exchange) throws CamelExchangeException {
        HttpEntity answer = null;

        Message in = exchange.getIn();
        Object body = in.getBody();
        boolean multipart = getEndpoint().isMultipartUpload();
        String multipartName = getEndpoint().getMultipartUploadName();
        try {
            if (body == null) {
                return NullEntity.INSTANCE;
            } else if (body instanceof HttpEntity entity) {
                answer = entity;
                // special optimized for using these 3 type converters for common message payload types
            } else if (!multipart && body instanceof byte[] bytes) {
                answer = HttpEntityConverter.toHttpEntity(bytes, exchange);
            } else if (!multipart && body instanceof InputStream is) {
                answer = HttpEntityConverter.toHttpEntity(is, exchange);
            } else if (!multipart && body instanceof String content) {
                answer = HttpEntityConverter.toHttpEntity(content, exchange);
            }
        } catch (Exception e) {
            throw new CamelExchangeException("Error creating RequestEntity from message body", exchange, e);
        }

        if (answer == null) {
            try {
                Object data = in.getBody();
                if (data != null) {
                    String contentTypeString = ExchangeHelper.getContentType(exchange);
                    ContentType contentType = null;

                    //Check the contentType is valid or not, If not it throws an exception.
                    //When ContentType.parse parse method parse "multipart/form-data;boundary=---------------------------j2radvtrk",
                    //it removes "boundary" from Content-Type; I have to use contentType.create method.
                    if (contentTypeString != null) {
                        // using ContentType.parser for charset
                        if (contentTypeString.contains("charset") || contentTypeString.contains(";")) {
                            contentType = ContentType.parse(contentTypeString);
                        } else {
                            contentType = ContentType.create(contentTypeString);
                        }
                    }

                    if (contentTypeString != null
                            && HttpConstants.CONTENT_TYPE_JAVA_SERIALIZED_OBJECT.equals(contentTypeString)) {
                        if (!getEndpoint().getComponent().isAllowJavaSerializedObject()) {
                            throw new CamelExchangeException(
                                    "Content-type " + HttpConstants.CONTENT_TYPE_JAVA_SERIALIZED_OBJECT
                                                             + " is not allowed",
                                    exchange);
                        }
                        // serialized java object
                        Serializable obj = in.getMandatoryBody(Serializable.class);
                        // write object to output stream
                        try (ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                            HttpHelper.writeObjectToStream(bos, obj);
                            answer = new ByteArrayEntity(bos.toByteArray(), HttpConstants.JAVA_SERIALIZED_OBJECT);
                        }
                    } else if (data instanceof File || data instanceof WrappedFile<?>) {
                        // file based (could potentially also be a FTP file etc)
                        File file = in.getBody(File.class);
                        if (file != null) {
                            if (contentType == null) {
                                String type = MimeTypeHelper.probeMimeType(file.getName());
                                if (type != null) {
                                    contentType = ContentType.parseLenient(type);
                                }
                                if (contentType == null) {
                                    contentType = ContentType.DEFAULT_BINARY;
                                }
                            }
                            if (multipart) {
                                answer = MultipartEntityBuilder.create()
                                        .addBinaryBody(multipartName, file, contentType, file.getName()).build();
                            } else {
                                answer = new FileEntity(file, contentType);
                            }
                        }
                    } else if (!multipart && data instanceof Map<?, ?> form && contentType != null
                            && HttpConstants.CONTENT_TYPE_WWW_FORM_URLENCODED.equalsIgnoreCase(contentType.getMimeType())) {
                        if (contentType.getCharset() == null && getEndpoint().isContentTypeCharsetEnabled()) {
                            // the charset of the exchange, as for a String body
                            String charset = ExchangeHelper.getCharsetName(exchange, false);
                            if (charset != null) {
                                contentType = ContentType.parse(contentType + ";charset=" + charset);
                            }
                        }
                        answer = new StringEntity(formOf(exchange, form, contentType.getCharset()), contentType, false);
                    } else if (data instanceof String content) {
                        // be a bit careful with String as any type can most likely be converted to String
                        // so we only do an instanceof check and accept String if the body is really a String
                        // do not fallback to use the default charset as it can influence the request
                        // (for example application/x-www-form-urlencoded forms being sent)
                        if (getEndpoint().isContentTypeCharsetEnabled()) {
                            String charset = ExchangeHelper.getCharsetName(exchange, false);
                            if (charset == null && contentType != null) {
                                // okay try to get the charset from the content-type
                                Charset cs = contentType.getCharset();
                                if (cs != null) {
                                    charset = cs.name();
                                }
                            }
                            // sync contentType.charset and charset
                            if (contentType != null && contentType.getCharset() == null && charset != null) {
                                contentType = ContentType.parse(contentType + ";charset=" + charset);
                            }
                        }

                        if (multipart) {
                            if (contentType != null) {
                                answer = MultipartEntityBuilder.create().addTextBody(multipartName, content, contentType)
                                        .build();
                            } else {
                                answer = MultipartEntityBuilder.create().addTextBody(multipartName, content).build();
                            }
                        } else {
                            answer = new StringEntity(content, contentType, false);
                        }
                    }

                    // fallback as input stream
                    if (answer == null) {
                        // force the body as an input stream since this is the fallback
                        InputStream is = mandatoryBodyStream(exchange, in);
                        if (multipart) {
                            answer = MultipartEntityBuilder.create().addBinaryBody(multipartName, is).build();
                        } else {
                            answer = new InputStreamEntity(is, -1, contentType);
                        }
                    }
                }
            } catch (UnsupportedEncodingException e) {
                throw new CamelExchangeException("Error creating RequestEntity from message body", exchange, e);
            } catch (IOException e) {
                throw new CamelExchangeException("Error serializing message body", exchange, e);
            }
        }
        return answer;
    }

    /**
     * The URL-encoded form of a Map: a field per entry, and a repeated field for a Collection or an array. An entry
     * with a null key is left out.
     */
    private static String formOf(Exchange exchange, Map<?, ?> form, Charset charset) {
        List<NameValuePair> fields = new ArrayList<>();
        form.forEach((name, value) -> {
            if (name == null) {
                return;
            }
            Collection<?> values = value instanceof Collection<?> c
                    ? c : value instanceof Object[] array ? Arrays.asList(array) : Collections.singletonList(value);
            for (Object v : values) {
                String text = v == null ? null : exchange.getContext().getTypeConverter().convertTo(String.class, exchange, v);
                fields.add(new BasicNameValuePair(name.toString(), text == null ? "" : text));
            }
        });
        return WWWFormCodec.format(fields, charset != null ? charset : StandardCharsets.UTF_8);
    }

    public HttpClient getHttpClient() {
        return httpClient;
    }

    public void setHttpClient(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public int getLineNumber() {
        return getEndpoint().getLineNumber();
    }

    @Override
    public void setLineNumber(int lineNumber) {
        // noop
    }

    @Override
    public String getLocation() {
        return getEndpoint().getLocation();
    }

    @Override
    public void setLocation(String location) {
        // noop
    }
}
