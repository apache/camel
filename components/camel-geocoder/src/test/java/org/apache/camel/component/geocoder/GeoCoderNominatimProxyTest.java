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
package org.apache.camel.component.geocoder;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Nominatim producer sends its requests through the proxy of the proxyHost and proxyPort options. The local server
 * acts as the proxy: the Nominatim host does not exist, so a request that does not go through the proxy fails.
 */
public class GeoCoderNominatimProxyTest {

    private static final String CREDENTIALS = "Basic "
                                              + Base64.getEncoder()
                                                      .encodeToString("scott:tiger".getBytes(StandardCharsets.UTF_8));

    private final List<URI> requests = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private volatile boolean requireAuth;
    private HttpServer proxy;
    private byte[] answer;

    @BeforeEach
    public void startProxy() throws Exception {
        try (InputStream is = getClass().getResourceAsStream("/nominatim/reverse-sevilla.json")) {
            answer = is.readAllBytes();
        }
        proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        proxy.createContext("/", this::handle);
        proxy.start();
    }

    @AfterEach
    public void stopProxy() {
        if (proxy != null) {
            proxy.stop(0);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        requests.add(exchange.getRequestURI());
        String authorization = exchange.getRequestHeaders().getFirst("Proxy-Authorization");
        if (authorization != null) {
            authorizations.add(authorization);
        }
        if (requireAuth && !CREDENTIALS.equals(authorization)) {
            exchange.getResponseHeaders().add("Proxy-Authenticate", "Basic realm=\"proxy\"");
            exchange.sendResponseHeaders(407, -1);
            exchange.close();
            return;
        }
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(200, answer.length);
        try (OutputStream body = exchange.getResponseBody()) {
            body.write(answer);
        }
    }

    @Test
    public void testRequestGoesThroughProxy() throws Exception {
        Exchange result = lookup("");

        assertThat(result.getIn().getHeader(GeoCoderConstants.STATUS)).isEqualTo(GeocoderStatus.OK);
        assertThat(result.getIn().getHeader(GeoCoderConstants.CITY)).isEqualTo("Sevilla");
        assertThat(requests).hasSize(1);
        // a request to a proxy has the absolute URI of the target
        assertThat(requests.get(0).getHost()).isEqualTo("nominatim.invalid");
        assertThat(requests.get(0).getPath()).isEqualTo("/reverse");
        assertThat(authorizations).isEmpty();
    }

    @Test
    public void testBasicProxyAuthentication() throws Exception {
        requireAuth = true;

        Exchange result = lookup("&proxyAuthMethod=Basic&proxyAuthUsername=scott&proxyAuthPassword=tiger");

        assertThat(result.getIn().getHeader(GeoCoderConstants.STATUS)).isEqualTo(GeocoderStatus.OK);
        // the client answers the 407 challenge of the proxy with the Basic credentials
        assertThat(requests).hasSize(2);
        assertThat(authorizations).containsExactly(CREDENTIALS);
    }

    private Exchange lookup(String auth) throws Exception {
        String uri = "geocoder:latlng:37.38619,-5.99255?type=NOMINATIM&serverUrl=http://nominatim.invalid"
                     + "&proxyHost=127.0.0.1&proxyPort=" + proxy.getAddress().getPort() + auth;
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").to(uri);
                }
            });
            context.start();
            ProducerTemplate template = context.createProducerTemplate();
            return template.request("direct:start", e -> e.getIn().setBody("Test"));
        }
    }
}
