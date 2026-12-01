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
package org.apache.camel.component.dataset;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;

/**
 * Regression test for CAMEL-27868: DataSetEndpoint.waitForCompleteLatch() with minRate &gt; 0 used to overwrite the
 * message-count snapshot with the delta on each iteration, causing an infinite busy-spin once all messages had been
 * delivered and the latch reached zero.
 */
class DataSetMinRateTest extends ContextTestSupport {

    private final SimpleDataSet dataSet = new SimpleDataSet(5);

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry registry = super.createCamelRegistry();
        registry.bind("foo", dataSet);
        return registry;
    }

    /**
     * Verifies that assertMockEndpointsSatisfied() terminates within a reasonable time when minRate is set and all
     * messages have been received. Before the fix, the snapshot variable 'count' was overwritten with the delta on
     * every iteration, so after messages stopped arriving the loop never exited.
     */
    @Test
    void testMinRateTerminatesWhenAllMessagesReceived() throws Exception {
        // Before the fix this would hang indefinitely; assertMockEndpointsSatisfied() has a
        // built-in timeout so the test self-terminates even when the bug is present
        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // minRate=1 triggered the infinite loop when all 5 messages were already received
                from("dataset:foo?initialDelay=0&minRate=1").to("direct:foo");
                from("direct:foo").to("dataset:foo?initialDelay=0&minRate=1");
            }
        };
    }
}
