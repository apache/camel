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
package org.apache.camel.component.workday;

import org.apache.camel.Producer;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.hc.client5.http.HttpRoute;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.core5.http.HttpHost;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class WorkdayEndpointLifecycleTest extends CamelTestSupport {

    private static final String URI = "workday:report:/ISU_Camel/Custom_Report_Employees?host=impl.workday.com&tenant=camel"
                                      + "&clientId=f7014d38-99d2-4969-b740-b5b62db6b46a"
                                      + "&clientSecret=7dbaf280-3cea-11ea-b77f-2e728ce88125&tokenRefresh=88689ab63cda";

    @Test
    public void defaultPoolIsClosedWhenEndpointStops() throws Exception {
        WorkdayEndpoint endpoint = context.getEndpoint(URI, WorkdayEndpoint.class);
        PoolingHttpClientConnectionManager pool = endpoint.getWorkdayConfiguration().getHttpConnectionManager();
        assertNotNull(pool);
        assertDoesNotThrow(() -> lease(pool));

        endpoint.stop();

        assertNull(endpoint.getWorkdayConfiguration().getHttpConnectionManager());
        assertThrows(IllegalStateException.class, () -> lease(pool));

        // a restarted endpoint has a new pool
        endpoint.start();
        PoolingHttpClientConnectionManager newPool = endpoint.getWorkdayConfiguration().getHttpConnectionManager();
        assertNotNull(newPool);
        assertNotSame(pool, newPool);
        assertDoesNotThrow(() -> lease(newPool));
    }

    @Test
    public void customPoolIsNotClosedWhenEndpointStops() throws Exception {
        PoolingHttpClientConnectionManager custom = new PoolingHttpClientConnectionManager();
        try {
            context.getRegistry().bind("myPool", custom);
            WorkdayEndpoint endpoint = context.getEndpoint(URI + "&httpConnectionManager=#myPool", WorkdayEndpoint.class);
            assertSame(custom, endpoint.getWorkdayConfiguration().getHttpConnectionManager());

            endpoint.stop();

            assertSame(custom, endpoint.getWorkdayConfiguration().getHttpConnectionManager());
            assertDoesNotThrow(() -> lease(custom));
        } finally {
            custom.close();
        }
    }

    @Test
    public void stoppingProducerDoesNotClosePool() throws Exception {
        WorkdayEndpoint endpoint = context.getEndpoint(URI, WorkdayEndpoint.class);
        PoolingHttpClientConnectionManager pool = endpoint.getWorkdayConfiguration().getHttpConnectionManager();

        Producer producer = endpoint.createProducer();
        producer.start();
        producer.stop();

        // the producer closes its client, but the pool belongs to the endpoint
        assertDoesNotThrow(() -> lease(pool));
    }

    private static void lease(PoolingHttpClientConnectionManager pool) {
        pool.lease("test", new HttpRoute(new HttpHost("https", "impl.workday.com", 443)), null).cancel();
    }
}
