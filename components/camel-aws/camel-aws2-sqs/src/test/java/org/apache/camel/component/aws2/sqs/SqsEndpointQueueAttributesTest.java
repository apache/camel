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
package org.apache.camel.component.aws2.sqs;

import org.apache.camel.BindToRegistry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The queue attributes of the options are not sent without a queue URL.
 */
class SqsEndpointQueueAttributesTest extends CamelTestSupport {

    @BindToRegistry("client")
    AmazonSQSClientMock mock = new AmazonSQSClientMock();

    @Test
    void missingQueueWithQueueAttributesFailsWithClearMessage() {
        // the mock lists /queue1 and /queue2 only, so the queue is not found
        Throwable thrown = catchThrowable(
                () -> context.getEndpoint("aws2-sqs://missing?amazonSQSClient=#client&defaultVisibilityTimeout=30").start());

        assertThat(thrown).isNotNull();
        Throwable root = thrown;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        assertThat(root).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing")
                .hasMessageContaining("autoCreateQueue");
        assertThat(mock.getSetQueueAttributesRequets()).isEmpty();
    }

    @Test
    void missingQueueWithoutQueueAttributesStarts() {
        Sqs2Endpoint endpoint = context.getEndpoint("aws2-sqs://missing?amazonSQSClient=#client", Sqs2Endpoint.class);
        endpoint.start();

        assertThat(endpoint.getQueueUrl()).isNull();
        assertThat(mock.getSetQueueAttributesRequets()).isEmpty();
    }
}
