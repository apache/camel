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

import java.net.Proxy;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.FieldNamingPolicy;
import com.google.maps.GeoApiContext;
import com.google.maps.PendingResult;
import com.google.maps.internal.ApiResponse;
import com.google.maps.internal.ExceptionsAllowedToRetry;
import com.google.maps.metrics.RequestMetrics;
import org.apache.camel.CamelContext;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Google producer shuts down the GeoApiContext that the endpoint creates for it when it stops, so the threads of
 * its HTTP client and rate limiter do not leak. A GeoApiContext set on the component belongs to the user: the producer
 * uses it, and does not shut it down.
 */
public class GeoCoderGeoApiContextShutdownTest {

    private final AtomicInteger created = new AtomicInteger();
    private final AtomicInteger shutdowns = new AtomicInteger();

    @Test
    public void testEndpointGeoApiContextIsShutDownWhenProducerStops() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            GeoCoderComponent component = context.getComponent("geocoder", GeoCoderComponent.class);
            // the endpoint creates the context, as it does when the component has none, but with a recording handler
            GeoCoderEndpoint endpoint = new GeoCoderEndpoint("geocoder:address:Paris", component) {
                @Override
                protected GeoApiContext createGeoApiContext() {
                    return new GeoApiContext.Builder(new RecordingRequestHandlerBuilder()).apiKey("AIzaTest").build();
                }
            };
            endpoint.setAddress("Paris");
            Producer producer = endpoint.createProducer();
            assertThat(producer).isInstanceOf(GeoCoderGoogleProducer.class);

            producer.start();
            assertThat(created).hasValue(1);
            assertThat(shutdowns).hasValue(0);

            producer.stop();
            assertThat(shutdowns).hasValue(1);

            // a restart creates a new context, which the next stop shuts down as well
            producer.start();
            assertThat(created).hasValue(2);
            producer.stop();
            assertThat(shutdowns).hasValue(2);
        }
    }

    @Test
    public void testComponentGeoApiContextIsNotShutDown() throws Exception {
        GeoApiContext geoApiContext = new GeoApiContext.Builder(new RecordingRequestHandlerBuilder())
                .apiKey("AIzaTest")
                .build();

        try (CamelContext context = new DefaultCamelContext()) {
            context.getComponent("geocoder", GeoCoderComponent.class).setGeoApiContext(geoApiContext);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("geocoder").to("geocoder:address:Paris");
                }
            });
            context.start();

            context.getRouteController().stopRoute("geocoder");
            assertThat(shutdowns).hasValue(0);
        }
        assertThat(shutdowns).hasValue(0);

        geoApiContext.shutdown();
        assertThat(shutdowns).hasValue(1);
    }

    private final class RecordingRequestHandlerBuilder implements GeoApiContext.RequestHandler.Builder {

        @Override
        public GeoApiContext.RequestHandler.Builder connectTimeout(long timeout, TimeUnit unit) {
            return this;
        }

        @Override
        public GeoApiContext.RequestHandler.Builder readTimeout(long timeout, TimeUnit unit) {
            return this;
        }

        @Override
        public GeoApiContext.RequestHandler.Builder writeTimeout(long timeout, TimeUnit unit) {
            return this;
        }

        @Override
        public GeoApiContext.RequestHandler.Builder queriesPerSecond(int maxQps) {
            return this;
        }

        @Override
        public GeoApiContext.RequestHandler.Builder proxy(Proxy proxy) {
            return this;
        }

        @Override
        public GeoApiContext.RequestHandler.Builder proxyAuthentication(String proxyUserName, String proxyUserPassword) {
            return this;
        }

        @Override
        public GeoApiContext.RequestHandler build() {
            created.incrementAndGet();
            return new GeoApiContext.RequestHandler() {
                @Override
                public <T, R extends ApiResponse<T>> PendingResult<T> handle(
                        String hostName, String url, Map<String, String> headers, Class<R> clazz,
                        FieldNamingPolicy fieldNamingPolicy, long errorTimeout, Integer maxRetries,
                        ExceptionsAllowedToRetry exceptionsAllowedToRetry, RequestMetrics metrics) {
                    throw new UnsupportedOperationException("The test sends no request");
                }

                @Override
                public <T, R extends ApiResponse<T>> PendingResult<T> handlePost(
                        String hostName, String url, String payload, Map<String, String> headers, Class<R> clazz,
                        FieldNamingPolicy fieldNamingPolicy, long errorTimeout, Integer maxRetries,
                        ExceptionsAllowedToRetry exceptionsAllowedToRetry, RequestMetrics metrics) {
                    throw new UnsupportedOperationException("The test sends no request");
                }

                @Override
                public void shutdown() {
                    shutdowns.incrementAndGet();
                }
            };
        }
    }
}
