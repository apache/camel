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
package org.apache.camel.component.cxf.jaxrs;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

import org.apache.camel.AsyncCallback;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangeTimedOutException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * When the route is slower than the continuationTimeout, the error must name that option: the caller or the log
 * otherwise only shows a number of milliseconds, which does not tell which timeout to change.
 */
class CxfRsConsumerContinuationTimeoutTest extends CamelTestSupport {
    private static AvailablePortFinder.Port port;

    @BindToRegistry("timeoutMapper")
    private final TimeoutExceptionMapper timeoutMapper = new TimeoutExceptionMapper();

    // holds the exchange until the test has received the timeout response
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeAll
    static void allocatePorts() {
        port = AvailablePortFinder.find();
    }

    @AfterAll
    static void releasePorts() {
        if (port != null) {
            port.release();
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                ExecutorService pool = getContext().getExecutorServiceManager().newSingleThreadExecutor(this, "slow");

                from("cxfrs://http://localhost:" + port.getPort() + "/CxfRsConsumerContinuationTimeoutTest/rest"
                     + "?resourceClasses=org.apache.camel.component.cxf.jaxrs.testbean.CustomerService"
                     + "&continuationTimeout=1000&providers=#timeoutMapper")
                        .process(new AsyncProcessorSupport() {
                            @Override
                            public boolean process(Exchange exchange, AsyncCallback callback) {
                                pool.submit(() -> {
                                    try {
                                        release.await(30, TimeUnit.SECONDS);
                                    } catch (InterruptedException e) {
                                        Thread.currentThread().interrupt();
                                    } finally {
                                        callback.done(false);
                                    }
                                });
                                return false;
                            }
                        });
            }
        };
    }

    @Test
    void testTimeoutNamesTheOption() throws Exception {
        String url = "http://localhost:" + port.getPort()
                     + "/CxfRsConsumerContinuationTimeoutTest/rest/customerservice/customers/123";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).GET().build();
        HttpResponse<String> response;
        try {
            response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        } finally {
            release.countDown();
        }

        assertEquals(504, response.statusCode());
        assertTrue(response.body().contains(
                "The OUT message was not received within: 1000 millis due to the continuationTimeout of the cxfrs consumer:"
                                            + " set continuationTimeout on the endpoint (0 for no timeout)"),
                response.body());
    }

    public static class TimeoutExceptionMapper implements ExceptionMapper<ExchangeTimedOutException> {
        @Override
        public Response toResponse(ExchangeTimedOutException exception) {
            return Response.status(Response.Status.GATEWAY_TIMEOUT).type("text/plain").entity(exception.getMessage())
                    .build();
        }
    }
}
