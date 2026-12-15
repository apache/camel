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
package org.apache.camel.component.salesforce.internal.streaming;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.component.salesforce.AuthenticationType;
import org.apache.camel.component.salesforce.SalesforceComponent;
import org.apache.camel.component.salesforce.SalesforceEndpoint;
import org.apache.camel.component.salesforce.SalesforceEndpointConfig;
import org.apache.camel.component.salesforce.StreamingApiConsumer;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.ExceptionHandler;
import org.cometd.bayeux.client.ClientSessionChannel.MessageListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A subscription that the server rejects is retried on the next successful connect. Runs against {@link StubServer}, no
 * Salesforce org needed.
 */
class SubscriptionHelperSubscriptionFailureTest {

    private static final String COMETD = "/cometd/" + SalesforceEndpointConfig.DEFAULT_VERSION;
    private static final String CHANNEL = "/topic/Contact";

    private final SalesforceEndpointConfig config = new SalesforceEndpointConfig();
    private final BlockingQueue<String> connectReplies = new LinkedBlockingDeque<>();
    private final AtomicInteger subscribeReplies = new AtomicInteger();

    private StubServer server;
    private CamelContext camel;
    private SalesforceComponent salesforce;
    private SubscriptionHelper subscription;

    @BeforeEach
    void start() throws Exception {
        server = new StubServer();
        final String instanceUrl = "http://localhost:" + server.port();
        server.replyTo("POST", "/services/oauth2/token", """
                {
                  "instance_url": "%s",
                  "access_token": "00D4100000xxxxx!faketoken",
                  "id": "https://login.salesforce.com/id/00D4100000xxxxxxxx/0054100000xxxxxxxx"
                }""".formatted(instanceUrl));
        server.replyTo("GET", "/services/oauth2/revoke", 200);
        server.replyTo("POST", COMETD + "/handshake", """
                [
                  {
                    "ext": {"replay": true, "payload.format": true},
                    "minimumVersion": "1.0",
                    "clientId": "5ra4927ikfky6cb12juthkpofeu8",
                    "supportedConnectionTypes": ["long-polling"],
                    "channel": "/meta/handshake",
                    "id": "$id",
                    "version": "1.0",
                    "successful": true
                  }
                ]""");
        server.replyTo("POST", COMETD + "/connect", req -> req.contains("\"timeout\":0"), """
                [
                  {
                    "clientId": "5ra4927ikfky6cb12juthkpofeu8",
                    "advice": {"interval": 0, "timeout": 110000, "reconnect": "retry"},
                    "channel": "/meta/connect",
                    "id": "$id",
                    "successful": true
                  }
                ]""");
        server.replyTo("POST", COMETD + "/connect", connectReplies);
        server.replyTo("POST", COMETD + "/unsubscribe", """
                [
                  {
                    "clientId": "5ra4927ikfky6cb12juthkpofeu8",
                    "channel": "/meta/unsubscribe",
                    "id": "$id",
                    "subscription": "%s",
                    "successful": true
                  }
                ]""".formatted(CHANNEL));
        server.replyTo("POST", COMETD + "/disconnect", """
                [
                  {
                    "clientId": "5ra4927ikfky6cb12juthkpofeu8",
                    "channel": "/meta/disconnect",
                    "id": "$id",
                    "successful": true
                  }
                ]""");
        server.stubsAsDefaults();

        camel = new DefaultCamelContext();
        camel.start();
        salesforce = new SalesforceComponent(camel);
        salesforce.setLoginUrl(instanceUrl);
        salesforce.setClientId("clientId");
        salesforce.setClientSecret("clientSecret");
        salesforce.setRefreshToken("refreshToken");
        salesforce.setAuthenticationType(AuthenticationType.REFRESH_TOKEN);
        salesforce.setConfig(config);
        salesforce.start();
        subscription = new SubscriptionHelper(salesforce);
        subscription.start();

        subscription.client.getChannel("/meta/subscribe").addListener((MessageListener) (channel, message) -> {
            if (CHANNEL.equals(message.get("subscription"))) {
                subscribeReplies.incrementAndGet();
            }
        });
    }

    @AfterEach
    void stop() {
        if (subscription != null) {
            subscription.stop();
        }
        if (salesforce != null) {
            salesforce.stop();
        }
        if (camel != null) {
            camel.stop();
        }
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void shouldResubscribeOnConnectAfterSubscriptionFailure() {
        var handler = mock(ExceptionHandler.class);
        var consumer = createConsumer(handler);

        replyToSubscribe(false);
        subscription.subscribe(consumer);
        verify(handler, timeout(10000)).handleException(anyString(), any(SalesforceException.class));
        assertThat(subscription.client.getChannel(CHANNEL).getSubscribers()).isEmpty();

        replyToSubscribe(true);
        connectSuccessfully();

        // subscribe() adds the listener before the request is sent, so wait for the reply
        await().atMost(10, SECONDS).until(() -> subscribeReplies.get() >= 2);
        assertThat(subscribeReplies).hasValue(2);
        assertThat(subscription.client.getChannel(CHANNEL).getSubscribers()).hasSize(1);
    }

    @Test
    void shouldResubscribeAllConsumersOfChannelAfterSubscriptionFailure() {
        var handlerA = mock(ExceptionHandler.class);
        var handlerB = mock(ExceptionHandler.class);
        var consumerA = createConsumer(handlerA);
        var consumerB = createConsumer(handlerB);

        // only the first subscribe of a channel goes to the server, the second one is local to the client
        var rejections = new LinkedBlockingDeque<String>();
        server.reset();
        server.replyTo("POST", COMETD + "/subscribe", req -> req.contains(CHANNEL), rejections);
        subscription.subscribe(consumerA);
        subscription.subscribe(consumerB);
        // reject only once B is subscribed too, otherwise B's subscribe goes to the server as well
        rejections.add(subscribeReply(false));
        verify(handlerA, timeout(10000)).handleException(anyString(), any(SalesforceException.class));
        verify(handlerB, timeout(10000)).handleException(anyString(), any(SalesforceException.class));
        // the rejection removes only consumer A's listener, the retry unsubscribes B and subscribes again in one batch
        assertThat(subscription.client.getChannel(CHANNEL).getSubscribers()).hasSize(1);

        replyToSubscribe(true);
        var batches = new LinkedBlockingDeque<String>();
        // records each batched request, and matches all of them
        server.replyTo("POST", COMETD, req -> batches.add(req), """
                [
                  {
                    "clientId": "5ra4927ikfky6cb12juthkpofeu8",
                    "channel": "/meta/unsubscribe",
                    "id": "$id",
                    "subscription": "%1$s",
                    "successful": true
                  },
                  {
                    "clientId": "5ra4927ikfky6cb12juthkpofeu8",
                    "channel": "/meta/subscribe",
                    "id": "$id2",
                    "subscription": "%1$s",
                    "successful": true
                  }
                ]""".formatted(CHANNEL));
        connectSuccessfully();

        // subscribe() adds the listeners before the request is sent, so wait for the reply
        await().atMost(10, SECONDS).until(() -> subscribeReplies.get() >= 2);
        assertThat(subscribeReplies).hasValue(2);
        assertThat(subscription.client.getChannel(CHANNEL).getSubscribers()).hasSize(2);
        assertThat(batches).singleElement().satisfies(batch -> {
            assertThat(batch).contains("/meta/unsubscribe", "/meta/subscribe");
            assertThat(batch.indexOf("/meta/unsubscribe")).isLessThan(batch.indexOf("/meta/subscribe"));
        });
    }

    @Test
    void shouldNotAddListenerTwiceWhenConsumerSubscribesAgain() {
        var consumer = createConsumer(mock(ExceptionHandler.class));

        replyToSubscribe(true);
        subscription.subscribe(consumer);
        await().atMost(10, SECONDS).until(() -> subscribeReplies.get() == 1);

        subscription.subscribe(consumer);

        assertThat(subscription.client.getChannel(CHANNEL).getSubscribers()).hasSize(1);
    }

    private StreamingApiConsumer createConsumer(ExceptionHandler handler) {
        var endpoint = mock(SalesforceEndpoint.class);
        when(endpoint.getConfiguration()).thenReturn(config);
        when(endpoint.getComponent()).thenReturn(salesforce);
        when(endpoint.getTopicName()).thenReturn("Contact");

        var consumer = mock(StreamingApiConsumer.class);
        when(consumer.getTopicName()).thenReturn("Contact");
        when(consumer.getEndpoint()).thenReturn(endpoint);
        when(consumer.getExceptionHandler()).thenReturn(handler);
        return consumer;
    }

    private void replyToSubscribe(boolean successful) {
        server.reset();
        server.replyTo("POST", COMETD + "/subscribe", req -> req.contains(CHANNEL), subscribeReply(successful));
    }

    private static String subscribeReply(boolean successful) {
        return """
                [
                  {
                    "clientId": "5ra4927ikfky6cb12juthkpofeu8",
                    "channel": "/meta/subscribe",
                    "id": "$id",
                    "subscription": "%s",
                    "successful": %s
                  }
                ]""".formatted(CHANNEL, successful);
    }

    private void connectSuccessfully() {
        connectReplies.add("""
                [
                  {
                    "clientId": "5ra4927ikfky6cb12juthkpofeu8",
                    "channel": "/meta/connect",
                    "id": "$id",
                    "successful": true
                  }
                ]""");
    }
}
