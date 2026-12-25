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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.EndpointInject;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The bodies that the sendBatchMessage operation accepts besides an Iterable and a String.
 */
class SqsProducerBatchBodyTest extends CamelTestSupport {

    private static final String QUEUE_URL = "https://sqs.eu-west-1.amazonaws.com/123456789012/camel-1";

    @BindToRegistry("client")
    AmazonSQSClientMock mock = new AmazonSQSClientMock();

    @EndpointInject("direct:start")
    private ProducerTemplate template;

    @Test
    void bytesBodyIsSplitLikeAString() {
        template.sendBody("direct:start", "team1,team2,team3".getBytes(StandardCharsets.UTF_8));

        assertThat(sentBodies()).containsExactly("team1", "team2", "team3");
    }

    @Test
    void streamBodyIsSplitLikeAString() {
        template.sendBody("direct:start", new ByteArrayInputStream("team1,team2".getBytes(StandardCharsets.UTF_8)));

        assertThat(sentBodies()).containsExactly("team1", "team2");
    }

    @Test
    void batchRequestWithoutQueueUrlGetsTheQueueUrlOfTheEndpoint() {
        SendMessageBatchRequest request = SendMessageBatchRequest.builder()
                .entries(SendMessageBatchRequestEntry.builder().id("1").messageBody("team1").build())
                .build();

        template.sendBody("direct:start", request);

        List<SendMessageBatchRequest> sent = mock.getSendMessageBatchRequests();
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).queueUrl()).isEqualTo(QUEUE_URL);
        assertThat(sent.get(0).entries()).isEqualTo(request.entries());
    }

    @Test
    void batchRequestWithQueueUrlIsSentAsItIs() {
        SendMessageBatchRequest request = SendMessageBatchRequest.builder()
                .queueUrl("https://sqs.eu-west-1.amazonaws.com/123456789012/other")
                .entries(SendMessageBatchRequestEntry.builder().id("1").messageBody("team1").build())
                .build();

        template.sendBody("direct:start", request);

        assertThat(mock.getSendMessageBatchRequests()).containsExactly(request);
    }

    @Test
    void otherBodyFailsWithInvalidPayload() {
        Throwable thrown = catchThrowable(() -> template.sendBody("direct:start", 42));

        assertThat(thrown).isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(InvalidPayloadException.class);
        assertThat(mock.getSendMessageBatchRequests()).isEmpty();
    }

    private List<String> sentBodies() {
        return mock.getSendMessageBatchRequests().stream()
                .flatMap(request -> request.entries().stream())
                .map(SendMessageBatchRequestEntry::messageBody)
                .toList();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to("aws2-sqs://camel-1?amazonSQSClient=#client&operation=sendBatchMessage&queueUrl=" + QUEUE_URL);
            }
        };
    }
}
