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
package org.apache.camel.component.hivemq;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import com.hivemq.client.mqtt.MqttClient;
import com.hivemq.client.mqtt.MqttVersion;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt3.Mqtt3BlockingClient;
import com.hivemq.client.mqtt.mqtt5.Mqtt5BlockingClient;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.infra.hivemq.services.HiveMQService;
import org.apache.camel.test.infra.hivemq.services.HiveMQServiceFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * CAMEL-29173: a consumer with a session that the broker keeps gets the messages that arrive while it is not connected.
 */
public abstract class AbstractHiveMQKeptSessionIT extends CamelTestSupport {

    @RegisterExtension
    public static HiveMQService service = HiveMQServiceFactory.createService();

    // more than the client and the executor of the consumer buffer
    private static final int MANY = 400;

    private final String id = UUID.randomUUID().toString();
    private final String topic = "kept/" + id;
    private final List<String> received = new CopyOnWriteArrayList<>();
    private Mqtt5BlockingClient publisher;

    protected abstract MqttVersion mqttVersion();

    @BeforeEach
    void connectPublisher() {
        publisher = MqttClient.builder().useMqttVersion5().serverHost(host()).serverPort(port()).buildBlocking();
        publisher.connect();
    }

    @AfterEach
    void disconnectPublisher() {
        publisher.disconnect();
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 3 })
    void messagesThatArriveWhileTheRouteIsStopped(int concurrentConsumers) throws Exception {
        addRoute(topic, "&concurrentConsumers=" + concurrentConsumers);
        publish(topic, 1, 1);
        awaitReceived(1, concurrentConsumers == 1);

        for (int i = 0; i < 2; i++) {
            context.getRouteController().stopRoute("kept");
            received.clear();
            publish(topic, 1, MANY);
            context.getRouteController().startRoute("kept");
            awaitReceived(MANY, concurrentConsumers == 1);
        }

        // and the ones that arrive after that
        received.clear();
        publish(topic, 1, 5);
        awaitReceived(5, concurrentConsumers == 1);
    }

    @Test
    void messagesThatArriveAfterTheConnectionEndedWithoutAStop() throws Exception {
        // as an application that was killed: the broker still has the subscription
        otherClientWithTheSession(topic);
        publish(topic, 1, MANY);

        addRoute(topic, "");

        awaitReceived(MANY, true);
    }

    @Test
    void messagesThatWaitWhenTheRouteIsStopped() throws Exception {
        addRoute(topic, "", 20);
        publish(topic, 1, MANY);
        await().atMost(30, TimeUnit.SECONDS).until(() -> received.size() > 5);

        context.getRouteController().stopRoute("kept");
        assertThat(received).hasSizeBetween(1, MANY - 1);
        context.getRouteController().startRoute("kept");

        awaitReceived(MANY, true);
    }

    @Test
    void messagesThatArriveWhileTheClientReconnects() throws Exception {
        addRoute(topic, "");
        publish(topic, 1, 1);
        awaitReceived(1, true);

        // the broker closes the connection of the route, which connects again and gets its session back
        otherClientWithTheSession(topic);
        publish(topic, 2, MANY);

        awaitReceived(MANY, true);
    }

    @Test
    void messagesAfterTheBrokerLostTheSession() throws Exception {
        addRoute(topic, "");
        publish(topic, 1, 1);
        awaitReceived(1, true);

        // removes the session and its subscription: the client subscribes again when it is connected again
        Mqtt5BlockingClient other = MqttClient.builder().useMqttVersion5().identifier(id).serverHost(host()).serverPort(port())
                .buildBlocking();
        other.connectWith().cleanStart(true).send();

        // nothing is stored until then, so send until the first one arrives
        await().atMost(30, TimeUnit.SECONDS).until(() -> {
            publish(topic, 2, 2);
            return received.contains("2");
        });
    }

    @Test
    void messagesOfAnOldSubscriptionAreIgnored() throws Exception {
        String old = "old/" + id;
        otherClientWithTheSession(old);
        publish(old, 1, 3);

        addRoute(topic, "");
        publish(old, 4, 6);
        publish(topic, 1, 5);

        awaitReceived(5, true);
    }

    @Test
    void sharedSubscription() throws Exception {
        addRoute("$share/group/" + topic, "");
        publish(topic, 1, 1);
        awaitReceived(1, true);

        context.getRouteController().stopRoute("kept");
        publish(topic, 2, 20);
        context.getRouteController().startRoute("kept");

        awaitReceived(20, true);
    }

    private void addRoute(String topicFilter, String options) throws Exception {
        addRoute(topicFilter, options, 0);
    }

    private void addRoute(String topicFilter, String options, long delay) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                fromF("hivemq:%s?host=%s&port=%d&mqttVersion=%s&clientId=%s&cleanStart=false%s%s", topicFilter, host(), port(),
                        mqttVersion(), id, mqttVersion() == MqttVersion.MQTT_5_0 ? "&sessionExpiryInterval=3600" : "", options)
                        .routeId("kept")
                        .process(e -> received.add(e.getMessage().getBody(String.class)))
                        .delay(delay).syncDelayed();
            }
        });
    }

    /** Connects with the client identifier of the route, subscribes, and leaves the session at the broker. */
    private void otherClientWithTheSession(String topicFilter) {
        if (mqttVersion() == MqttVersion.MQTT_5_0) {
            Mqtt5BlockingClient client = MqttClient.builder().useMqttVersion5().identifier(id)
                    .serverHost(host()).serverPort(port()).buildBlocking();
            client.connectWith().cleanStart(false).sessionExpiryInterval(3600).send();
            client.subscribeWith().topicFilter(topicFilter).qos(MqttQos.AT_LEAST_ONCE).send();
            client.disconnect();
        } else {
            Mqtt3BlockingClient client = MqttClient.builder().useMqttVersion3().identifier(id)
                    .serverHost(host()).serverPort(port()).buildBlocking();
            client.connectWith().cleanSession(false).send();
            client.subscribeWith().topicFilter(topicFilter).qos(MqttQos.AT_LEAST_ONCE).send();
            client.disconnect();
        }
    }

    private void publish(String toTopic, int from, int to) {
        for (int i = from; i <= to; i++) {
            publisher.publishWith().topic(toTopic).qos(MqttQos.AT_LEAST_ONCE).payload(Integer.toString(i).getBytes()).send();
        }
    }

    /** Each message from 1 to the count, and none of them twice. */
    private void awaitReceived(int count, boolean inOrder) {
        String[] expected = IntStream.rangeClosed(1, count).mapToObj(Integer::toString).toArray(String[]::new);
        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> assertThat(received).hasSizeGreaterThanOrEqualTo(count));
        if (inOrder) {
            assertThat(received).containsExactly(expected);
        } else {
            assertThat(received).containsExactlyInAnyOrder(expected);
        }
    }

    @SuppressWarnings("deprecation")
    private static String host() {
        return service.getMqttHost();
    }

    @SuppressWarnings("deprecation")
    private static int port() {
        return service.getMqttPort();
    }
}
