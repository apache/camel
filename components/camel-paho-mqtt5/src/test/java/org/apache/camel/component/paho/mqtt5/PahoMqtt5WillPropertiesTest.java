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
package org.apache.camel.component.paho.mqtt5;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.eclipse.paho.mqttv5.client.MqttConnectionOptions;
import org.eclipse.paho.mqttv5.common.packet.MqttConnect;
import org.eclipse.paho.mqttv5.common.packet.MqttProperties;
import org.eclipse.paho.mqttv5.common.packet.MqttWireMessage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The MQTT 5 properties of the will message are sent in the CONNECT packet, which the Paho client builds from the will
 * properties of the connection options, not from the properties of the will message.
 */
class PahoMqtt5WillPropertiesTest {

    @Test
    void willPropertiesAreSentWithTheConnect() throws Exception {
        MqttProperties willProperties = new MqttProperties();
        willProperties.setWillDelayInterval(30L);
        willProperties.setMessageExpiryInterval(120L);
        willProperties.setContentType("text/plain");

        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("willProps", willProperties);
            context.start();

            PahoMqtt5Endpoint endpoint = context.getEndpoint(
                    "paho-mqtt5:test?willTopic=status&willPayload=offline&willMqttProperties=#willProps",
                    PahoMqtt5Endpoint.class);
            MqttConnectionOptions options = endpoint.createMqttConnectionOptions();

            assertThat(options.getWillMessageProperties()).isSameAs(willProperties);

            // build, encode and decode the CONNECT packet the way the Paho client does
            MqttConnect connect = new MqttConnect(
                    "camel", options.getMqttVersion(), options.isCleanStart(), options.getKeepAliveInterval(),
                    options.getConnectionProperties(), options.getWillMessageProperties());
            connect.setWillDestination(options.getWillDestination());
            connect.setWillMessage(options.getWillMessage());

            byte[] header = connect.getHeader();
            byte[] payload = connect.getPayload();
            byte[] packet = new byte[header.length + payload.length];
            System.arraycopy(header, 0, packet, 0, header.length);
            System.arraycopy(payload, 0, packet, header.length, payload.length);
            MqttConnect decoded = (MqttConnect) MqttWireMessage.createWireMessage(packet);

            MqttProperties sent = decoded.getWillProperties();
            assertThat(sent.getWillDelayInterval()).isEqualTo(30L);
            assertThat(sent.getMessageExpiryInterval()).isEqualTo(120L);
            assertThat(sent.getContentType()).isEqualTo("text/plain");
            assertThat(decoded.getWillMessage().getPayload()).isEqualTo("offline".getBytes());
        }
    }

    @Test
    void noWillPropertiesWithoutWillMessage() throws Exception {
        MqttProperties willProperties = new MqttProperties();
        willProperties.setWillDelayInterval(30L);

        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("willProps", willProperties);
            context.start();

            PahoMqtt5Endpoint endpoint = context.getEndpoint(
                    "paho-mqtt5:test?willMqttProperties=#willProps", PahoMqtt5Endpoint.class);
            MqttConnectionOptions options = endpoint.createMqttConnectionOptions();

            assertThat(options.getWillMessage()).isNull();
            assertThat(options.getWillMessageProperties()).isNotSameAs(willProperties);
        }
    }
}
