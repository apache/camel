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
import org.junit.jupiter.api.Timeout;

/**
 * Regression test for CAMEL-27868: DataSetEndpoint.waitForCompleteLatch() with minRate &gt; 0 used to overwrite the
 * message-count snapshot with the delta on each iteration, causing an infinite busy-spin once all messages had been
 * delivered and the latch reached zero.
 * <p>
 * The dataset is large enough and the produce delay slow enough that the initial resultWaitTime elapses before all
 * messages arrive, forcing the minRate loop to execute. With the old code that loop would spin forever; with the fix it
 * exits once the per-second delta drops below minRate.
 */
@Timeout(30)
class DataSetMinRateTest extends ContextTestSupport {

    // 200 messages at 10 ms each take ~2 s to deliver; resultWaitTime=100 ms ensures
    // the initial latch wait expires before all messages have arrived, so the minRate
    // loop is actually exercised. minRate=1 is sufficient to trigger the original
    // infinite-spin bug (the alternating delta stays >= 1) while giving CI a generous
    // margin on loaded machines (minRate=10 could exit the loop early if a GC pause
    // drops a 1s window below 10 messages, causing a spurious count assertion failure).
    private final SimpleDataSet dataSet = new SimpleDataSet(200);

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry registry = super.createCamelRegistry();
        registry.bind("foo", dataSet);
        return registry;
    }

    /**
     * Verifies that assertIsSatisfied() terminates once all messages have been received, even when minRate is set.
     * Before the fix the snapshot variable {@code count} was overwritten with the delta on every iteration, so after
     * messages stopped arriving the loop never exited. The {@code @Timeout(30)} annotation causes the test to fail
     * (instead of hanging the fork) if the bug is re-introduced.
     */
    @Test
    void testMinRateTerminatesWhenAllMessagesReceived() throws Exception {
        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // produceDelay=10 ms per message; resultWaitTime=100 ms expires before all
                // 200 messages arrive, so the minRate loop runs at least once.
                // minRate=1 is enough to reproduce the original spin (alternating delta >= 1)
                // and avoids spurious failures on loaded CI machines with GC pauses.
                from("dataset:foo?initialDelay=0&produceDelay=10&resultWaitTime=100&minRate=1")
                        .to("direct:foo");
                from("direct:foo")
                        .to("dataset:foo?initialDelay=0&produceDelay=10&resultWaitTime=100&minRate=1");
            }
        };
    }
}
