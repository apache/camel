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
package org.apache.camel.component.aws.secretsmanager.vault;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.test.infra.aws.common.services.AWSService;
import org.apache.camel.test.infra.aws2.clients.AWSSDKClientUtils;
import org.apache.camel.test.infra.aws2.services.AWSLocalContainerInfraService;
import org.apache.camel.test.infra.aws2.services.Service;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.DeleteRuleRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry;
import software.amazon.awssdk.services.eventbridge.model.PutRuleRequest;
import software.amazon.awssdk.services.eventbridge.model.PutTargetsRequest;
import software.amazon.awssdk.services.eventbridge.model.RemoveTargetsRequest;
import software.amazon.awssdk.services.eventbridge.model.RuleState;
import software.amazon.awssdk.services.eventbridge.model.Target;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.DeleteQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.SetQueueAttributesRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests EventBridge routing of CloudTrail-shaped Secrets Manager events to a Testcontainers SQS queue. */
class CloudTrailSqsNotificationContainerIT {

    private static final String CLOUDTRAIL_EVENT_PATTERN
            = "{\"source\":[\"aws.secretsmanager\"],"
              + "\"detail-type\":[\"AWS API Call via CloudTrail\"]}";

    private static final class SqsEventBridgeTestService extends AWSLocalContainerInfraService implements AWSService {
        SqsEventBridgeTestService() {
            super(Service.SQS, Service.EVENT_BRIDGE);
        }
    }

    @RegisterExtension
    static final AWSService service = new SqsEventBridgeTestService();

    private static void createEventBridgeSqsRoute(
            EventBridgeClient eventBridge, SqsClient sqs,
            String queueUrl, String ruleName) {
        String queueArn = sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                .queueUrl(queueUrl)
                .attributeNames(QueueAttributeName.QUEUE_ARN)
                .build()).attributes().get(QueueAttributeName.QUEUE_ARN);
        String ruleArn = eventBridge.putRule(PutRuleRequest.builder()
                .name(ruleName)
                .eventPattern(CLOUDTRAIL_EVENT_PATTERN)
                .state(RuleState.ENABLED)
                .build()).ruleArn();

        String queuePolicy = "{\"Version\":\"2012-10-17\",\"Statement\":[{"
                             + "\"Sid\":\"AllowEventBridgeSendMessage\",\"Effect\":\"Allow\","
                             + "\"Principal\":{\"Service\":\"events.amazonaws.com\"},"
                             + "\"Action\":\"sqs:SendMessage\",\"Resource\":\"" + queueArn + "\","
                             + "\"Condition\":{\"ArnEquals\":{\"aws:SourceArn\":\"" + ruleArn + "\"}}}]}";
        sqs.setQueueAttributes(SetQueueAttributesRequest.builder()
                .queueUrl(queueUrl)
                .attributes(Map.of(QueueAttributeName.POLICY, queuePolicy))
                .build());

        eventBridge.putTargets(PutTargetsRequest.builder()
                .rule(ruleName)
                .targets(Target.builder().id("cloudtrail-sqs").arn(queueArn).build())
                .build());
    }

    private static String cloudTrailEventDetail(String id) {
        return "{\"eventSource\":\"secretsmanager.amazonaws.com\","
               + "\"eventName\":\"PutSecretValue\",\"requestID\":\"" + id + "\","
               + "\"requestParameters\":{\"secretId\":\"tracked-secret\"},"
               + "\"eventTime\":\"2026-12-01T10:00:00Z\"}";
    }

    private static void publishCloudTrailEvent(EventBridgeClient eventBridge, String id) {
        eventBridge.putEvents(PutEventsRequest.builder()
                .entries(PutEventsRequestEntry.builder()
                        .source("aws.secretsmanager")
                        .detailType("AWS API Call via CloudTrail")
                        .detail(cloudTrailEventDetail(id))
                        .build())
                .build());
    }

    private static void awaitVisibleMessages(SqsClient sqs, String queueUrl, int expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        String visible = "0";
        while (System.nanoTime() < deadline) {
            visible = sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                    .queueUrl(queueUrl)
                    .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES)
                    .build()).attributes().get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES);
            if (Integer.parseInt(visible) >= expected) {
                return;
            }
            Thread.sleep(50);
        }
        assertEquals(String.valueOf(expected), visible, "EventBridge must deliver CloudTrail events to SQS");
    }

    private static void deleteEventBridgeSqsRoute(EventBridgeClient eventBridge, String ruleName) {
        eventBridge.removeTargets(RemoveTargetsRequest.builder()
                .rule(ruleName).ids("cloudtrail-sqs").build());
        eventBridge.deleteRule(DeleteRuleRequest.builder().name(ruleName).build());
    }

    @Test
    void receivesRealSqsNotificationsAndSerializesConcurrentProviderRefreshes() throws Exception {
        SqsClient producer = AWSSDKClientUtils.newSQSClient();
        String queueUrl = producer.createQueue(CreateQueueRequest.builder()
                .queueName("camel-vault-" + Long.toHexString(System.nanoTime())).build()).queueUrl();
        EventBridgeClient eventBridge = AWSSDKClientUtils.newEventBridgeClient();
        String ruleName = "camel-secret-refresh-" + Long.toHexString(System.nanoTime());
        createEventBridgeSqsRoute(eventBridge, producer, queueUrl, ruleName);

        CountDownLatch firstRefreshEntered = new CountDownLatch(1);
        CountDownLatch releaseFirstRefresh = new CountDownLatch(1);
        AtomicInteger notifications = new AtomicInteger();
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.getVaultConfiguration().aws().setSecrets("tracked-secret");
        context.getVaultConfiguration().aws().setAccessKey(service.accessKey());
        context.getVaultConfiguration().aws().setSecretKey(service.secretKey());
        context.getVaultConfiguration().aws().setRegion(service.region());
        context.getVaultConfiguration().aws().setUseSqsNotification(true);
        context.getVaultConfiguration().aws().setSqsQueueUrl(queueUrl);
        context.getVaultConfiguration().aws().setOverrideEndpoint(true);
        context.getVaultConfiguration().aws().setUriEndpointOverride(
                service.protocol() + "://" + service.amazonAWSHost());
        context.getRegistry().bind("blockingAwsRotationProbe", (SecretRotationAware) source -> {
            if (notifications.incrementAndGet() == 1) {
                firstRefreshEntered.countDown();
                if (!releaseFirstRefresh.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to release the first AWS refresh");
                }
            }
        });
        context.start();

        CloudTrailReloadTriggerTask firstTask = new CloudTrailReloadTriggerTask();
        CloudTrailReloadTriggerTask secondTask = new CloudTrailReloadTriggerTask();
        firstTask.setCamelContext(context);
        secondTask.setCamelContext(context);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            // Independent refresh tasks share the provider queue and CamelContext reload strategy.
            firstTask.start();
            secondTask.start();
            publishCloudTrailEvent(eventBridge, "event-1");
            publishCloudTrailEvent(eventBridge, "event-2");
            awaitVisibleMessages(producer, queueUrl, 2);

            Future<?> first = executor.submit(firstTask::run);
            assertTrue(firstRefreshEntered.await(10, TimeUnit.SECONDS),
                    "one actual SQS message must reach the reload callback");
            Future<?> second = executor.submit(secondTask::run);

            // Wait until both SQS messages are in flight: the second run is then waiting on the reload strategy lock.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline) {
                String inFlight = producer.getQueueAttributes(GetQueueAttributesRequest.builder()
                        .queueUrl(queueUrl)
                        .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE)
                        .build()).attributes().get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE);
                if ("2".equals(inFlight)) {
                    break;
                }
                Thread.sleep(50);
            }
            String inFlight = producer.getQueueAttributes(GetQueueAttributesRequest.builder()
                    .queueUrl(queueUrl)
                    .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE)
                    .build()).attributes().get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE);
            assertEquals("2", inFlight, "both notifications must be received before the blocked refresh is released");

            releaseFirstRefresh.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
            assertEquals(2, notifications.get(), "both real SQS notifications must complete their own refresh");
            assertEquals(2, reload.getReloadCounter(), "the shared reload strategy serializes both provider callbacks");
        } finally {
            releaseFirstRefresh.countDown();
            executor.shutdownNow();
            firstTask.shutdown();
            secondTask.shutdown();
            context.stop();
            deleteEventBridgeSqsRoute(eventBridge, ruleName);
            producer.deleteQueue(DeleteQueueRequest.builder().queueUrl(queueUrl).build());
            eventBridge.close();
            producer.close();
        }
    }

    @Test
    void criticalRefreshFailureDoesNotExposeSecretMaterial() throws Exception {
        String secretMaterial = "aws-test-secret-material-must-not-leak";
        SqsClient producer = AWSSDKClientUtils.newSQSClient();
        String queueUrl = producer.createQueue(CreateQueueRequest.builder()
                .queueName("camel-vault-failure-" + Long.toHexString(System.nanoTime())).build()).queueUrl();
        EventBridgeClient eventBridge = AWSSDKClientUtils.newEventBridgeClient();
        String ruleName = "camel-secret-refresh-failure-" + Long.toHexString(System.nanoTime());
        createEventBridgeSqsRoute(eventBridge, producer, queueUrl, ruleName);
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.getVaultConfiguration().aws().setSecrets("tracked-secret");
        context.getVaultConfiguration().aws().setAccessKey(service.accessKey());
        context.getVaultConfiguration().aws().setSecretKey(service.secretKey());
        context.getVaultConfiguration().aws().setRegion(service.region());
        context.getVaultConfiguration().aws().setUseSqsNotification(true);
        context.getVaultConfiguration().aws().setSqsQueueUrl(queueUrl);
        context.getVaultConfiguration().aws().setOverrideEndpoint(true);
        context.getVaultConfiguration().aws().setUriEndpointOverride(
                service.protocol() + "://" + service.amazonAWSHost());
        context.getRegistry().bind("failingRotationProbe", (SecretRotationAware) source -> {
            throw new SecretRotationException(secretMaterial);
        });
        context.start();
        CloudTrailReloadTriggerTask task = new CloudTrailReloadTriggerTask();
        task.setCamelContext(context);
        try {
            task.start();
            publishCloudTrailEvent(eventBridge, "event-failure");
            awaitVisibleMessages(producer, queueUrl, 1);
            task.run();

            assertEquals(1, reload.getFailedCounter(), "the real SQS message must reach a failed refresh");
            assertEquals("Secret rotation listener failed", reload.getLastError().getMessage());
            assertFalse(reload.getLastError().toString().contains(secretMaterial));
        } finally {
            task.shutdown();
            context.stop();
            deleteEventBridgeSqsRoute(eventBridge, ruleName);
            producer.deleteQueue(DeleteQueueRequest.builder().queueUrl(queueUrl).build());
            eventBridge.close();
            producer.close();
        }
    }
}
