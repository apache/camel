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

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.hivemq.client.mqtt.MqttVersion;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29173: a broker can send the messages of a session that it has kept together with the CONNACK, so before the
 * consumer has subscribed. How soon a real broker does it depends on the broker, so this test has its own.
 */
class HiveMQStoredMessageAtConnectTest {

    private static final int CONNECT = 1;
    private static final int PUBACK = 4;
    private static final int SUBSCRIBE = 8;

    @ParameterizedTest
    @CsvSource({ "MQTT_5_0,1", "MQTT_5_0,2", "MQTT_3_1_1,1", "MQTT_3_1_1,2" })
    void storedMessageIsRoutedAndAcknowledged(MqttVersion version, int concurrentConsumers) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             DefaultCamelContext context = new DefaultCamelContext()) {
            CompletableFuture<Integer> acknowledged = new CompletableFuture<>();
            Thread broker = new Thread(() -> serve(server, version, acknowledged), "fake-broker");
            broker.setDaemon(true);
            broker.start();

            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    fromF("hivemq:jobs?host=%s&port=%d&mqttVersion=%s&concurrentConsumers=%d&clientId=a&cleanStart=false%s",
                            server.getInetAddress().getHostAddress(), server.getLocalPort(), version, concurrentConsumers,
                            version == MqttVersion.MQTT_5_0 ? "&sessionExpiryInterval=60" : "")
                            .to("mock:result");
                }
            });
            MockEndpoint mock = context.getEndpoint("mock:result", MockEndpoint.class);
            mock.expectedBodiesReceived("stored");

            context.start();

            MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
            assertThat(acknowledged.get(20, TimeUnit.SECONDS)).isEqualTo(7);
        }
    }

    /** One connection of a client that has a session with the message 7. */
    private static void serve(ServerSocket server, MqttVersion version, CompletableFuture<Integer> acknowledged) {
        boolean v5 = version == MqttVersion.MQTT_5_0;
        try (Socket socket = server.accept()) {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            for (int type = in.read(); type != -1; type = in.read()) {
                byte[] packet = in.readNBytes(remainingLength(in));
                switch (type >> 4) {
                    case CONNECT -> {
                        ByteArrayOutputStream both = new ByteArrayOutputStream();
                        // CONNACK with the session present flag
                        both.writeBytes(v5 ? new byte[] { 0x20, 3, 1, 0, 0 } : new byte[] { 0x20, 2, 1, 0 });
                        // PUBLISH with QoS 1 and the packet identifier 7
                        byte[] topic = "jobs".getBytes(StandardCharsets.UTF_8);
                        byte[] payload = "stored".getBytes(StandardCharsets.UTF_8);
                        both.write(0x32);
                        both.write(2 + topic.length + 2 + (v5 ? 1 : 0) + payload.length);
                        both.writeBytes(new byte[] { 0, (byte) topic.length });
                        both.writeBytes(topic);
                        both.writeBytes(v5 ? new byte[] { 0, 7, 0 } : new byte[] { 0, 7 });
                        both.writeBytes(payload);
                        out.write(both.toByteArray());
                    }
                    case SUBSCRIBE -> out.write(v5
                            ? new byte[] { (byte) 0x90, 4, packet[0], packet[1], 0, 1 }
                            : new byte[] { (byte) 0x90, 3, packet[0], packet[1], 1 });
                    case PUBACK -> acknowledged.complete((packet[0] & 0xFF) << 8 | packet[1] & 0xFF);
                    default -> {
                        // nothing to answer
                    }
                }
                out.flush();
            }
        } catch (IOException e) {
            acknowledged.completeExceptionally(e);
        }
    }

    private static int remainingLength(DataInputStream in) throws IOException {
        int length = 0;
        for (int shift = 0;; shift += 7) {
            int b = in.readUnsignedByte();
            length |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return length;
            }
        }
    }
}
