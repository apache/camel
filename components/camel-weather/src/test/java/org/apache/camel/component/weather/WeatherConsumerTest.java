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
package org.apache.camel.component.weather;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.BindToRegistry;
import org.apache.camel.spi.ScheduledPollConsumerScheduler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link WeatherConsumer} query initialization and lifecycle behavior.
 */
class WeatherConsumerTest extends CamelTestSupport {

    private static final String APPID = "test-api-key";

    private final List<String> requestedUris = new CopyOnWriteArrayList<>();

    @BindToRegistry("http")
    private final CloseableHttpClient httpClient = createHttpClient();

    @Test
    void queryIsInitializedBeforeSchedulerStarts() throws Exception {
        WeatherEndpoint endpoint = context.getEndpoint(
                "weather:custom?location=London&appid=" + APPID + "&httpClient=#http", WeatherEndpoint.class);
        AtomicBoolean polledOnSchedulerStart = new AtomicBoolean();

        WeatherConsumer consumer = new WeatherConsumer(endpoint, exchange -> {
        });

        ScheduledPollConsumerScheduler scheduler = mock(ScheduledPollConsumerScheduler.class);
        doAnswer(invocation -> {
            // Verify that calling poll() during scheduler start sees a fully initialized query
            int polled = consumer.poll();
            assertEquals(1, polled);
            polledOnSchedulerStart.set(true);
            return null;
        }).when(scheduler).startScheduler();

        consumer.setScheduler(scheduler);
        consumer.start();

        assertTrue(polledOnSchedulerStart.get(), "Consumer should have successfully polled during scheduler start");
        assertFalse(requestedUris.isEmpty(), "An HTTP request should have been executed");
        String requestedUri = requestedUris.get(0);
        assertTrue(requestedUri.contains("q=London"), requestedUri);
        assertTrue(requestedUri.contains("&APPID=" + APPID), requestedUri);

        consumer.stop();
    }

    private CloseableHttpClient createHttpClient() {
        try {
            CloseableHttpClient client = mock(CloseableHttpClient.class);
            when(client.execute(any(HttpGet.class), any(HttpClientResponseHandler.class))).thenAnswer(invocation -> {
                HttpGet request = invocation.getArgument(0);
                requestedUris.add(request.getRequestUri());
                BasicClassicHttpResponse response = new BasicClassicHttpResponse(HttpStatus.SC_OK);
                response.setEntity(new StringEntity("{}"));
                HttpClientResponseHandler<?> handler = invocation.getArgument(1);
                return handler.handleResponse(response);
            });
            return client;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
