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
package org.apache.camel.telemetry.decorators;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;

import org.apache.camel.CamelContext;
import org.apache.camel.Component;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.converter.stream.ByteArrayInputStreamCache;
import org.apache.camel.http.base.HttpOperationFailedException;
import org.apache.camel.http.common.HttpMessage;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.InterceptSendToEndpoint;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.spi.PropertyConfigurerGetter;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.telemetry.SemanticConvention;
import org.apache.camel.telemetry.Span;
import org.apache.camel.telemetry.StableConventionsSpan;
import org.apache.camel.telemetry.TagConstants;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The tags of the HTTP spans with the names of the stable semantic conventions.
 */
public class StableHttpTagsTest {

    private final CamelContext context = new DefaultCamelContext();
    private final Exchange exchange = new DefaultExchange(context);

    @Test
    public void testClientUrlIsThatOfTheEndpoint() {
        MockSpanAdapter span = client("http://localhost:8080/stock", "http://localhost:8080/stock?q=1");

        assertEquals("http://localhost:8080/stock?q=1", span.getTag(TagConstants.URL_FULL));
        // only for servers
        assertNull(span.getTag(TagConstants.URL_SCHEME));
        assertNull(span.getTag(TagConstants.URL_PATH));
        assertNull(span.getTag(TagConstants.URL_QUERY));
        // the old names
        assertNull(span.getTag(TagConstants.HTTP_URL));
        assertNull(span.getTag(TagConstants.HTTP_METHOD));
    }

    @Test
    public void testClientUrlOfAnEndpointWithoutServiceLocation() {
        Endpoint endpoint = Mockito.mock(Endpoint.class);
        Mockito.when(endpoint.getEndpointUri()).thenReturn("netty-http:http://localhost:8080/stock?keepAlive=true");

        // without the options of the endpoint
        assertEquals("http://localhost:8080/stock", tags("CLIENT", endpoint).getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testClientUrlOfARestEndpointIsNotKnown() {
        Endpoint endpoint = Mockito.mock(Endpoint.class);
        Mockito.when(endpoint.getEndpointUri()).thenReturn("rest://get:stock?host=localhost:8080");
        exchange.getIn().setHeader(Exchange.HTTP_URI, "http://other:9090/orders");

        assertNull(tags("CLIENT", endpoint).getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testClientUrlWithHeaders() {
        exchange.getIn().setHeader(Exchange.HTTP_URI, "http://other:9090/api/");
        exchange.getIn().setHeader(Exchange.HTTP_PATH, "/stock/7");
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, "a=b");

        Endpoint endpoint = endpoint("http://localhost:8080", "http://localhost:8080?q=1", null);
        assertEquals("http://other:9090/api/stock/7?a=b", tags("CLIENT", endpoint).getTag(TagConstants.URL_FULL));
        // the endpoint does not use the address of the header
        endpoint = endpoint("http://localhost:8080", "http://localhost:8080?q=1", "bridgeEndpoint");
        assertEquals("http://localhost:8080/stock/7?a=b", tags("CLIENT", endpoint).getTag(TagConstants.URL_FULL));
        // the endpoint uses none of the headers
        endpoint = endpoint("http://localhost:8080", "http://localhost:8080?q=1", "skipControlHeaders");
        assertEquals("http://localhost:8080?q=1", tags("CLIENT", endpoint).getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testClientUrlWithTheHeadersThatTheComponentUses() {
        exchange.getIn().setHeader(Exchange.HTTP_URI, "http://other:9090/api");
        exchange.getIn().setHeader(Exchange.HTTP_PATH, "7");
        exchange.getIn().setHeader(Exchange.HTTP_RAW_QUERY, "raw=1");
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, "a=b");
        Endpoint endpoint = endpoint("http://localhost:8080/stock", "http://localhost:8080/stock", null);

        assertEquals("http://other:9090/api/7?raw=1", clientUrl("http", endpoint));
        assertEquals("http://other:9090/api/7?a=b", clientUrl("vertx-http", endpoint));
        assertEquals("http://localhost:8080/stock/7?raw=1", clientUrl("netty-http", endpoint));
        assertEquals("http://localhost:8080/stock/7?a=b", clientUrl("undertow", endpoint));

        // all of them use the headers of the rest producer first
        exchange.getIn().setHeader(Exchange.REST_HTTP_URI, "http://rest:7070");
        exchange.getIn().setHeader(Exchange.REST_HTTP_QUERY, "rest=1");
        for (String component : List.of("http", "vertx-http", "netty-http", "undertow")) {
            assertEquals("http://rest:7070/7?rest=1", clientUrl(component, endpoint));
        }
    }

    @Test
    public void testClientUrlWithTheQueryOfTheUriHeader() {
        exchange.getIn().setHeader(Exchange.HTTP_URI, "http://other:9090/api?from=header");
        Endpoint endpoint = endpoint("http://localhost:8080", "http://localhost:8080?from=endpoint", null);

        assertEquals("http://other:9090/api?from=endpoint", clientUrl("http", endpoint));
        assertEquals("http://other:9090/api?from=header", clientUrl("vertx-http", endpoint));
    }

    @Test
    public void testClientUrlWithTheRootPath() {
        exchange.getIn().setHeader(Exchange.HTTP_PATH, "/");
        Endpoint endpoint = endpoint("http://localhost:8080/stock", "http://localhost:8080/stock", null);

        assertEquals("http://localhost:8080/stock/", clientUrl("http", endpoint));
        assertEquals("http://localhost:8080/stock/", clientUrl("netty-http", endpoint));
        assertEquals("http://localhost:8080/stock", clientUrl("vertx-http", endpoint));
        assertEquals("http://localhost:8080/stock", clientUrl("undertow", endpoint));
    }

    @Test
    public void testClientUrlWithAPathThatHasAQuery() {
        exchange.getIn().setHeader(Exchange.HTTP_PATH, "/items?old=1");
        Endpoint endpoint = endpoint("http://localhost:8080", "http://localhost:8080", null);
        Endpoint withQuery = endpoint("http://localhost:8080", "http://localhost:8080?q=1", null);
        for (String component : List.of("http", "vertx-http", "netty-http", "undertow")) {
            assertEquals("http://localhost:8080/items?old=1", clientUrl(component, endpoint));
        }
        assertEquals("http://localhost:8080/items?q=1", clientUrl("http", withQuery));
        exchange.getIn().setHeader(Exchange.HTTP_PATH, "/?old=1");
        for (String component : List.of("http", "vertx-http", "netty-http", "undertow")) {
            assertEquals("http://localhost:8080/?old=1", clientUrl(component, endpoint));
        }
        exchange.getIn().setHeader(Exchange.HTTP_PATH, "/items?old=1");
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, "new=2");
        for (String component : List.of("http", "vertx-http", "netty-http", "undertow")) {
            assertEquals("http://localhost:8080/items?new=2", clientUrl(component, endpoint));
        }
    }

    @Test
    public void testInterceptedEndpoint() {
        exchange.getIn().setHeader(Exchange.HTTP_URI, "http://other:9090/api");
        Endpoint endpoint = endpoint("http://localhost:8080", "http://localhost:8080?q=1", "bridgeEndpoint");
        InterceptSendToEndpoint intercepted = Mockito.mock(InterceptSendToEndpoint.class);
        Mockito.when(intercepted.getOriginalEndpoint()).thenReturn(endpoint);
        Mockito.when(intercepted.getEndpointUri()).thenReturn("http://localhost:8080");

        assertEquals("http://localhost:8080?q=1", tags("CLIENT", intercepted).getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testClientMethodIsThatOfTheProducer() {
        List<String> components = List.of("http", "vertx-http", "netty-http", "undertow");
        // the options of the endpoint are not sent as a query
        Endpoint endpoint = endpoint("http://localhost:8080?throwExceptionOnFailure=false", "http://localhost:8080", null);
        for (String component : components) {
            assertEquals("GET", clientMethod(component, endpoint));
        }
        exchange.getIn().setBody("Hello");
        for (String component : components) {
            assertEquals("POST", clientMethod(component, endpoint));
        }
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, "a=b");
        assertEquals("GET", clientMethod("http", endpoint));
        assertEquals("GET", clientMethod("vertx-http", endpoint));
        assertEquals("POST", clientMethod("netty-http", endpoint));
        assertEquals("GET", clientMethod("undertow", endpoint));
        exchange.getIn().setHeader(Exchange.HTTP_METHOD, "delete");
        for (String component : components) {
            MockSpanAdapter span = client(component, endpoint);
            assertEquals("DELETE", span.getTag(TagConstants.HTTP_REQUEST_METHOD));
            // the others send it in upper case
            assertEquals("vertx-http".equals(component) ? "delete" : null,
                    span.getTag(TagConstants.HTTP_REQUEST_METHOD_ORIGINAL));
        }
    }

    @Test
    public void testClientMethodWithOptionsOfTheEndpoint() {
        exchange.getIn().setHeader(Exchange.HTTP_METHOD, "DELETE");

        assertEquals("PUT", clientMethod("http", endpoint("http://localhost", "http://localhost", "httpMethod", "PUT")));
        // the endpoint uses none of the headers
        assertEquals("GET", clientMethod("http", endpoint("http://localhost", "http://localhost", "skipControlHeaders")));
        assertEquals("PATCH", clientMethod("rest", endpoint("rest://patch:orders?host=localhost", null, null)));
        // a component that is not known
        assertEquals("DELETE", clientMethod("acme", endpoint("http://localhost", "http://localhost", null)));
    }

    @Test
    public void testClientMethodOfAnEmptyStream() {
        Endpoint endpoint = endpoint("http://localhost:8080", "http://localhost:8080", null);
        exchange.getIn().setBody(new ByteArrayInputStreamCache(new ByteArrayInputStream(new byte[0])));

        assertEquals("GET", clientMethod("http", endpoint));
        assertEquals("POST", clientMethod("undertow", endpoint));
    }

    @Test
    public void testServerMethodIsNotFromTheQueryOfTheRequest() {
        exchange.getIn().setHeader(Exchange.HTTP_METHOD, "GET");
        exchange.getIn().setHeader(Exchange.HTTP_URL, "http://localhost:8080/orders");
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, "httpMethod=DELETE");

        assertEquals("GET", server().getTag(TagConstants.HTTP_REQUEST_METHOD));
    }

    @Test
    public void testServerStatusCode() {
        assertEquals("204", status("SERVER", null, null));
        exchange.getMessage().setBody("Hello");
        assertEquals("200", status("SERVER", null, null));
        assertEquals("201", status("SERVER", 201, null));
        assertEquals("500", status("SERVER", null, new IllegalStateException("Forced")));
        // the header is also used when the route has failed
        assertEquals("409", status("SERVER", 409, new IllegalStateException("Forced")));
    }

    @Test
    public void testServerStatusCodeOfAServlet() {
        exchange.setIn(new HttpMessage(exchange));
        exchange.getMessage().setBody("Hello");
        assertEquals("201", status("SERVER", 201, null));
        // the header is not used when the route has failed
        assertEquals("500", status("SERVER", 201, new IllegalStateException("Forced")));
        assertEquals("504", status("SERVER", 201, new TimeoutException("Forced")));
    }

    @Test
    public void testClientStatusCode() {
        assertNull(status("CLIENT", null, null));
        assertEquals("202", status("CLIENT", 202, null));
        assertEquals("404", status("CLIENT", null, new HttpOperationFailedException(null, 404, null, null, null, null)));
        // the exception that the server has sent does not have the code
        assertEquals("500", status("CLIENT", 500, new IllegalStateException("Forced")));
        // no response, and the code of an earlier call
        exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 200);
        assertNull(status("CLIENT", null, new IOException("Forced")));
    }

    @Test
    public void testClientStatusCodeWithoutAResponse() {
        // the code of an earlier call
        exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 201);
        Endpoint endpoint = endpoint("http://localhost:8080", "http://localhost:8080", "sync", false);

        assertNull(client("netty-http", endpoint).getTag(TagConstants.HTTP_RESPONSE_STATUS_CODE));
        assertNull(tags("SERVER", endpoint).getTag(TagConstants.HTTP_RESPONSE_STATUS_CODE));
    }

    private String status(String kind, Integer header, Exception exception) {
        return response(kind, header, exception).getTag(TagConstants.HTTP_RESPONSE_STATUS_CODE);
    }

    private MockSpanAdapter response(String kind, Integer header, Exception exception) {
        Endpoint endpoint = endpoint("http://localhost:8080", "http://localhost:8080", null);
        exchange.setException(null);
        MockSpanAdapter answer = tags(kind, endpoint, () -> {
            if (header != null) {
                exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, header);
            }
            exchange.setException(exception);
        });
        if (header != null) {
            exchange.getMessage().removeHeader(Exchange.HTTP_RESPONSE_CODE);
        }
        return answer;
    }

    @Test
    public void testDefaultTagsAreWrittenInTheSameOrder() {
        // an OpenTelemetry SDK with a limit on the number of attributes drops the last ones
        List<String> keys = new ArrayList<>();
        MockSpanAdapter span = new MockSpanAdapter() {
            @Override
            public void setComponent(String component) {
                keys.add("component");
            }

            @Override
            public void setTag(String key, String value) {
                keys.add(key);
            }
        };

        Endpoint endpoint = endpoint("http://localhost:8080?q=1", "http://localhost:8080?q=1", null);
        Mockito.when(endpoint.toString()).thenReturn("http://localhost:8080?q=1");

        new HttpSpanDecorator().beforeTracingEvent(span, exchange, endpoint);

        assertEquals(List.of("component", "url.scheme", "exchangeId", "camel.uri", "url.path", "url.query",
                "server.address", "http.url", "http.method"), keys);
    }

    @Test
    public void testClientUrlIsEncoded() {
        exchange.getIn().setHeader(Exchange.HTTP_PATH, "red shoes");
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, "color=light blue&size=1%202");

        assertEquals("http://localhost:8080/red%20shoes?color=light%20blue&size=1%202",
                client("http://localhost:8080", "http://localhost:8080").getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testClientUrlIsNotTheUrlOfTheReceivedRequest() {
        exchange.getIn().setHeader(Exchange.HTTP_URL, "https://shop.example.com/orders");
        exchange.getIn().setHeader(Exchange.HTTP_URI, "/orders");

        assertEquals("http://localhost:8080/stock",
                client("http://localhost:8080/stock", "http://localhost:8080/stock").getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testClientUrlIsSanitized() {
        assertEquals("http://xxxxxx:xxxxxx@localhost:8080/stock?password=xxxxxx",
                client("http://localhost:8080/stock", "http://scott:tiger@localhost:8080/stock?password=secret")
                        .getTag(TagConstants.URL_FULL));
        // a token in the place of the user name
        exchange.getIn().setHeader(Exchange.HTTP_URI, "https://token@localhost:8443/stock?mail=me@acme.org");
        assertEquals("https://xxxxxx:xxxxxx@localhost:8443/stock?mail=me@acme.org",
                client("http://localhost:8080/stock", "http://localhost:8080/stock").getTag(TagConstants.URL_FULL));
        exchange.getIn().setHeader(Exchange.HTTP_URI, "https://localhost/me@acme.org");
        assertEquals("https://localhost/me@acme.org",
                client("http://localhost:8080/stock", "http://localhost:8080/stock").getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testAtSignInThePathIsNotAUserInfo() {
        exchange.getIn().setHeader(Exchange.HTTP_URL, "http://localhost:8080/users/me@acme.org");
        assertEquals("/users/me@acme.org", server().getTag(TagConstants.URL_PATH));

        for (String url : List.of("http://localhost:8080/users/me@acme.org", "http://[::1]:8080/users/me@acme.org",
                "http://localhost:8080?time=10:30&mail=me@acme.org", "http://localhost:8080")) {
            assertEquals(url, client("http://localhost", url).getTag(TagConstants.URL_FULL));
        }
        assertEquals("http://localhost:8080/users/me@acme.org?password=xxxxxx&sig=xxxxxx",
                client("http://localhost", "http://localhost:8080/users/me@acme.org?password=secret&sig=abc")
                        .getTag(TagConstants.URL_FULL));
        // a token in front of the host, and an at-sign in the path
        assertEquals("http://xxxxxx:xxxxxx@localhost:8080/users/me@acme.org",
                client("http://localhost", "http://token@localhost:8080/users/me@acme.org").getTag(TagConstants.URL_FULL));
        // a password that is a number, one with a slash, and one that looks like a query parameter
        assertEquals("http://xxxxxx:xxxxxx@localhost/stock",
                client("http://localhost", "http://scott:private&password=tiger@localhost/stock")
                        .getTag(TagConstants.URL_FULL));
        assertEquals("http://xxxxxx:xxxxxx@localhost:8080/stock",
                client("http://localhost", "http://scott:1234@localhost:8080/stock").getTag(TagConstants.URL_FULL));
        assertEquals("http://xxxxxx:xxxxxx@localhost:8080/stock",
                client("http://localhost", "http://scott:ti/ger@localhost:8080/stock").getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testSecretsOfSignedUrlsAreMasked() {
        String query = "sig=abc&X-Amz-Signature=def&item=1&design=2";
        String masked = "sig=xxxxxx&X-Amz-Signature=xxxxxx&item=1&design=2";
        exchange.getIn().setHeader(Exchange.HTTP_URL, "http://localhost:8080/files");
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, query);

        assertEquals(masked, server().getTag(TagConstants.URL_QUERY));
        assertEquals("http://localhost:8080/files?" + masked,
                client("http://localhost:8080/files", "http://localhost:8080/files").getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testServerUrl() {
        exchange.getIn().setHeader(Exchange.HTTP_URL, "https://shop.example.com/orders/7");
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, "a=b");

        MockSpanAdapter span = server();

        assertEquals("https", span.getTag(TagConstants.URL_SCHEME));
        assertEquals("/orders/7", span.getTag(TagConstants.URL_PATH));
        assertEquals("a=b", span.getTag(TagConstants.URL_QUERY));
        assertNull(span.getTag(TagConstants.URL_FULL));
        assertNull(span.getTag(TagConstants.HTTP_URL));
    }

    @Test
    public void testServerUrlThatHasTheQuery() {
        // as camel-platform-http-vertx sets it
        exchange.getIn().setHeader(Exchange.HTTP_URL, "http://localhost:8080?a=b%20c&token=secret");
        exchange.getIn().setHeader(Exchange.HTTP_QUERY, "a=b c&token=secret");

        MockSpanAdapter span = server();

        assertEquals("http", span.getTag(TagConstants.URL_SCHEME));
        assertEquals("/", span.getTag(TagConstants.URL_PATH));
        assertEquals("a=b%20c&token=xxxxxx", span.getTag(TagConstants.URL_QUERY));
    }

    @Test
    public void testServerUrlWithOnlyThePath() {
        exchange.getIn().setHeader(Exchange.HTTP_URI, "/orders/7");
        exchange.getIn().setHeader(Exchange.HTTP_RAW_QUERY, "password=secret");

        MockSpanAdapter span = server();

        // the scheme of the endpoint URI is not that of the request
        assertNull(span.getTag(TagConstants.URL_SCHEME));
        assertEquals("/orders/7", span.getTag(TagConstants.URL_PATH));
        assertEquals("password=xxxxxx", span.getTag(TagConstants.URL_QUERY));
    }

    @Test
    public void testServerWithoutUrl() {
        MockSpanAdapter span = server();

        assertNull(span.getTag(TagConstants.URL_SCHEME));
        assertNull(span.getTag(TagConstants.URL_PATH));
        assertNull(span.getTag(TagConstants.URL_QUERY));
        assertEquals("platform-http:/orders?httpMethodRestrict=GET", span.getTag("camel.uri"));
    }

    @Test
    public void testClientAddress() {
        assertClientAddress("http://localhost:8080/stock?q=1", "localhost", "8080");
        assertClientAddress("http://my_service:8080", "my_service", "8080");
        assertClientAddress("http://10.1.2.80?q=me@acme.org:1", "10.1.2.80", "80");
        // the default port of the scheme
        assertClientAddress("http://shop.example.com/stock", "shop.example.com", "80");
        assertClientAddress("https://shop.example.com", "shop.example.com", "443");
        assertClientAddress("https://shop.example.com:/stock", "shop.example.com", "443");
        // IPv6
        assertClientAddress("http://[::1]:8080/users/me@acme.org", "::1", "8080");
        assertClientAddress("https://[2001:db8::7]", "2001:db8::7", "443");
        assertClientAddress("http://[fe80::1%25en0]:8080", "fe80::1", "8080");
    }

    @Test
    public void testClientAddressHasNoUserInfo() {
        assertClientAddress("http://scott:tiger@localhost:8080/stock", "localhost", "8080");
        assertClientAddress("http://scott:1234@localhost/stock", "localhost", "80");
        assertClientAddress("https://token@[::1]/stock", "::1", "443");
        assertClientAddress("http://scott:ti@ger@localhost:8080", "localhost", "8080");
        assertClientAddress("http://scott:ti/ger@localhost:8080/stock", "localhost", "8080");
        assertClientAddress("http://scott:tiger@", null, null);
    }

    @Test
    public void testClientAddressThatIsNotAHost() {
        for (String url : List.of("http://{{stock.host}}:8080/stock", "http://${header.host}/stock",
                "http://localhost:{{port}}",
                "http://", "http:///stock", "http://:8080", "http://[::1", "http://a b", "http://localhost:123456")) {
            assertClientAddress(url, null, null);
        }
        // not a port
        assertClientAddress("http://localhost:99999", "localhost", null);
    }

    private void assertClientAddress(String url, String address, String port) {
        MockSpanAdapter span = client("http://endpoint", url);
        assertEquals(address, span.getTag(TagConstants.SERVER_ADDRESS), url);
        assertEquals(port, span.getTag(TagConstants.SERVER_PORT), url);
    }

    @Test
    public void testClientAddressIsThatOfTheUrlThatIsCalled() {
        exchange.getIn().setHeader(Exchange.HTTP_URI, "https://other/api");
        // of the request that the route has received
        exchange.getIn().setHeader("Host", "shop.example.com");
        exchange.getIn().setHeader("X-Forwarded-Host", "proxy.example.com");
        assertClientAddress("http://localhost:8080", "other", "443");

        // the endpoint does not use the header
        Endpoint endpoint = endpoint("http://localhost:8080", "http://localhost:8080", "bridgeEndpoint");
        MockSpanAdapter span = tags("CLIENT", endpoint);
        assertEquals("localhost", span.getTag(TagConstants.SERVER_ADDRESS));
        assertEquals("8080", span.getTag(TagConstants.SERVER_PORT));
    }

    @Test
    public void testClientAddressIsNotKnown() {
        // not the service URL
        MockSpanAdapter span = client("netty-http:localhost:8080", "http:localhost:8080");

        assertNull(span.getTag(TagConstants.SERVER_ADDRESS));
        assertNull(span.getTag(TagConstants.SERVER_PORT));
    }

    @Test
    public void testClientAddressOfAnEndpointWithAnEncodedIPv6Address() {
        // netty-http has no HTTP service URL
        MockSpanAdapter span = client("netty-http://http://%5B::1%5D:8080/stock", "tcp:[::1]:8080");

        assertEquals("http://[::1]:8080/stock", span.getTag(TagConstants.URL_FULL));
        assertEquals("::1", span.getTag(TagConstants.SERVER_ADDRESS));
        assertEquals("8080", span.getTag(TagConstants.SERVER_PORT));
    }

    @Test
    public void testClientSchemeInUpperCase() {
        exchange.getIn().setHeader(Exchange.HTTP_URI, "HTTPS://other/api");

        assertClientAddress("http://localhost:8080", "other", "443");
        assertEquals("https://other/api",
                client("http://localhost:8080", "http://localhost:8080").getTag(TagConstants.URL_FULL));
    }

    @Test
    public void testServerAddressIsTheHostOfTheRequest() {
        assertServerAddress(Map.of(Exchange.HTTP_URL, "https://shop.example.com:8443/orders"), "shop.example.com", "8443");
        assertServerAddress(Map.of(Exchange.HTTP_URL, "http://scott:tiger@localhost:8080"), "localhost", "8080");
        assertServerAddress(Map.of(Exchange.HTTP_URL, "http://[::1]:8080/users/me@acme.org"), "::1", "8080");
        // the port that the client has used is not known, as a proxy can have ended the TLS connection
        assertServerAddress(Map.of(Exchange.HTTP_URL, "http://shop.example.com/orders"), "shop.example.com", null);
        assertServerAddress(Map.of(), null, null);
        for (String url : List.of("/orders", "http:///orders", "http://[bad]:8443", "http://{{host}}:8080")) {
            assertServerAddress(Map.of(Exchange.HTTP_URL, url), null, null);
        }
    }

    @Test
    public void testServerAddressIsNotThatOfAParameter() {
        // the parameters of the request are message headers too
        assertServerAddress(Map.of(Exchange.HTTP_URL, "http://shop.example.com:8080/hosts/db1", "host", "db1",
                "X-Forwarded-Host", "other", "Forwarded", "host=other"), "shop.example.com", "8080");
        assertServerAddress(Map.of("Host", "db1:5432"), null, null);
        assertServerAddress(Map.of(Exchange.HTTP_URL, "http://shop.example.com:8080/hosts/db1", Exchange.HTTP_HOST, "db1"),
                "shop.example.com", "8080");
    }

    @Test
    public void testServerAddressOfNettyHttp() {
        assertNettyAddress("shop.example.com", "shop.example.com:9090", "shop.example.com", "9090");
        assertNettyAddress("[::1]", "[::1]:9090", "::1", "9090");
        assertNettyAddress("shop.example.com", "shop.example.com", "shop.example.com", null);
        // the host of the request line
        assertNettyAddress("SHOP.example.com", "shop.example.com:9090", "shop.example.com", "9090");
        // the message header is that of a parameter with this name, or has both values
        assertNettyAddress("shop.example.com", "db1:5432", "shop.example.com", null);
        assertNettyAddress("shop.example.com", List.of("shop.example.com:9090", "db1"), "shop.example.com", null);
        // no host in the request
        assertNettyAddress("0.0.0.0", "", null, null);
        // not a host
        assertNettyAddress("scott", "scott:tiger@localhost", null, null);
        assertNettyAddress("shop:123", "shop:123:456", null, null);
        // not in the message
        assertServerAddress("netty-http", Map.of(Exchange.HTTP_URL, "http://0.0.0.0:8080/orders", Exchange.HTTP_HOST, "scott"),
                null, null);
    }

    private void assertNettyAddress(String host, Object header, String address, String port) {
        // the URL has the host and port that the endpoint is bound to
        assertServerAddress("netty-http",
                Map.of(Exchange.HTTP_URL, "http://0.0.0.0:8080/orders", Exchange.HTTP_HOST, host, "Host", header), address,
                port);
    }

    private void assertServerAddress(Map<String, Object> headers, String address, String port) {
        assertServerAddress("platform-http", headers, address, port);
    }

    private void assertServerAddress(String component, Map<String, Object> headers, String address, String port) {
        exchange.getIn().removeHeaders("*");
        headers.forEach(exchange.getIn()::setHeader);
        MockSpanAdapter span = server(component);
        assertEquals(address, span.getTag(TagConstants.SERVER_ADDRESS));
        assertEquals(port, span.getTag(TagConstants.SERVER_PORT));
    }

    @Test
    public void testErrorType() {
        assertNull(errorType("CLIENT", 200, null));
        assertNull(errorType("CLIENT", 302, null));
        assertEquals("404", errorType("CLIENT", 404, null));
        assertEquals("503", errorType("CLIENT", 503, null));
        assertNull(errorType("CLIENT", 600, null));
        assertNull(errorType("CLIENT", null, null));

        assertNull(errorType("SERVER", 200, null));
        // an error of the client
        assertNull(errorType("SERVER", 404, null));
        assertEquals("503", errorType("SERVER", 503, null));
        assertNull(errorType("SERVER", 600, null));
        assertNull(errorType("SERVER", null, null));
    }

    @Test
    public void testError() {
        assertNull(error("CLIENT", 200, null));
        assertNull(error("CLIENT", 302, null));
        assertEquals("true", error("CLIENT", 404, null));
        assertEquals("true", error("CLIENT", 503, null));
        assertNull(error("CLIENT", null, null));

        assertNull(error("SERVER", 200, null));
        // an error of the client
        assertNull(error("SERVER", 404, null));
        assertEquals("true", error("SERVER", 503, null));
        assertNull(error("SERVER", null, null));

        for (String kind : List.of("CLIENT", "SERVER")) {
            assertEquals("true", error(kind, null, new IllegalStateException("Forced")));
        }
    }

    @Test
    public void testErrorTypeIsNotThatOfAnEarlierCall() {
        // still on the message after the call, as with variableReceive
        exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 503);

        assertNull(errorType("CLIENT", null, null));
        assertNull(error("CLIENT", null, null));
    }

    @Test
    public void testStatusCodeThatIsTheSameObject() {
        // camel-http uses one object for all responses with this code
        Integer ok = 200;
        exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, ok);

        assertEquals("200", status("CLIENT", ok, null));
    }

    @Test
    public void testErrorTypeOfAnException() {
        String type = IllegalStateException.class.getName();
        for (String kind : List.of("CLIENT", "SERVER")) {
            assertEquals(type, errorType(kind, null, new IllegalStateException("Forced")));
            assertEquals(type, errorType(kind, 503, new IllegalStateException("Forced")));
            assertEquals("404",
                    errorType(kind, 503, new HttpOperationFailedException(null, 404, null, null, null, null)));
        }
    }

    private String errorType(String kind, Integer header, Exception exception) {
        return response(kind, header, exception).getTag(TagConstants.ERROR_TYPE);
    }

    private String error(String kind, Integer header, Exception exception) {
        return response(kind, header, exception).getTag(TagConstants.ERROR);
    }

    @Test
    public void testMethod() {
        assertMethod("GET", "GET", null);
        assertMethod("QUERY", "QUERY", null);
        assertMethod("post", "POST", "post");
        assertMethod("PURGE", "_OTHER", "PURGE");
    }

    private void assertMethod(String header, String method, String original) {
        exchange.getIn().setHeader(Exchange.HTTP_METHOD, header);
        MockSpanAdapter span = server();
        assertEquals(method, span.getTag(TagConstants.HTTP_REQUEST_METHOD));
        assertEquals(original, span.getTag(TagConstants.HTTP_REQUEST_METHOD_ORIGINAL));
    }

    private MockSpanAdapter client(String uri, String serviceUrl) {
        return tags("CLIENT", endpoint(uri, serviceUrl, null));
    }

    private String clientUrl(String component, Endpoint endpoint) {
        return client(component, endpoint).getTag(TagConstants.URL_FULL);
    }

    private String clientMethod(String component, Endpoint endpoint) {
        return client(component, endpoint).getTag(TagConstants.HTTP_REQUEST_METHOD);
    }

    private MockSpanAdapter client(String component, Endpoint endpoint) {
        Component mock = endpoint.getComponent();
        Mockito.when(mock.getDefaultName()).thenReturn(component);
        return tags("CLIENT", endpoint);
    }

    private static Endpoint endpoint(String uri, String serviceUrl, String enabledOption) {
        return endpoint(uri, serviceUrl, enabledOption, true);
    }

    private static Endpoint endpoint(String uri, String serviceUrl, String option, Object value) {
        DefaultEndpoint endpoint = Mockito.mock(DefaultEndpoint.class,
                Mockito.withSettings().extraInterfaces(EndpointServiceLocation.class));
        Mockito.when(endpoint.getEndpointUri()).thenReturn(uri);
        Mockito.when(((EndpointServiceLocation) endpoint).getServiceUrl()).thenReturn(serviceUrl);
        PropertyConfigurer configurer = Mockito.mock(PropertyConfigurer.class,
                Mockito.withSettings().extraInterfaces(PropertyConfigurerGetter.class));
        Mockito.when(((PropertyConfigurerGetter) configurer).getOptionValue(endpoint, option, true)).thenReturn(value);
        Component component = Mockito.mock(Component.class);
        Mockito.when(component.getEndpointPropertyConfigurer()).thenReturn(configurer);
        Mockito.when(endpoint.getComponent()).thenReturn(component);
        return endpoint;
    }

    private MockSpanAdapter server() {
        return server("platform-http");
    }

    private MockSpanAdapter server(String name) {
        String uri = "platform-http:/orders?httpMethodRestrict=GET";
        Endpoint endpoint = Mockito.mock(Endpoint.class, uri);
        Mockito.when(endpoint.getEndpointUri()).thenReturn(uri);
        Component component = Mockito.mock(Component.class);
        Mockito.when(component.getDefaultName()).thenReturn(name);
        Mockito.when(endpoint.getComponent()).thenReturn(component);
        return tags("SERVER", endpoint);
    }

    private MockSpanAdapter tags(String kind, Endpoint endpoint) {
        return tags(kind, endpoint, () -> {
        });
    }

    private MockSpanAdapter tags(String kind, Endpoint endpoint, Runnable processing) {
        MockSpanAdapter answer = new MockSpanAdapter();
        Span span = new StableConventionsSpan(answer, kind, Set.of(SemanticConvention.HTTP));
        HttpSpanDecorator decorator = new HttpSpanDecorator();
        decorator.beforeTracingEvent(span, exchange, endpoint);
        processing.run();
        decorator.afterTracingEvent(span, exchange);
        return answer;
    }

}
