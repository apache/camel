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
package org.apache.camel.component.google.secret.manager.vault;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.InstantiatingGrpcChannelProvider;
import com.google.cloud.pubsub.v1.Publisher;
import com.google.cloud.pubsub.v1.Subscriber;
import com.google.pubsub.v1.ProjectSubscriptionName;
import com.google.pubsub.v1.ProjectTopicName;
import com.google.pubsub.v1.PubsubMessage;
import io.grpc.ManagedChannelBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.test.infra.google.pubsub.common.GooglePubSubProperties;
import org.apache.camel.test.infra.google.pubsub.services.GooglePubSubService;
import org.apache.camel.test.infra.google.pubsub.services.GooglePubSubServiceFactory;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises Subscriber delivery, ACK handling, and shutdown while a real Pub/Sub callback is in flight. */
class PubsubReloadTriggerTaskContainerIT {

    @RegisterExtension
    static final GooglePubSubService service = GooglePubSubServiceFactory.createService();

    private static InstantiatingGrpcChannelProvider channelProvider() {
        return InstantiatingGrpcChannelProvider.newBuilder()
                .setEndpoint(service.getServiceAddress())
                .setChannelConfigurator(ManagedChannelBuilder::usePlaintext)
                .build();
    }

    private static void createTopicAndSubscription(String project, String topic, String subscription) throws Exception {
        String root = "http://" + service.getServiceAddress() + "/v1/projects/" + project;
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<String> topicResponse = client.send(
                HttpRequest.newBuilder(URI.create(root + "/topics/" + topic))
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(topicResponse.statusCode() / 100 == 2, topicResponse.body());

        String subscriptionBody = "{\"topic\":\"projects/" + project + "/topics/" + topic + "\"}";
        HttpResponse<String> subscriptionResponse = client.send(
                HttpRequest.newBuilder(URI.create(root + "/subscriptions/" + subscription))
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString(subscriptionBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(subscriptionResponse.statusCode() / 100 == 2, subscriptionResponse.body());
    }

    private static void addStubPropertiesFunction(DefaultCamelContext context) {
        context.getPropertiesComponent().addPropertiesFunction(new PropertiesFunction() {
            @Override
            public String getName() {
                return "gcp";
            }

            @Override
            public String apply(String remainder) {
                return null;
            }
        });
    }

    @Test
    void realSubscriberDeliveryAndShutdownDuringInflightRefresh() throws Exception {
        String project = System.getProperty(GooglePubSubProperties.PROJECT_ID, "test-project");
        String suffix = Long.toHexString(System.nanoTime());
        String topic = "camel-refresh-" + suffix;
        String subscription = "camel-refresh-sub-" + suffix;
        createTopicAndSubscription(project, topic, subscription);

        ProjectTopicName topicName = ProjectTopicName.of(project, topic);
        ProjectSubscriptionName subscriptionName = ProjectSubscriptionName.of(project, subscription);
        Publisher publisher = Publisher.newBuilder(topicName)
                .setChannelProvider(channelProvider())
                .setCredentialsProvider(NoCredentialsProvider.create())
                .build();

        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        AtomicInteger notifications = new AtomicInteger();
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.getVaultConfiguration().gcp().setSecrets("tracked-secret");
        addStubPropertiesFunction(context);
        context.getRegistry().bind("blockingRotationProbe", (SecretRotationAware) source -> {
            notifications.incrementAndGet();
            callbackEntered.countDown();
            if (!releaseCallback.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out waiting to release the in-flight rotation callback");
            }
        });
        context.start();

        CountDownLatch shutdownEntered = new CountDownLatch(1);
        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask() {
            @Override
            protected void doShutdown() throws Exception {
                shutdownEntered.countDown();
                super.doShutdown();
            }
        };
        task.setCamelContext(context);
        task.subscriberFactory = () -> Subscriber.newBuilder(subscriptionName, task.new FilteringEventMessageReceiver())
                .setChannelProvider(channelProvider())
                .setCredentialsProvider(NoCredentialsProvider.create())
                .build();

        ExecutorService stopper = Executors.newSingleThreadExecutor();
        try {
            task.start();
            task.run(); // starts the streaming pull and waits for the Subscriber to become RUNNING
            PubsubMessage message = PubsubMessage.newBuilder()
                    .putAttributes("eventType", "SECRET_VERSION_ADD")
                    .putAttributes("secretId", "projects/" + project + "/secrets/tracked-secret")
                    .build();
            publisher.publish(message).get(10, TimeUnit.SECONDS);
            assertTrue(callbackEntered.await(15, TimeUnit.SECONDS),
                    "the real subscriber must invoke the refresh callback");

            var shutdown = stopper.submit(task::shutdown);
            assertTrue(shutdownEntered.await(5, TimeUnit.SECONDS),
                    "the task shutdown hook must run while refresh is in flight");
            assertThrows(TimeoutException.class, () -> shutdown.get(100, TimeUnit.MILLISECONDS),
                    "shutdown must wait for the active provider callback to leave its processing critical section");
            releaseCallback.countDown();
            shutdown.get(10, TimeUnit.SECONDS);

            assertEquals(1, notifications.get());
            assertEquals(1, reload.getReloadCounter());
            assertTrue(task.getUpdates().isEmpty(), "shutdown clears the task's in-memory update state");
        } finally {
            releaseCallback.countDown();
            stopper.shutdownNow();
            task.shutdown();
            publisher.shutdown();
            context.stop();
        }
    }

    @Test
    void criticalRefreshFailureDoesNotExposeSecretMaterial() throws Exception {
        String secretMaterial = "gcp-test-secret-material-must-not-leak";
        String project = System.getProperty(GooglePubSubProperties.PROJECT_ID, "test-project");
        String suffix = Long.toHexString(System.nanoTime());
        String topic = "camel-refresh-failure-" + suffix;
        String subscription = "camel-refresh-failure-sub-" + suffix;
        createTopicAndSubscription(project, topic, subscription);

        ProjectTopicName topicName = ProjectTopicName.of(project, topic);
        ProjectSubscriptionName subscriptionName = ProjectSubscriptionName.of(project, subscription);
        Publisher publisher = Publisher.newBuilder(topicName)
                .setChannelProvider(channelProvider())
                .setCredentialsProvider(NoCredentialsProvider.create())
                .build();
        DefaultCamelContext context = new DefaultCamelContext();
        DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
        context.addService(reload);
        context.getVaultConfiguration().gcp().setSecrets("tracked-secret");
        addStubPropertiesFunction(context);
        context.getRegistry().bind("failingRotationProbe", (SecretRotationAware) source -> {
            throw new SecretRotationException(secretMaterial);
        });
        context.start();

        PubsubReloadTriggerTask task = new PubsubReloadTriggerTask();
        task.setCamelContext(context);
        task.subscriberFactory = () -> Subscriber.newBuilder(subscriptionName, task.new FilteringEventMessageReceiver())
                .setChannelProvider(channelProvider())
                .setCredentialsProvider(NoCredentialsProvider.create())
                .build();
        try {
            task.start();
            task.run();
            PubsubMessage message = PubsubMessage.newBuilder()
                    .putAttributes("eventType", "SECRET_VERSION_ADD")
                    .putAttributes("secretId", "projects/" + project + "/secrets/tracked-secret")
                    .build();
            publisher.publish(message).get(10, TimeUnit.SECONDS);

            Awaitility.await().atMost(20, TimeUnit.SECONDS).until(() -> reload.getFailedCounter() > 0);
            assertTrue(reload.getFailedCounter() >= 1, "the real Pub/Sub callback must record a failed refresh");
            assertEquals("Secret rotation listener failed", reload.getLastError().getMessage());
            assertFalse(reload.getLastError().toString().contains(secretMaterial));
        } finally {
            task.shutdown();
            publisher.shutdown();
            context.stop();
        }
    }
}
