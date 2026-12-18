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
package org.apache.camel.component.a2a;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.async.methods.SimpleHttpRequest;
import org.apache.hc.client5.http.async.methods.SimpleRequestBuilder;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient;
import org.apache.hc.core5.util.Timeout;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The connectTimeout option must reach the push webhook client: a silently ignored timeout leaves the HttpClient
 * default of 3 minutes, so a webhook on a black-holed address would hold a dispatcher thread that long.
 */
class A2APushWebhookConnectTimeoutTest {

    // non-routable (RFC 5737 TEST-NET-1): the SYN is never answered
    private static final String BLACK_HOLE = "http://192.0.2.1:81/webhook";

    @Test
    void connectTimeoutOptionIsAppliedToPushWebhookClient() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            A2AConfiguration configuration = new A2AConfiguration();
            configuration.setConnectTimeout(500);
            A2AComponent component = new A2AComponent();
            component.setCamelContext(context);
            A2AEndpoint endpoint = new A2AEndpoint("a2a:test", component, configuration);
            endpoint.setCamelContext(context);

            try (CloseableHttpAsyncClient client = endpoint.createPushWebhookHttpClient()) {
                client.start();
                // a per-request config, as PushNotificationDispatcher sets one: it replaces the client default
                // RequestConfig, so only a connect timeout on the ConnectionConfig survives it
                SimpleHttpRequest request = SimpleRequestBuilder.post(BLACK_HOLE)
                        .setRequestConfig(RequestConfig.custom().setResponseTimeout(Timeout.ofSeconds(10)).build())
                        .build();

                Throwable failure = catchThrowable(() -> client.execute(request, null).get(30, TimeUnit.SECONDS));

                assertThat(failure).isInstanceOf(ExecutionException.class);
                // a sandbox without a route fails at once with another error: nothing to verify there
                assumeTrue(failure.getCause() instanceof ConnectTimeoutException,
                        "no black hole available: " + failure.getCause());
                // reached only if the 500 ms applied: the 30 s get() would have failed with a TimeoutException
                assertThat(failure.getCause()).hasMessageContaining("500");
            }
        }
    }
}
