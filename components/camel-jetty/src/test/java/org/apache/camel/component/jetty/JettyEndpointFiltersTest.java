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
package org.apache.camel.component.jetty;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The filters of a jetty endpoint run once for each request the endpoint serves, the same way the request is routed to
 * the endpoint.
 */
public class JettyEndpointFiltersTest extends BaseJettyTest {

    @BindToRegistry("markerFilter")
    private final MarkerFilter markerFilter = new MarkerFilter("Marker");

    @BindToRegistry("swapFilter")
    private final MarkerFilter swapFilter = new MarkerFilter("Swap");

    @BindToRegistry("markerMultipartFilter")
    private final MarkerFilter markerMultipartFilter = new MarkerFilter("Multipart");

    @Test
    public void filterAppliesToPath() throws Exception {
        assertResponse(new HttpGet(url("/filtered")), "filtered", "Marker", 1);
    }

    @Test
    public void filterAppliesToPathInOtherCase() throws Exception {
        assertResponse(new HttpGet(url("/FILTERED")), "filtered", "Marker", 1);
        assertResponse(new HttpGet(url("/Filtered")), "filtered", "Marker", 1);
    }

    @Test
    public void filterAppliesToPathWithTrailingSlash() throws Exception {
        assertResponse(new HttpGet(url("/filtered/")), "filtered", "Marker", 1);
    }

    @Test
    public void filterAppliesToPathsBelowWithMatchOnUriPrefix() throws Exception {
        assertResponse(new HttpGet(url("/below")), "below", "Marker", 1);
        assertResponse(new HttpGet(url("/below/sub")), "below", "Marker", 1);
        assertResponse(new HttpGet(url("/BELOW/sub")), "below", "Marker", 1);
    }

    @Test
    public void filterAppliesToRestPathTemplate() throws Exception {
        assertResponse(new HttpGet(url("/shop/orders/123")), "order 123", "Marker", 1);
    }

    @Test
    public void filterDoesNotApplyToOtherEndpoint() throws Exception {
        assertResponse(new HttpGet(url("/plain")), "plain", "Marker", 0);
    }

    @Test
    public void filterRunsOncePerRequestWithTwoVerbsOnOnePath() throws Exception {
        assertResponse(new HttpGet(url("/verbs")), "get", "Marker", 1);
        HttpPost post = new HttpPost(url("/verbs"));
        post.setEntity(new StringEntity("hello"));
        assertResponse(post, "post", "Marker", 1);
    }

    @Test
    public void multipartFilterAppliesToPathInOtherCase() throws Exception {
        assertResponse(new HttpGet(url("/UPLOAD")), "upload", "Multipart", 1);
    }

    @Test
    public void filterRunsOnceAfterRouteRestart() throws Exception {
        context.getRouteController().stopRoute("swap");
        context.getRouteController().startRoute("swap");

        assertResponse(new HttpGet(url("/swap")), "swap", "Swap", 1);
    }

    @Test
    public void filterIsRemovedWithItsRoute() throws Exception {
        assertResponse(new HttpGet(url("/swap")), "swap", "Swap", 1);
        assertEquals(1, swapFilter.initialized.get());

        context.getRouteController().stopRoute("swap");
        context.removeRoute("swap");
        assertEquals(1, swapFilter.destroyed.get());

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("jetty:http://localhost:{{port}}/swap").setBody(constant("no filters"));
            }
        });

        assertResponse(new HttpGet(url("/swap")), "no filters", "Swap", 0);
    }

    @Test
    public void sharedFilterIsInitializedOnce() {
        assertEquals(1, markerFilter.initialized.get());
        assertEquals(0, markerFilter.destroyed.get());
    }

    private String url(String path) {
        return "http://localhost:" + getPort() + path;
    }

    private static void assertResponse(HttpUriRequestBase request, String body, String header, int headerCount)
            throws IOException {
        try (CloseableHttpClient client = HttpClients.createDefault()) {
            client.execute(request, response -> {
                assertEquals(200, response.getCode(), "Status of " + request);
                assertEquals(body, EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8), "Body of " + request);
                assertEquals(headerCount, response.getHeaders(header).length,
                        "Number of " + header + " headers of " + request);
                return null;
            });
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().component("jetty").host("localhost").port(getPort())
                        .endpointProperty("filters", "#markerFilter");
                rest("/shop").get("/orders/{id}").to("direct:order");
                from("direct:order").setBody(simple("order ${header.id}"));

                from("jetty:http://localhost:{{port}}/filtered?filters=#markerFilter").setBody(constant("filtered"));
                from("jetty:http://localhost:{{port}}/below?matchOnUriPrefix=true&filters=#markerFilter")
                        .setBody(constant("below"));
                from("jetty:http://localhost:{{port}}/plain").setBody(constant("plain"));
                from("jetty:http://localhost:{{port}}/verbs?httpMethodRestrict=GET&filters=#markerFilter")
                        .setBody(constant("get"));
                from("jetty:http://localhost:{{port}}/verbs?httpMethodRestrict=POST&filters=#markerFilter")
                        .setBody(constant("post"));
                from("jetty:http://localhost:{{port}}/upload?multipartFilter=#markerMultipartFilter")
                        .setBody(constant("upload"));
                from("jetty:http://localhost:{{port}}/swap?filters=#swapFilter").routeId("swap")
                        .setBody(constant("swap"));
            }
        };
    }

    /**
     * Adds a response header for each time it runs.
     */
    private static final class MarkerFilter implements Filter {
        private final String header;
        private final AtomicInteger initialized = new AtomicInteger();
        private final AtomicInteger destroyed = new AtomicInteger();

        private MarkerFilter(String header) {
            this.header = header;
        }

        @Override
        public void init(FilterConfig filterConfig) {
            initialized.incrementAndGet();
        }

        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            ((HttpServletResponse) response).addHeader(header, "true");
            chain.doFilter(request, response);
        }

        @Override
        public void destroy() {
            destroyed.incrementAndGet();
        }
    }
}
