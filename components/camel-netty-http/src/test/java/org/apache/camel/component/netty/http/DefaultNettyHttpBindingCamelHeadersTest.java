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

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import io.netty.handler.codec.http.DefaultHttpRequest;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class DefaultNettyHttpBindingCamelHeadersTest {

    @Test
    public void testCopyCamelHeadersInAnyCase() {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader("CamelFoo", "1");
        exchange.getIn().setHeader("camelBar", "2");
        exchange.getIn().setHeader("CAMELBAZ", "3");
        exchange.getIn().setHeader("CaMeLqux", "4");
        exchange.getIn().setHeader("foo", "5");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().copyCamelHeaders(headers, exchange);

        assertEquals(Map.of("CamelFoo", "1", "camelBar", "2", "CAMELBAZ", "3", "CaMeLqux", "4"), headers);
    }

    @Test
    public void testContentTypeInAnyCaseIsNotUrlDecoded() {
        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setUrlDecodeHeaders(true);
        DefaultNettyHttpBinding binding = new DefaultNettyHttpBinding();

        assertEquals("text/plain; a=b%20c",
                binding.shouldUrlDecodeHeader(configuration, "content-type", "text/plain; a=b%20c", StandardCharsets.UTF_8));
        assertEquals("b c", binding.shouldUrlDecodeHeader(configuration, "foo", "b%20c", StandardCharsets.UTF_8));
    }

    /**
     * CAMEL-28017: when request.uri() is a relative path (e.g. /foo?x=1), the parsed URI has null scheme/host and port
     * -1; the binding must fall back to the endpoint configuration values.
     */
    @Test
    public void testRelativeUriUsesConfigurationForSchemeHostPort() throws Exception {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);

        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setHost("myhost");
        configuration.setPort(8080);
        configuration.setSsl(false);

        DefaultHttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/foo?x=1");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().populateCamelHeaders(request, headers, exchange, configuration);

        assertEquals("http", headers.get(NettyHttpConstants.HTTP_SCHEME));
        assertEquals("myhost", headers.get(NettyHttpConstants.HTTP_HOST));
        assertEquals(8080, headers.get(NettyHttpConstants.HTTP_PORT));
    }

    /**
     * CAMEL-28017: same as above but for HTTPS (ssl=true); scheme must be "https" and port must come from config.
     */
    @Test
    public void testRelativeUriSslUsesConfigurationForSchemeHostPort() throws Exception {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);

        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setHost("securehost");
        configuration.setPort(8443);
        configuration.setSsl(true);

        DefaultHttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/secure/path");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().populateCamelHeaders(request, headers, exchange, configuration);

        assertEquals("https", headers.get(NettyHttpConstants.HTTP_SCHEME));
        assertEquals("securehost", headers.get(NettyHttpConstants.HTTP_HOST));
        assertEquals(8443, headers.get(NettyHttpConstants.HTTP_PORT));
    }

    /**
     * CAMEL-28017: for relative URIs the Host HTTP header takes precedence over configuration.getHost().
     */
    @Test
    public void testRelativeUriPrefersHostHeader() throws Exception {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);

        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setHost("0.0.0.0");
        configuration.setPort(8080);
        configuration.setSsl(false);

        DefaultHttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/foo");
        request.headers().set(HttpHeaderNames.HOST, "realhost");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().populateCamelHeaders(request, headers, exchange, configuration);

        assertEquals("http", headers.get(NettyHttpConstants.HTTP_SCHEME));
        assertEquals("realhost", headers.get(NettyHttpConstants.HTTP_HOST));
        assertEquals(8080, headers.get(NettyHttpConstants.HTTP_PORT));
    }

    /**
     * CAMEL-28017: for relative URIs, when the Host header includes a port (e.g. "realhost:9090"), only the hostname
     * part must be stored in CamelHttpHost; CamelHttpPort must still come from the consumer's configured port.
     */
    @Test
    public void testRelativeUriHostHeaderWithPort() throws Exception {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);

        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setHost("0.0.0.0");
        configuration.setPort(8080);
        configuration.setSsl(false);

        DefaultHttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/foo");
        request.headers().set(HttpHeaderNames.HOST, "realhost:9090");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().populateCamelHeaders(request, headers, exchange, configuration);

        // Host header port suffix must be stripped; CamelHttpPort is the consumer port, not 9090
        assertEquals("realhost", headers.get(NettyHttpConstants.HTTP_HOST));
        assertEquals(8080, headers.get(NettyHttpConstants.HTTP_PORT));
    }

    /**
     * CAMEL-28017: IPv6 Host header without port (e.g. "[::1]") must not be corrupted by the port-stripping logic;
     * lastIndexOf(':') on "[::1]" hits a colon inside the brackets, not a port separator (RFC 7230 §5.4).
     */
    @Test
    public void testRelativeUriIpv6HostHeaderWithoutPort() throws Exception {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);

        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setHost("0.0.0.0");
        configuration.setPort(8080);
        configuration.setSsl(false);

        DefaultHttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/foo");
        request.headers().set(HttpHeaderNames.HOST, "[::1]");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().populateCamelHeaders(request, headers, exchange, configuration);

        // IPv6 literal must be preserved verbatim, not truncated to "[:"
        assertEquals("[::1]", headers.get(NettyHttpConstants.HTTP_HOST));
        assertEquals(8080, headers.get(NettyHttpConstants.HTTP_PORT));
    }

    /**
     * CAMEL-28017: IPv6 Host header with port (e.g. "[::1]:9090") must strip the port suffix while keeping the
     * bracketed address intact (RFC 7230 §5.4).
     */
    @Test
    public void testRelativeUriIpv6HostHeaderWithPort() throws Exception {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);

        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setHost("0.0.0.0");
        configuration.setPort(8080);
        configuration.setSsl(false);

        DefaultHttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/foo");
        request.headers().set(HttpHeaderNames.HOST, "[::1]:9090");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().populateCamelHeaders(request, headers, exchange, configuration);

        // Port suffix after the closing bracket must be stripped; bracketed address must be intact
        assertEquals("[::1]", headers.get(NettyHttpConstants.HTTP_HOST));
        assertEquals(8080, headers.get(NettyHttpConstants.HTTP_PORT));
    }

    /**
     * CAMEL-28017: proxy-style absolute URI (GET http://example.com/foo HTTP/1.1) must use the URI's own scheme and
     * host, and the conventional default port 80, not the proxy's configured port.
     */
    @Test
    public void testAbsoluteUriWithoutPortUsesConventionalDefault() throws Exception {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);

        // Simulate a proxy endpoint on port 3128
        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setHost("0.0.0.0");
        configuration.setPort(3128);
        configuration.setSsl(false);

        DefaultHttpRequest request
                = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "http://example.com/foo");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().populateCamelHeaders(request, headers, exchange, configuration);

        assertEquals("http", headers.get(NettyHttpConstants.HTTP_SCHEME));
        assertEquals("example.com", headers.get(NettyHttpConstants.HTTP_HOST));
        // No port in the URI → conventional default is 80 (not the proxy's 3128)
        assertEquals(80, headers.get(NettyHttpConstants.HTTP_PORT));
    }

    /**
     * CAMEL-28017: proxy-style absolute URI with an explicit port must use the URI's port.
     */
    @Test
    public void testAbsoluteUriWithExplicitPortUsesUriPort() throws Exception {
        CamelContext context = new DefaultCamelContext();
        Exchange exchange = new DefaultExchange(context);

        NettyHttpConfiguration configuration = new NettyHttpConfiguration();
        configuration.setHost("0.0.0.0");
        configuration.setPort(8080);
        configuration.setSsl(false);

        DefaultHttpRequest request
                = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "http://example.com:9090/foo");

        Map<String, Object> headers = new HashMap<>();
        new DefaultNettyHttpBinding().populateCamelHeaders(request, headers, exchange, configuration);

        assertEquals("http", headers.get(NettyHttpConstants.HTTP_SCHEME));
        assertEquals("example.com", headers.get(NettyHttpConstants.HTTP_HOST));
        assertEquals(9090, headers.get(NettyHttpConstants.HTTP_PORT));
    }
}
