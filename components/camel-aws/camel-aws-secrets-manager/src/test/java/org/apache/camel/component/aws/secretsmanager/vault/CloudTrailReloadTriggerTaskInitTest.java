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

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.vault.AwsVaultConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Tests for CAMEL-27992: initialization bugs in {@link CloudTrailReloadTriggerTask}.
 * <p>
 * NPE when {@code overrideEndpoint=true} but the URI is null/empty.
 */
class CloudTrailReloadTriggerTaskInitTest {

    private DefaultCamelContext context;
    private CloudTrailReloadTriggerTask task;

    @AfterEach
    void tearDown() {
        if (task != null) {
            task.stop();
        }
        if (context != null) {
            context.stop();
        }
    }

    /**
     * CAMEL-27992 bug 1: {@code isOverrideEndpoint=true} with no URI must not throw NPE on {@code URI.create(null)}.
     * The fix guards with {@code ObjectHelper.isNotEmpty(uriEndpointOverride)}.
     */
    @Test
    void overrideEndpointTrueWithNullUriDoesNotThrowNPE() throws Exception {
        context = new DefaultCamelContext();
        AwsVaultConfiguration aws = new AwsVaultConfiguration();
        aws.setAccessKey("ak");
        aws.setSecretKey("sk");
        aws.setRegion("us-east-1");
        aws.setSecrets("my-secret");
        aws.setOverrideEndpoint(true);
        // uriEndpointOverride intentionally left null
        context.getVaultConfiguration().setAwsVaultConfiguration(aws);

        task = new CloudTrailReloadTriggerTask();
        task.setCamelContext(context);

        assertDoesNotThrow(task::start,
                "Starting the task with overrideEndpoint=true and no URI must not throw NPE");
    }

    /**
     * CAMEL-27992 bug 1 (SQS variant): same guard on the SQS branch.
     */
    @Test
    void overrideEndpointTrueWithNullUriSqsModeDoesNotThrowNPE() throws Exception {
        context = new DefaultCamelContext();
        AwsVaultConfiguration aws = new AwsVaultConfiguration();
        aws.setAccessKey("ak");
        aws.setSecretKey("sk");
        aws.setRegion("us-east-1");
        aws.setSecrets("my-secret");
        aws.setUseSqsNotification(true);
        aws.setSqsQueueUrl("https://sqs.us-east-1.amazonaws.com/123/queue");
        aws.setOverrideEndpoint(true);
        // uriEndpointOverride intentionally left null
        context.getVaultConfiguration().setAwsVaultConfiguration(aws);

        task = new CloudTrailReloadTriggerTask();
        task.setCamelContext(context);

        assertDoesNotThrow(task::start,
                "Starting the task (SQS mode) with overrideEndpoint=true and no URI must not throw NPE");
    }

}
