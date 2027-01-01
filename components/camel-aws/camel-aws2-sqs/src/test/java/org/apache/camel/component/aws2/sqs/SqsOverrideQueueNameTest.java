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

import java.util.List;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.QueueDoesNotExistException;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The CamelAwsSqsOverrideQueueName header, and toD which uses it to send to many queues with one endpoint.
 */
class SqsOverrideQueueNameTest extends CamelTestSupport {

    private static final String QUEUE1 = "aws2-sqs:queue1?amazonSQSClient=#client";

    // the mock lists the queues /queue1 and /queue2
    @BindToRegistry("client")
    private final AmazonSQSClientMock client = new AmazonSQSClientMock();

    @Test
    void toDUsesOneEndpointForAllQueues() {
        Exchange out = sendTo("direct:toD", "queue1");
        sendTo("direct:toD", "queue2");
        sendTo("direct:toD", "queue1");

        assertThat(sentTo()).containsExactly("/queue1", "/queue2", "/queue1");
        assertThat(sqsEndpoints()).hasSize(1);
        // a queue is only looked up the first time
        assertThat(client.getListQueuesRequests()).extracting(r -> r.queueNamePrefix()).containsExactly("queue1", "queue2");
        assertThat(out.getMessage().getHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME)).isNull();
        assertThat(out.getMessage().getHeader(Sqs2Constants.MESSAGE_ID)).isNotNull();
        // the header is not sent as a message attribute
        assertThat(client.getSendMessageRequests().get(0).messageAttributes()).doesNotContainKey(
                Sqs2Constants.OVERRIDE_QUEUE_NAME);
    }

    @Test
    void toDWithDoubleSlashUsesOneEndpointForAllQueues() {
        sendTo("direct:slashes", "queue1");
        sendTo("direct:slashes", "queue2");

        assertThat(sentTo()).containsExactly("/queue1", "/queue2");
        assertThat(sqsEndpoints()).hasSize(1);
    }

    @Test
    void secondToDSendsToItsOwnQueue() {
        template.sendBodyAndHeaders("direct:twice", "Hello", Map.of("first", "queue1", "second", "queue2"));

        assertThat(sentTo()).containsExactly("/queue1", "/queue2");
    }

    @Test
    void toDRemovesTheHeaderWhenTheSendFails() {
        Exchange out = sendTo("direct:toD", "missing");

        assertThat(out.getException()).isInstanceOf(QueueDoesNotExistException.class)
                .hasMessageContaining("The queue missing does not exist");
        assertThat(out.getMessage().getHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME)).isNull();
        assertThat(client.getSendMessageRequests()).isEmpty();
    }

    @Test
    void missingQueueIsLookedUpAgain() {
        assertThat(sendTo("direct:toD", "late").getException()).isInstanceOf(QueueDoesNotExistException.class);

        client.setQueueName("late");
        assertThat(sendTo("direct:toD", "late").getException()).isNull();
        assertThat(sentTo()).containsExactly("/late");
    }

    @Test
    void headerSetBeforeToDIsUsedAndKept() {
        Exchange out = template.send("direct:toD", e -> {
            e.getMessage().setHeader("queue", "queue1");
            e.getMessage().setHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME, "queue2");
        });

        assertThat(sentTo()).containsExactly("/queue2");
        assertThat(out.getMessage().getHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME)).isEqualTo("queue2");
    }

    @Test
    void autoCreateQueueCreatesEachQueueWithTheOptionsOfTheEndpoint() {
        client.setQueueUrl(null);

        sendTo("direct:autoCreate", "orders");
        sendTo("direct:autoCreate", "orders.fifo");
        sendTo("direct:autoCreate", "orders");

        assertThat(client.getCreateQueueRequets()).extracting(CreateQueueRequest::queueName)
                .containsExactly("orders", "orders.fifo");
        assertThat(client.getCreateQueueRequets()).allSatisfy(
                r -> assertThat(r.attributes()).containsEntry(QueueAttributeName.VISIBILITY_TIMEOUT, "30"));
        assertThat(client.getCreateQueueRequets().get(0).attributes()).doesNotContainKey(QueueAttributeName.FIFO_QUEUE);
        assertThat(client.getCreateQueueRequets().get(1).attributes()).containsEntry(QueueAttributeName.FIFO_QUEUE, "true");
        assertThat(sentTo()).extracting(url -> url.substring(url.lastIndexOf('/')))
                .containsExactly("/orders", "/orders.fifo", "/orders");
    }

    @Test
    void queueAttributesAreSetOnEachExistingQueue() {
        sendTo("direct:autoCreate", "queue1");
        sendTo("direct:autoCreate", "queue2");

        assertThat(client.getQueueAttributes()).containsOnlyKeys("/queue1", "/queue2");
    }

    @Test
    void fifoOptionsGoByTheQueueOfTheMessage() {
        client.setQueueUrl(null);

        sendTo("direct:fifo", "orders.fifo");
        sendTo("direct:fifo", "orders");

        SendMessageRequest fifo = client.getSendMessageRequests().get(0);
        assertThat(fifo.messageGroupId()).isEqualTo("CamelSingleMessageGroup");
        assertThat(fifo.delaySeconds()).isNull();
        SendMessageRequest standard = client.getSendMessageRequests().get(1);
        assertThat(standard.messageGroupId()).isNull();
        assertThat(standard.delaySeconds()).isEqualTo(5);
    }

    @Test
    void fifoQueueWithoutMessageGroupIdStrategyFails() {
        assertThat(sendTo("direct:toD", "orders.fifo").getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("messageGroupIdStrategy must be set for FIFO queues");
    }

    @Test
    void queueUrlIsBuiltFromRegionAndAccount() {
        sendTo("direct:account", "orders");

        assertThat(sentTo()).containsExactly("https://sqs.eu-west-1.amazonaws.com/123456789012/orders");
        assertThat(client.getListQueuesRequests()).isEmpty();
    }

    @Test
    void arnHasAnEndpointOfItsOwn() {
        sendTo("direct:toD", "arn:aws:sqs:eu-west-1:123456789012:orders");
        sendTo("direct:toD", "arn:aws:sqs:us-east-1:123456789012:orders");

        assertThat(sentTo()).containsExactly(
                "https://sqs.eu-west-1.amazonaws.com/123456789012/orders",
                "https://sqs.us-east-1.amazonaws.com/123456789012/orders");
        assertThat(sqsEndpoints()).hasSize(2);
    }

    @Test
    void queueUrlOptionIsUsedInsteadOfTheDynamicName() {
        sendTo("direct:queueUrl", "queue1");

        assertThat(sentTo()).containsExactly("http://localhost:9324/queue/fixed");
    }

    @Test
    void missingNameFailsAsWithoutOptimisation() {
        assertThat(sendTo("direct:toD", "").getException()).isInstanceOf(ResolveEndpointFailedException.class);
    }

    @Test
    void optimisationCanBeTurnedOff() {
        sendTo("direct:notOptimised", "queue1");
        sendTo("direct:notOptimised", "queue2");

        assertThat(sentTo()).containsExactly("/queue1", "/queue2");
        assertThat(sqsEndpoints()).hasSize(2);
    }

    @Test
    void headerOverridesTheQueueOfAStaticEndpoint() {
        template.sendBody(QUEUE1, "Hello");
        template.sendBodyAndHeader(QUEUE1, "Hello", Sqs2Constants.OVERRIDE_QUEUE_NAME, "queue2");

        assertThat(sentTo()).containsExactly("/queue1", "/queue2");
    }

    @ParameterizedTest
    @ValueSource(strings = { "sendBatchMessage", "deleteMessage", "purgeQueue", "deleteQueue" })
    void headerOverridesTheQueueOfTheOperations(String operation) {
        template.sendBodyAndHeaders(QUEUE1, List.of("Hello"), Map.of(
                Sqs2Constants.SQS_OPERATION, operation,
                Sqs2Constants.RECEIPT_HANDLE, "123",
                Sqs2Constants.OVERRIDE_QUEUE_NAME, "queue2"));

        String url = switch (operation) {
            case "sendBatchMessage" -> client.getSendMessageBatchRequests().get(0).queueUrl();
            case "deleteMessage" -> client.getDeleteMessageRequests().get(0).queueUrl();
            case "purgeQueue" -> client.getPurgeQueueRequests().get(0).queueUrl();
            default -> client.getDeleteQueueRequests().get(0).queueUrl();
        };
        assertThat(url).isEqualTo("/queue2");
    }

    @Test
    void toWithAnExpressionFailsWithClearMessage() {
        assertThatThrownBy(() -> template.sendBody("aws2-sqs:${header.queue}?amazonSQSClient=#client", "Hello"))
                .isInstanceOf(CamelExecutionException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .rootCause().hasMessageContaining("use toD").hasMessageContaining(Sqs2Constants.OVERRIDE_QUEUE_NAME);
        assertThat(client.getListQueuesRequests()).isEmpty();
    }

    @Test
    void consumerWithAnExpressionFails() {
        assertThatThrownBy(() -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("aws2-sqs:${header.queue}?amazonSQSClient=#client").to("mock:result");
            }
        })).rootCause().isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The consumer needs the name of a queue");
    }

    private Exchange sendTo(String uri, String queue) {
        return template.send(uri, e -> {
            e.getMessage().setBody("Hello");
            e.getMessage().setHeader("queue", queue);
        });
    }

    private List<String> sentTo() {
        return client.getSendMessageRequests().stream().map(SendMessageRequest::queueUrl).toList();
    }

    private List<Sqs2Endpoint> sqsEndpoints() {
        return context.getEndpoints().stream().filter(Sqs2Endpoint.class::isInstance).map(Sqs2Endpoint.class::cast).toList();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:toD").toD("aws2-sqs:${header.queue}?amazonSQSClient=#client");
                from("direct:slashes").toD("aws2-sqs://${header.queue}?amazonSQSClient=#client");
                from("direct:twice")
                        .toD("aws2-sqs:${header.first}?amazonSQSClient=#client")
                        .toD("aws2-sqs:${header.second}?amazonSQSClient=#client");
                from("direct:autoCreate").toD("aws2-sqs:${header.queue}?amazonSQSClient=#client&autoCreateQueue=true"
                                              + "&defaultVisibilityTimeout=30&messageGroupIdStrategy=useConstant");
                from("direct:fifo").toD("aws2-sqs:${header.queue}?amazonSQSClient=#client&autoCreateQueue=true"
                                        + "&delaySeconds=5&messageGroupIdStrategy=useConstant");
                from("direct:account").toD("aws2-sqs:${header.queue}?amazonSQSClient=#client&region=eu-west-1"
                                           + "&queueOwnerAWSAccountId=123456789012");
                from("direct:queueUrl").toD("aws2-sqs:${header.queue}?amazonSQSClient=#client"
                                            + "&queueUrl=http://localhost:9324/queue/fixed");
                from("direct:notOptimised").toD().allowOptimisedComponents(false)
                        .uri("aws2-sqs:${header.queue}?amazonSQSClient=#client");
            }
        };
    }
}
