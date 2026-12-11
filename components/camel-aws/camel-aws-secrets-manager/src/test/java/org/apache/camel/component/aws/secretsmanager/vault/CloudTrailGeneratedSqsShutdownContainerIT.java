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

import java.net.URI;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.test.infra.aws.common.services.AWSService;
import org.apache.camel.test.infra.aws2.clients.AWSSDKClientUtils;
import org.apache.camel.test.infra.aws2.services.AWSLocalContainerInfraService;
import org.apache.camel.test.infra.aws2.services.Service;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudtrail.CloudTrailClient;
import software.amazon.awssdk.services.cloudtrail.model.CreateTrailRequest;
import software.amazon.awssdk.services.cloudtrail.model.DeleteTrailRequest;
import software.amazon.awssdk.services.cloudtrail.model.EventSelector;
import software.amazon.awssdk.services.cloudtrail.model.LookupAttribute;
import software.amazon.awssdk.services.cloudtrail.model.LookupAttributeKey;
import software.amazon.awssdk.services.cloudtrail.model.LookupEventsRequest;
import software.amazon.awssdk.services.cloudtrail.model.PutEventSelectorsRequest;
import software.amazon.awssdk.services.cloudtrail.model.ReadWriteType;
import software.amazon.awssdk.services.cloudtrail.model.StartLoggingRequest;
import software.amazon.awssdk.services.cloudtrail.model.StopLoggingRequest;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.DeleteRuleRequest;
import software.amazon.awssdk.services.eventbridge.model.PutRuleRequest;
import software.amazon.awssdk.services.eventbridge.model.PutTargetsRequest;
import software.amazon.awssdk.services.eventbridge.model.RemoveTargetsRequest;
import software.amazon.awssdk.services.eventbridge.model.RuleState;
import software.amazon.awssdk.services.eventbridge.model.Target;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteBucketRequest;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.CreateSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.DeleteSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.PutSecretValueRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.DeleteQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.SetQueueAttributesRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies a real Secrets Manager write is recorded by CloudTrail, forwarded by EventBridge, and read from SQS. */
class CloudTrailGeneratedSqsShutdownContainerIT {

    private static final String EVENT_PATTERN
            = "{\"source\":[\"aws.secretsmanager\"],"
              + "\"detail-type\":[\"AWS API Call via CloudTrail\"],"
              + "\"detail\":{\"eventName\":[\"PutSecretValue\"],"
              + "\"responseElements\":{\"arn\":[\"%s\"]}}}";

    private static final class CloudTrailSqsService extends AWSLocalContainerInfraService implements AWSService {
        CloudTrailSqsService() {
            super(Service.S3, Service.SQS, Service.EVENT_BRIDGE, Service.CLOUD_TRAIL, Service.SECRETS_MANAGER);
        }
    }

    @RegisterExtension
    static final AWSService service = new CloudTrailSqsService();

    private static CloudTrailClient newCloudTrailClient() {
        return CloudTrailClient.builder()
                .endpointOverride(URI.create(service.protocol() + "://" + service.amazonAWSHost()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(service.accessKey(), service.secretKey())))
                .region(Region.of(service.region()))
                .build();
    }

    private static String createQueueRoute(
            SqsClient sqs, EventBridgeClient eventBridge, String queueUrl,
            String ruleName, String secretArn) {
        String queueArn = sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                .queueUrl(queueUrl)
                .attributeNames(QueueAttributeName.QUEUE_ARN)
                .build()).attributes().get(QueueAttributeName.QUEUE_ARN);
        String ruleArn = eventBridge.putRule(PutRuleRequest.builder()
                .name(ruleName)
                .eventPattern(EVENT_PATTERN.formatted(secretArn))
                .state(RuleState.ENABLED)
                .build()).ruleArn();
        String policy = "{\"Version\":\"2012-10-17\",\"Statement\":[{"
                        + "\"Sid\":\"AllowEventBridgeSendMessage\",\"Effect\":\"Allow\","
                        + "\"Principal\":{\"Service\":\"events.amazonaws.com\"},"
                        + "\"Action\":\"sqs:SendMessage\",\"Resource\":\"" + queueArn + "\","
                        + "\"Condition\":{\"ArnEquals\":{\"aws:SourceArn\":\"" + ruleArn + "\"}}}]}";
        sqs.setQueueAttributes(SetQueueAttributesRequest.builder()
                .queueUrl(queueUrl)
                .attributes(Map.of(QueueAttributeName.POLICY, policy))
                .build());
        eventBridge.putTargets(PutTargetsRequest.builder()
                .rule(ruleName)
                .targets(Target.builder().id("cloudtrail-sqs-target").arn(queueArn).build())
                .build());
        return ruleArn;
    }

    private static void awaitCloudTrailEvent(CloudTrailClient cloudTrail, String secretName) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            boolean recorded = cloudTrail.lookupEvents(LookupEventsRequest.builder()
                    .lookupAttributes(LookupAttribute.builder()
                            .attributeKey(LookupAttributeKey.EVENT_NAME)
                            .attributeValue("PutSecretValue")
                            .build())
                    .maxResults(50)
                    .build()).events().stream()
                    .anyMatch(event -> "secretsmanager.amazonaws.com".equalsIgnoreCase(event.eventSource())
                            && event.cloudTrailEvent() != null
                            && event.cloudTrailEvent().contains(secretName));
            if (recorded) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("CloudTrail did not record PutSecretValue for " + secretName);
    }

    private static void awaitSqsMessage(SqsClient sqs, String queueUrl) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            String visible = sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                    .queueUrl(queueUrl)
                    .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES)
                    .build()).attributes().get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES);
            if (visible != null && Integer.parseInt(visible) > 0) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("EventBridge did not forward the CloudTrail notification to SQS");
    }

    @Test
    void realCloudTrailNotificationIsProcessedAndShutdownWaitsForInflightRefresh() throws Exception {
        String suffix = Long.toHexString(System.nanoTime());
        String secretName = "tracked-secret-" + suffix;
        String ruleName = "camel-secret-refresh-" + suffix;
        SqsClient sqs = AWSSDKClientUtils.newSQSClient();
        EventBridgeClient eventBridge = AWSSDKClientUtils.newEventBridgeClient();
        SecretsManagerClient secrets = AWSSDKClientUtils.newSecretsManagerClient();
        CloudTrailClient cloudTrail = newCloudTrailClient();
        S3Client s3 = AWSSDKClientUtils.newS3Client();
        String bucketName = "camel-cloudtrail-logs-" + suffix;
        String trailName = "camel-secret-trail-" + suffix;
        String queueUrl = sqs.createQueue(CreateQueueRequest.builder().queueName("camel-cloudtrail-" + suffix).build())
                .queueUrl();

        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        AtomicInteger notifications = new AtomicInteger();
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        var aws = context.getVaultConfiguration().aws();
        aws.setSecrets(secretName);
        aws.setAccessKey(service.accessKey());
        aws.setSecretKey(service.secretKey());
        aws.setRegion(service.region());
        aws.setUseSqsNotification(true);
        aws.setSqsQueueUrl(queueUrl);
        aws.setOverrideEndpoint(true);
        aws.setUriEndpointOverride(service.protocol() + "://" + service.amazonAWSHost());
        context.getRegistry().bind("blockingCloudTrailRotationProbe", (SecretRotationAware) source -> {
            notifications.incrementAndGet();
            callbackEntered.countDown();
            if (!releaseCallback.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting to release the CloudTrail refresh callback");
            }
        });
        context.start();

        CloudTrailReloadTriggerTask task = new CloudTrailReloadTriggerTask();
        task.setCamelContext(context);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            s3.createBucket(CreateBucketRequest.builder().bucket(bucketName).build());
            cloudTrail.createTrail(CreateTrailRequest.builder()
                    .name(trailName)
                    .s3BucketName(bucketName)
                    .isMultiRegionTrail(true)
                    .build());
            cloudTrail.putEventSelectors(PutEventSelectorsRequest.builder()
                    .trailName(trailName)
                    .eventSelectors(EventSelector.builder()
                            .includeManagementEvents(true)
                            .readWriteType(ReadWriteType.WRITE_ONLY)
                            .build())
                    .build());
            cloudTrail.startLogging(StartLoggingRequest.builder().name(trailName).build());

            String secretArn = secrets.createSecret(CreateSecretRequest.builder()
                    .name(secretName).secretString("initial-value").build()).arn();
            createQueueRoute(sqs, eventBridge, queueUrl, ruleName, secretArn);
            task.start();
            secrets.putSecretValue(PutSecretValueRequest.builder()
                    .secretId(secretName)
                    .secretString("rotated-value")
                    .build());
            awaitCloudTrailEvent(cloudTrail, secretName);
            awaitSqsMessage(sqs, queueUrl);

            Future<?> refresh = executor.submit(task::run);
            assertTrue(callbackEntered.await(15, TimeUnit.SECONDS),
                    "the real CloudTrail/EventBridge notification must reach the AWS provider task");
            CountDownLatch shutdownRequested = new CountDownLatch(1);
            Future<?> shutdown = executor.submit(() -> {
                shutdownRequested.countDown();
                task.shutdown();
                return null;
            });
            assertTrue(shutdownRequested.await(5, TimeUnit.SECONDS), "the shutdown call must be scheduled");
            assertThrows(TimeoutException.class, () -> shutdown.get(150, TimeUnit.MILLISECONDS),
                    "shutdown must wait until the in-flight provider refresh leaves run()");

            releaseCallback.countDown();
            refresh.get(10, TimeUnit.SECONDS);
            shutdown.get(10, TimeUnit.SECONDS);
            assertEquals(1, notifications.get());
            assertEquals(1, reload.getReloadCounter());
        } finally {
            releaseCallback.countDown();
            executor.shutdownNow();
            task.shutdown();
            context.stop();
            try {
                eventBridge.removeTargets(RemoveTargetsRequest.builder()
                        .rule(ruleName).ids("cloudtrail-sqs-target").build());
                eventBridge.deleteRule(DeleteRuleRequest.builder().name(ruleName).build());
            } catch (Exception ignored) {
                // The rule may not have been created if test setup failed.
            }
            try {
                secrets.deleteSecret(DeleteSecretRequest.builder()
                        .secretId(secretName).forceDeleteWithoutRecovery(true).build());
            } catch (Exception ignored) {
                // The secret may not have been created if test setup failed.
            }
            try {
                sqs.deleteQueue(DeleteQueueRequest.builder().queueUrl(queueUrl).build());
            } catch (Exception ignored) {
                // The queue may already have been removed during teardown.
            }
            try {
                cloudTrail.stopLogging(StopLoggingRequest.builder().name(trailName).build());
            } catch (Exception ignored) {
                // The trail may not have been created or started.
            }
            try {
                cloudTrail.deleteTrail(DeleteTrailRequest.builder().name(trailName).build());
            } catch (Exception ignored) {
                // The trail may not have been created.
            }
            try {
                s3.deleteBucket(DeleteBucketRequest.builder().bucket(bucketName).build());
            } catch (Exception ignored) {
                // CloudTrail may already have written an object to the bucket.
            }
            cloudTrail.close();
            s3.close();
            secrets.close();
            eventBridge.close();
            sqs.close();
        }
    }
}
