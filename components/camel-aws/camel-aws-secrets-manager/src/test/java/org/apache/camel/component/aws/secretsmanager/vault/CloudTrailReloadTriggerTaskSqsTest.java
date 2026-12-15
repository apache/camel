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

import java.lang.reflect.Field;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.QueueDoesNotExistException;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class CloudTrailReloadTriggerTaskSqsTest {

    @Mock
    private SqsClient sqsClient;

    private static String event(String secretId) {
        return "{\"detail\":{\"eventSource\":\"secretsmanager.amazonaws.com\",\"eventName\":\"PutSecretValue\","
               + "\"requestParameters\":{\"secretId\":\"" + secretId + "\"},\"eventTime\":\"2026-01-01T00:00:00Z\"}}";
    }

    private CloudTrailReloadTriggerTask task(String secrets) throws Exception {
        CloudTrailReloadTriggerTask task = new CloudTrailReloadTriggerTask();
        task.setCamelContext(new DefaultCamelContext());
        setField(task, "useSqsNotification", true);
        setField(task, "queueUrl", "http://localhost/queue");
        setField(task, "sqsClient", sqsClient);
        setField(task, "secrets", secrets);
        return task;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = CloudTrailReloadTriggerTask.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static Message message(String secretId, String receiptHandle) {
        return Message.builder().messageId("message-" + receiptHandle).body(event(secretId)).receiptHandle(receiptHandle)
                .build();
    }

    @Test
    public void deletesNonMatchingMessageAndKeepsMatchingMessageUntilReloadSucceeds() throws Exception {
        CloudTrailReloadTriggerTask task = task("tracked-secret");
        // The non-matching message is discarded. The matching notification stays on SQS because no reload
        // strategy is available, so the secret update must not be acknowledged prematurely.
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder()
                        .messages(message("other-secret", "rh1"), message("tracked-secret", "rh2"))
                        .build());

        task.run();

        ArgumentCaptor<DeleteMessageRequest> deleted = ArgumentCaptor.forClass(DeleteMessageRequest.class);
        verify(sqsClient, times(1)).deleteMessage(deleted.capture());
        assertEquals("rh1", deleted.getValue().receiptHandle(),
                "only the non-matching message should be deleted before a successful reload");
    }

    @Test
    public void doesNotThrowOrDeleteWhenQueueDoesNotExist() throws Exception {
        CloudTrailReloadTriggerTask task = task("tracked-secret");
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenThrow(QueueDoesNotExistException.builder().message("missing").build());

        // A missing queue must not lead to a NullPointerException on the (null) receive result.
        assertDoesNotThrow(task::run);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    public void discardsAMessageThatIsNotJson() throws Exception {
        CloudTrailReloadTriggerTask task = task("tracked-secret");
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder()
                        .messages(Message.builder().body("not json").receiptHandle("rh1").build())
                        .build());

        assertDoesNotThrow(task::run);
        verify(sqsClient, times(1)).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    public void redeliveredMessageIdDoesNotTriggerASecondReload() throws Exception {
        CloudTrailReloadTriggerTask task = task("tracked-secret");
        DefaultCamelContext context = (DefaultCamelContext) task.getCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            ReceiveMessageResponse response = ReceiveMessageResponse.builder()
                    .messages(message("tracked-secret", "rh1"))
                    .build();
            when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class))).thenReturn(response, response);

            task.run();
            task.run();

            assertEquals(1, reload.getReloadCounter(), "a redelivery of an already applied message must be idempotent");
            verify(sqsClient, times(2)).deleteMessage(any(DeleteMessageRequest.class));
        } finally {
            context.stop();
        }
    }

    @Test
    public void matchSecretTrimsTheConfiguredNamesAndSkipsEmptyOnes() throws Exception {
        CloudTrailReloadTriggerTask task = task("alpha,, beta");
        assertTrue(task.matchSecret("beta"));
        assertFalse(task.matchSecret("other"));
    }

    @Test
    public void shutdownClosesTheSqsClient() throws Exception {
        CloudTrailReloadTriggerTask task = task("tracked-secret");

        task.shutdown();

        verify(sqsClient, times(1)).close();
    }

    @Test
    public void failedSqsRefreshIsAcknowledgedAfterTenFailedAttempts() throws Exception {
        CloudTrailReloadTriggerTask task = task("tracked-secret");
        DefaultCamelContext context = (DefaultCamelContext) task.getCamelContext();
        context.getRegistry().bind("criticalSecretRotation", (SecretRotationAware) source -> {
            throw new SecretRotationException("simulated critical refresh failure");
        });
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            ReceiveMessageResponse response = ReceiveMessageResponse.builder()
                    .messages(message("tracked-secret", "rh-retry"))
                    .build();
            // Returning the same notification simulates redelivery while its first processing attempt is pending.
            when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class))).thenReturn(response);

            for (int attempt = 0; attempt < 10; attempt++) {
                task.run();
            }
            assertEquals(10, reload.getFailedCounter());
            // At the configured cap, the failed notification is explicitly terminalized and deleted.
            verify(sqsClient, times(1)).deleteMessage(any(DeleteMessageRequest.class));

            // A duplicate delivery is acknowledged without initiating an eleventh context reload.
            task.run();
            assertEquals(10, reload.getFailedCounter());
            verify(sqsClient, times(2)).deleteMessage(any(DeleteMessageRequest.class));
        } finally {
            context.stop();
        }
    }

    @Test
    public void matchingSqsNotificationAutomaticallyTriggersContextReload() throws Exception {
        CloudTrailReloadTriggerTask task = task("tracked-secret");
        DefaultCamelContext context = (DefaultCamelContext) task.getCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.start();
        try {
            when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                    .thenReturn(ReceiveMessageResponse.builder()
                            .messages(message("tracked-secret", "rh-auto-reload"))
                            .build());

            task.run();

            assertEquals(1, reload.getReloadCounter(),
                    "a matching SQS notification must initiate the context reload automatically");
            verify(sqsClient, times(1)).deleteMessage(any(DeleteMessageRequest.class));
        } finally {
            context.stop();
        }
    }
}
