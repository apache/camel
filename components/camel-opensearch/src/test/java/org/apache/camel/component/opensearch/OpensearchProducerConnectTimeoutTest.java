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
package org.apache.camel.component.opensearch;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.opensearch.client.Request;
import org.opensearch.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * connectionTimeout must be applied to plain HTTP connections too: a silently ignored timeout leaves the HttpClient
 * default of 3 minutes.
 */
class OpensearchProducerConnectTimeoutTest {

    // non-routable (RFC 5737 TEST-NET-1): the SYN is never answered
    private static final String BLACK_HOLE = "192.0.2.1:81";
    // above the 1 s default that RestClientBuilder seeds in its RequestConfig, so that a dropped option is detected
    private static final int CONNECT_TIMEOUT_MS = 2500;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void connectionTimeoutIsAppliedWithoutSsl() throws Exception {
        assertConnectTimeout(false);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void connectionTimeoutIsAppliedWithSsl() throws Exception {
        assertConnectTimeout(true);
    }

    private static boolean hasConnectTimeout(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof ConnectTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private void assertConnectTimeout(boolean ssl) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            OpensearchComponent component = new OpensearchComponent(context);
            component.setHostAddresses(BLACK_HOLE);
            component.setConnectionTimeout(CONNECT_TIMEOUT_MS);
            component.setEnableSSL(ssl);
            context.addComponent("opensearch", component);
            context.start();

            Endpoint endpoint = context.getEndpoint("opensearch:test-cluster?operation=Ping");
            OpensearchProducer producer = (OpensearchProducer) endpoint.createProducer();
            try (RestClient client = producer.createClient()) {
                IOException failure = null;
                long start = System.nanoTime();
                try {
                    client.performRequest(new Request("GET", "/"));
                } catch (IOException e) {
                    failure = e;
                }
                assertInstanceOf(IOException.class, failure, "the request to a black hole must fail");
                // a sandbox without a route fails at once with another error: nothing to verify there
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                assumeTrue(hasConnectTimeout(failure), "no black hole available: " + failure);
                // a timeout cannot fire before it is due, so this holds on a loaded machine too
                assertTrue(elapsedMs >= CONNECT_TIMEOUT_MS - 200,
                        "connect timed out after " + elapsedMs + " ms, configured " + CONNECT_TIMEOUT_MS + " ms");
            }
        }
    }
}
