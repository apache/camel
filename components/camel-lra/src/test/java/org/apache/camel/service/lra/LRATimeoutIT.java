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
package org.apache.camel.service.lra;

import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.model.SagaCompletionMode;
import org.junit.jupiter.api.Test;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;

public class LRATimeoutIT extends AbstractLRATestSupport {

    // must be large enough for the saga to complete before the timeout even on a loaded machine
    private static final int SAGA_AUTO_TIMEOUT_MS = 3000;

    @Test
    public void testTimeoutCalledCorrectly() throws Exception {

        MockEndpoint compensate = getMockEndpoint("mock:compensate");
        compensate.expectedMessageCount(1);
        compensate.expectedHeaderReceived("id", "myid");

        MockEndpoint end = getMockEndpoint("mock:end");
        end.expectedMessageCount(1);

        template.sendBody("direct:timeout-saga", "Hello");

        end.assertIsSatisfied();
        compensate.assertIsSatisfied();
    }

    @Test
    public void testTimeoutHasNoEffectIfCompleted() throws Exception {

        MockEndpoint compensate = getMockEndpoint("mock:compensate");
        compensate.expectedMessageCount(1);
        // wait longer than the saga timeout, to verify that compensation is not triggered once completed
        compensate.setResultWaitTime(SAGA_AUTO_TIMEOUT_MS + 1000);

        MockEndpoint complete = getMockEndpoint("mock:complete");
        complete.expectedMessageCount(1);
        complete.expectedHeaderReceived("id", "myid");

        MockEndpoint end = getMockEndpoint("mock:end");
        end.expectedMessageCount(1);

        int activeLRAsBefore = getNumberOfActiveLRAs();

        template.sendBody("direct:timeout-saga-auto", "Hello");

        end.assertIsSatisfied();
        complete.assertIsSatisfied();
        // the LRA must have been closed by the completion, not discarded by the timeout
        await().atMost(30, SECONDS)
                .alias("The LRA has not been closed")
                .until(() -> getNumberOfActiveLRAs() == activeLRAsBefore);
        compensate.assertIsNotSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {

        return new RouteBuilder() {
            @Override
            public void configure() {

                from("direct:timeout-saga")
                        .saga()
                        .timeout(100, TimeUnit.MILLISECONDS)
                        .option("id", constant("myid"))
                        .completionMode(SagaCompletionMode.MANUAL)
                        .compensation("mock:compensate")
                        .to("mock:end");

                from("direct:timeout-saga-auto")
                        .saga()
                        .timeout(SAGA_AUTO_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                        .option("id", constant("myid"))
                        .compensation("mock:compensate")
                        .completion("mock:complete")
                        .to("mock:end");

            }
        };
    }

}
