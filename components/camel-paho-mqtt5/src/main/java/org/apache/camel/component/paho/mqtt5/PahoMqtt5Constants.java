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

import org.apache.camel.spi.Metadata;

/**
 * Constants to use when working with Paho MQTT 5 component.
 */
public final class PahoMqtt5Constants {

    /**
     * The name of the topic that the message was published to (with a wildcard or shared subscription, the topic of the
     * message, not the topic filter).
     */
    @Metadata(label = "consumer", description = "The name of the topic that the message was published to (with a wildcard"
                                                + " or shared subscription, the topic of the message, not the topic filter).",
              javaType = "String", important = true)
    public static final String MQTT_TOPIC = "CamelMqttTopic";
    /**
     * The QoS level (0, 1 or 2) with which the broker delivered the message: the lower of the QoS of the publisher and
     * the QoS of the subscription.
     */
    @Metadata(label = "consumer", description = "The QoS level (0, 1 or 2) with which the broker delivered the message: the"
                                                + " lower of the QoS of the publisher and the QoS of the subscription.",
              javaType = "Integer")
    public static final String MQTT_QOS = "CamelMqttQoS";

    public static final String DEFAULT_BROKER_URL = "tcp://localhost:1883";
    public static final int DEFAULT_QOS = 2;

    public static final String CAMEL_PAHO = "CamelPahoMqtt5";
    /**
     * The QoS level (0, 1 or 2) to publish the message with, instead of the qos option.
     */
    @Metadata(label = "producer",
              description = "The QoS level (0, 1 or 2) to publish the message with, instead of the qos option.",
              javaType = "Integer")
    public static final String CAMEL_PAHO_MSG_QOS = CAMEL_PAHO + "Qos";
    /**
     * Whether to publish the message as a retained message, instead of the retained option.
     */
    @Metadata(label = "producer",
              description = "Whether to publish the message as a retained message, instead of the retained option.",
              javaType = "Boolean")
    public static final String CAMEL_PAHO_MSG_RETAINED = CAMEL_PAHO + "Retained";
    /**
     * The topic to publish the message to, instead of the topic of the endpoint.
     */
    @Metadata(label = "producer",
              description = "The topic to publish the message to, instead of the topic of the endpoint.",
              javaType = "String")
    public static final String CAMEL_PAHO_OVERRIDE_TOPIC = CAMEL_PAHO + "OverrideTopic";

    /**
     * Consumer: The properties set on the incoming message. Producer: The publish properties (not the topic alias,
     * which the client assigns) copied into each published message.
     */
    @Metadata(description = "Consumer: The properties set on the incoming message. Producer: The publish properties (not the topic alias, which the client assigns) copied into each published message.",
              javaType = "org.eclipse.paho.mqttv5.common.packet.MqttProperties")
    public static final String CAMEL_PAHO_MSG_PROPERTIES = CAMEL_PAHO + "MsgProperties";

    private PahoMqtt5Constants() {
    }
}
