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
package org.apache.camel.component.paho;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttClientPersistence;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.eclipse.paho.client.mqttv3.persist.MqttDefaultFilePersistence;

/**
 * Send and receive messages to and from MQTT 3.1 and 3.1.1 brokers using the Eclipse Paho MQTT client.
 */
@UriEndpoint(firstVersion = "2.16.0", scheme = "paho", title = "Paho", category = { Category.MESSAGING, Category.IOT },
             syntax = "paho:topic", headersClass = PahoConstants.class)
@Deprecated(since = "4.21")
@BodyTypes(consumerOut = @BodyType(value = Carrier.BYTES, javaType = "byte[]", description = "The payload of the MQTT message"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "What converts to a byte array: text, bytes, a stream or a file, sent as"
                                                + " the payload. A Map, a POJO or no body fails: marshal it first"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class PahoEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    // Configuration members
    @UriPath(description = "The MQTT topic. The consumer subscribes to it as a topic filter, which can contain the"
                           + " wildcards + (one topic level) and # (all remaining levels). The producer publishes to it"
                           + " as a topic name, which cannot contain wildcards, unless the CamelPahoOverrideTopic header"
                           + " sets another topic.")
    @Metadata(required = true)
    private final String topic;
    @UriParam
    private final PahoConfiguration configuration;
    @UriParam(label = "advanced",
              description = "An existing org.eclipse.paho.client.mqttv3.MqttClient, already connected, that the consumer"
                            + " and producer of this endpoint use instead of creating their own client."
                            + " Camel does not connect, disconnect or close this client, and does not apply the connection"
                            + " options to it, such as brokerUrl, clientId, persistence, keepAliveInterval, automaticReconnect,"
                            + " the will and the security options.")
    private volatile MqttClient client;

    public PahoEndpoint(String uri, String topic, PahoComponent component, PahoConfiguration configuration) {
        super(uri, component);
        this.topic = topic;
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() throws Exception {
        PahoProducer producer = new PahoProducer(this);
        producer.setClient(client);
        return producer;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        PahoConsumer consumer = new PahoConsumer(this, processor);
        consumer.setClient(client);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public String getServiceUrl() {
        return configuration.getBrokerUrl();
    }

    @Override
    public String getServiceProtocol() {
        return "mqtt";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        Map<String, String> map = new HashMap<>();
        if (configuration.getClientId() != null) {
            map.put("clientId", configuration.getClientId());
        }
        if (configuration.getUserName() != null) {
            map.put("username", configuration.getUserName());
        }
        return map.isEmpty() ? null : map;
    }

    @Override
    public PahoComponent getComponent() {
        return (PahoComponent) super.getComponent();
    }

    public String getTopic() {
        return topic;
    }

    protected static MqttConnectOptions createMqttConnectOptions(PahoConfiguration config) {
        MqttConnectOptions mq = new MqttConnectOptions();
        // MQTT allows a user name without a password, but not a password without a user name
        if (ObjectHelper.isNotEmpty(config.getUserName())) {
            mq.setUserName(config.getUserName());
            if (ObjectHelper.isNotEmpty(config.getPassword())) {
                mq.setPassword(config.getPassword().toCharArray());
            }
        }
        mq.setAutomaticReconnect(config.isAutomaticReconnect());
        mq.setCleanSession(config.isCleanSession());
        mq.setConnectionTimeout(config.getConnectionTimeout());
        mq.setExecutorServiceTimeout(config.getExecutorServiceTimeout());
        mq.setCustomWebSocketHeaders(config.getCustomWebSocketHeaders());
        mq.setHttpsHostnameVerificationEnabled(config.isHttpsHostnameVerificationEnabled());
        mq.setKeepAliveInterval(config.getKeepAliveInterval());
        mq.setMaxInflight(config.getMaxInflight());
        mq.setMaxReconnectDelay(config.getMaxReconnectDelay());
        mq.setMqttVersion(config.getMqttVersion());
        mq.setSocketFactory(config.getSocketFactory());
        mq.setSSLHostnameVerifier(config.getSslHostnameVerifier());
        mq.setSSLProperties(config.getSslClientProps());
        if (config.getWillTopic() != null && config.getWillPayload() != null) {
            mq.setWill(config.getWillTopic(),
                    config.getWillPayload().getBytes(),
                    config.getWillQos(),
                    config.isWillRetained());
        }
        if (config.getServerURIs() != null) {
            mq.setServerURIs(config.getServerURIs().split(","));
        }
        return mq;
    }

    protected static MqttClientPersistence createMqttClientPersistence(PahoConfiguration configuration) {
        if (configuration.getPersistence() == PahoPersistence.MEMORY) {
            return new MemoryPersistence();
        } else {
            if (configuration.getFilePersistenceDirectory() != null) {
                return new MqttDefaultFilePersistence(configuration.getFilePersistenceDirectory());
            } else {
                return new MqttDefaultFilePersistence();
            }
        }
    }

    public PahoConfiguration getConfiguration() {
        return configuration;
    }

    public MqttClient getClient() {
        return client;
    }

    /**
     * An existing org.eclipse.paho.client.mqttv3.MqttClient, already connected, that the consumer and producer of this
     * endpoint use instead of creating their own client. Camel does not connect, disconnect or close this client, and
     * does not apply the connection options to it, such as brokerUrl, clientId, persistence, keepAliveInterval,
     * automaticReconnect, the will and the security options.
     */
    public void setClient(MqttClient client) {
        this.client = client;
    }
}
