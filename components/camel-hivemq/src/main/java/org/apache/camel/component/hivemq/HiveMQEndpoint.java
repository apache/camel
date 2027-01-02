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

import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.hivemq.client.mqtt.MqttVersion;
import com.hivemq.client.mqtt.mqtt5.message.connect.Mqtt5Connect;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send messages to and receive messages from an MQTT broker with the HiveMQ MQTT Client.
 */
@UriEndpoint(firstVersion = "4.23.0", scheme = "hivemq", title = "HiveMQ", syntax = "hivemq:topic",
             category = { Category.MESSAGING, Category.IOT }, headersClass = HiveMQConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.BYTES, javaType = "byte[]",
                                   description = "The payload of the MQTT message, an empty byte array for an empty"
                                                 + " payload. The topic is in the CamelHiveMQTopic header"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.NULL },
                                  description = "What converts to a byte array: text, bytes, a stream or a file, sent as"
                                                + " the payload; no body is sent as an empty payload. A Map, a POJO or a"
                                                + " number does not convert and fails the exchange: marshal it first"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class HiveMQEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(HiveMQEndpoint.class);

    @UriPath(description = "The MQTT topic. The consumer subscribes to it as a topic filter, which can contain the"
                           + " wildcards + and #. The producer publishes to it as a topic name without wildcards, and the"
                           + " CamelHiveMQOverrideTopic header replaces it.")
    @Metadata(required = true)
    private String topic;

    @UriParam
    @Metadata(description = "To use a custom HiveMQConfiguration")
    private HiveMQConfiguration configuration;

    public HiveMQEndpoint(String uri, HiveMQComponent component, HiveMQConfiguration configuration, String topic) {
        super(uri, component);
        this.configuration = configuration;
        this.topic = topic;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new HiveMQProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        HiveMQConsumer consumer = new HiveMQConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        long sessionExpiryInterval = configuration.getSessionExpiryInterval();
        if (sessionExpiryInterval < 0 || sessionExpiryInterval > Mqtt5Connect.NO_SESSION_EXPIRY) {
            throw new IllegalArgumentException(
                    "The sessionExpiryInterval must be between 0 and " + Mqtt5Connect.NO_SESSION_EXPIRY
                                               + " seconds, was: " + sessionExpiryInterval);
        }
        if (sessionExpiryInterval > 0 && configuration.getMqttVersion() == MqttVersion.MQTT_3_1_1) {
            LOG.warn("The sessionExpiryInterval option only applies to MQTT 5, and is ignored with MQTT 3.1.1 on endpoint: {}",
                    getEndpointBaseUri());
        }
    }

    /**
     * Whether the broker keeps the session of a consumer that stops, and stores the QoS 1/2 messages that arrive until
     * it connects again. Without a client identifier of its own, the consumer never gets that session back.
     */
    boolean isSessionKept() {
        return !configuration.isCleanStart() && configuration.getClientId() != null
                && (configuration.getMqttVersion() == MqttVersion.MQTT_3_1_1 || configuration.getSessionExpiryInterval() > 0);
    }

    HiveMQClientAdapter createClient() {
        return switch (configuration.getMqttVersion()) {
            case MQTT_3_1_1 -> new Mqtt3ClientAdapter(configuration);
            case MQTT_5_0 -> new Mqtt5ClientAdapter(configuration);
        };
    }

    void connect(HiveMQClientAdapter client) {
        try {
            client.connect(configuration.isCleanStart())
                    .orTimeout(HiveMQConstants.DEFAULT_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .join();
        } catch (CompletionException e) {
            client.stop();
            throw unwrapConnectFailure(e);
        }
    }

    private static RuntimeCamelException unwrapConnectFailure(CompletionException e) {
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        if (cause instanceof TimeoutException) {
            return new RuntimeCamelException("Timed out connecting to the HiveMQ broker", cause);
        }
        return new RuntimeCamelException("Failed to connect to the HiveMQ broker", cause);
    }

    public String getTopic() {
        return topic;
    }

    /**
     * The MQTT topic. The consumer subscribes to it as a topic filter, which can contain the wildcards + and #. The
     * producer publishes to it as a topic name without wildcards, and the CamelHiveMQOverrideTopic header replaces it.
     */
    public void setTopic(String topic) {
        this.topic = topic;
    }

    public HiveMQConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * To use a custom HiveMQConfiguration
     */
    public void setConfiguration(HiveMQConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    public String getServiceUrl() {
        return configuration.getHost() + ":" + configuration.getPort();
    }

    @Override
    public String getServiceProtocol() {
        return "mqtt";
    }
}
