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

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.eclipse.paho.mqttv5.client.MqttClient;

/**
 * Component to integrate with the Eclipse Paho MQTT v5 library.
 */
@Component("paho-mqtt5")
public class PahoMqtt5Component extends DefaultComponent {

    @Metadata(description = "The shared configuration that each endpoint copies its options from. The options of the"
                            + " endpoint URI override the copied values.")
    private PahoMqtt5Configuration configuration = new PahoMqtt5Configuration();

    @Metadata(label = "advanced",
              description = "A shared org.eclipse.paho.mqttv5.client.MqttClient, already connected, that the consumers"
                            + " and producers of all endpoints use instead of creating their own clients."
                            + " Camel does not connect, disconnect or close this client, and does not apply the connection"
                            + " options to it, such as brokerUrl, clientId, persistence, keepAliveInterval, automaticReconnect,"
                            + " the will and the security options.")
    private MqttClient client;

    public PahoMqtt5Component() {
        this(null);
    }

    public PahoMqtt5Component(CamelContext context) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        // Each endpoint can have its own configuration so make
        // a copy of the configuration
        PahoMqtt5Configuration configuration = getConfiguration().copy();

        PahoMqtt5Endpoint answer = new PahoMqtt5Endpoint(uri, remaining, this, configuration);
        answer.setClient(client);

        setProperties(answer, parameters);
        return answer;
    }

    public PahoMqtt5Configuration getConfiguration() {
        return configuration;
    }

    /**
     * The shared configuration that each endpoint copies its options from. The options of the endpoint URI override the
     * copied values.
     */
    public void setConfiguration(PahoMqtt5Configuration configuration) {
        this.configuration = configuration;
    }

    public MqttClient getClient() {
        return client;
    }

    /**
     * A shared org.eclipse.paho.mqttv5.client.MqttClient, already connected, that the consumers and producers of all
     * endpoints use instead of creating their own clients. Camel does not connect, disconnect or close this client, and
     * does not apply the connection options to it, such as brokerUrl, clientId, persistence, keepAliveInterval,
     * automaticReconnect, the will and the security options.
     */
    public void setClient(MqttClient client) {
        this.client = client;
    }

}
