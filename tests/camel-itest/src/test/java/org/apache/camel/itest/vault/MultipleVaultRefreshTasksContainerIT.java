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
package org.apache.camel.itest.vault;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.component.aws.secretsmanager.vault.CloudTrailReloadTriggerTask;
import org.apache.camel.component.hashicorp.vault.vault.HashicorpVaultReloadTriggerTask;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.test.infra.aws.common.services.AWSService;
import org.apache.camel.test.infra.aws2.clients.AWSSDKClientUtils;
import org.apache.camel.test.infra.aws2.services.AWSLocalContainerInfraService;
import org.apache.camel.test.infra.aws2.services.Service;
import org.apache.camel.test.infra.hashicorp.vault.services.HashicorpServiceFactory;
import org.apache.camel.test.infra.hashicorp.vault.services.HashicorpVaultService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.vault.authentication.TokenAuthentication;
import org.springframework.vault.client.VaultEndpoint;
import org.springframework.vault.core.VaultKeyValueOperationsSupport;
import org.springframework.vault.core.VaultTemplate;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.DeleteQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs two different provider refresh tasks against live containers and one shared CamelContext. */
class MultipleVaultRefreshTasksContainerIT {

    private static final class AwsSqsTestService extends AWSLocalContainerInfraService implements AWSService {
        AwsSqsTestService() {
            super(Service.SQS);
        }
    }

    @RegisterExtension
    static final AWSService aws = new AwsSqsTestService();

    @RegisterExtension
    static final HashicorpVaultService hashicorp = HashicorpServiceFactory.createService();

    @Test
    void awsAndHashicorpRefreshTasksCanReloadOneSharedContextConcurrently() throws Exception {
        String suffix = Long.toHexString(System.nanoTime());
        String queueName = "camel-multi-vault-" + suffix;
        String secretName = "tracked-hashicorp-secret-" + suffix;
        SqsClient sqs = AWSSDKClientUtils.newSQSClient();
        String queueUrl = sqs.createQueue(CreateQueueRequest.builder().queueName(queueName).build()).queueUrl();

        VaultEndpoint vaultEndpoint = VaultEndpoint.create(hashicorp.host(), hashicorp.port());
        vaultEndpoint.setScheme(hashicorp.scheme());
        VaultTemplate vault = new VaultTemplate(vaultEndpoint, new TokenAuthentication(hashicorp.token()));
        var vaultSecrets = vault.opsForKeyValue("secret", VaultKeyValueOperationsSupport.KeyValueBackend.versioned());
        vaultSecrets.put(secretName, Map.of("value", "first"));

        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        var awsConfiguration = context.getVaultConfiguration().aws();
        awsConfiguration.setSecrets("tracked-aws-secret");
        awsConfiguration.setAccessKey(aws.accessKey());
        awsConfiguration.setSecretKey(aws.secretKey());
        awsConfiguration.setRegion(aws.region());
        awsConfiguration.setUseSqsNotification(true);
        awsConfiguration.setSqsQueueUrl(queueUrl);
        awsConfiguration.setOverrideEndpoint(true);
        awsConfiguration.setUriEndpointOverride(aws.protocol() + "://" + aws.amazonAWSHost());
        var hashicorpConfiguration = context.getVaultConfiguration().hashicorp();
        hashicorpConfiguration.setHost(hashicorp.host());
        hashicorpConfiguration.setPort(String.valueOf(hashicorp.port()));
        hashicorpConfiguration.setScheme(hashicorp.scheme());
        hashicorpConfiguration.setToken(hashicorp.token());
        hashicorpConfiguration.setSecrets(secretName);
        AtomicInteger rotationCallbacks = new AtomicInteger();
        context.getRegistry().bind("multiProviderRotationProbe",
                (SecretRotationAware) source -> rotationCallbacks.incrementAndGet());
        context.start();

        CloudTrailReloadTriggerTask awsTask = new CloudTrailReloadTriggerTask();
        awsTask.setCamelContext(context);
        HashicorpVaultReloadTriggerTask hashicorpTask = new HashicorpVaultReloadTriggerTask();
        hashicorpTask.setCamelContext(context);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            awsTask.start();
            hashicorpTask.start();
            hashicorpTask.run(); // establish the baseline KV v2 version before updating it
            vaultSecrets.put(secretName, Map.of("value", "second"));
            sqs.sendMessage(SendMessageRequest.builder().queueUrl(queueUrl).messageBody(
                    "{\"detail\":{\"eventSource\":\"secretsmanager.amazonaws.com\","
                                                                                        + "\"eventName\":\"PutSecretValue\",\"requestParameters\":{"
                                                                                        + "\"secretId\":\"tracked-aws-secret\"},"
                                                                                        + "\"eventTime\":\"2026-12-12T00:00:00Z\"}}")
                    .build());

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            String visible = "0";
            while (System.nanoTime() < deadline) {
                visible = sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                        .queueUrl(queueUrl)
                        .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES)
                        .build()).attributes().get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES);
                if ("1".equals(visible)) {
                    break;
                }
                Thread.sleep(50);
            }
            assertEquals("1", visible, "the AWS refresh notification must be visible in the local SQS queue");

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<?> awsRefresh = executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to start AWS refresh");
                }
                awsTask.run();
                return null;
            });
            Future<?> vaultRefresh = executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to start HashiCorp refresh");
                }
                hashicorpTask.run();
                return null;
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS), "both provider tasks must be ready before the concurrent run");
            start.countDown();
            awsRefresh.get(15, TimeUnit.SECONDS);
            vaultRefresh.get(15, TimeUnit.SECONDS);

            assertEquals(2, reload.getReloadCounter(),
                    "both provider tasks must trigger serialized reloads of the same CamelContext");
            assertEquals(2, rotationCallbacks.get(),
                    "the shared rotation listener must be called for both provider events");
        } finally {
            executor.shutdownNow();
            awsTask.shutdown();
            hashicorpTask.shutdown();
            context.stop();
            sqs.deleteQueue(DeleteQueueRequest.builder().queueUrl(queueUrl).build());
            sqs.close();
        }
    }
}
