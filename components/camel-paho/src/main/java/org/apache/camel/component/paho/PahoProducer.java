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

import java.util.concurrent.RejectedExecutionException;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.support.DefaultAsyncProducer;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Deprecated(since = "4.21")
public class PahoProducer extends DefaultAsyncProducer {

    private static final Logger LOG = LoggerFactory.getLogger(PahoProducer.class);

    private volatile MqttClient client;
    private volatile String clientId;
    private volatile boolean stopClient;
    private volatile MqttConnectOptions connectOptions;

    public PahoProducer(PahoEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        if (!isRunAllowed()) {
            exchange.setException(new RejectedExecutionException());
        } else {
            try {
                String topic
                        = exchange.getIn().getHeader(PahoConstants.CAMEL_PAHO_OVERRIDE_TOPIC, getEndpoint().getTopic(),
                                String.class);
                int qos = exchange.getIn().getHeader(PahoConstants.CAMEL_PAHO_MSG_QOS,
                        getEndpoint().getConfiguration().getQos(),
                        Integer.class);
                boolean retained = exchange.getIn().getHeader(PahoConstants.CAMEL_PAHO_MSG_RETAINED,
                        getEndpoint().getConfiguration().isRetained(), Boolean.class);
                byte[] payload = exchange.getIn().getMandatoryBody(byte[].class);

                MqttMessage message = new MqttMessage(payload);
                message.setQos(qos);
                message.setRetained(retained);

                LOG.debug("Publishing to topic: {}, qos: {}, retrained: {}", topic, qos, retained);
                client.publish(topic, message);
            } catch (InvalidPayloadException | MqttException e) {
                exchange.setException(e);
            }
        }

        callback.done(true);
        return true;
    }

    @Override
    public PahoEndpoint getEndpoint() {
        return (PahoEndpoint) super.getEndpoint();
    }

    public MqttClient getClient() {
        return client;
    }

    public void setClient(MqttClient client) {
        this.client = client;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        connectOptions = PahoEndpoint.createMqttConnectOptions(getEndpoint().getConfiguration());

        // a client set by the client option is used as is: Camel does not connect, disconnect or close it
        stopClient = client == null;
        if (stopClient) {
            clientId = getEndpoint().getConfiguration().getClientId();
            if (clientId == null) {
                clientId = "camel-" + MqttClient.generateClientId();
            }
            MqttClient ownClient = createClient();
            try {
                LOG.debug("Connecting client: {} to broker: {}", clientId, getEndpoint().getConfiguration().getBrokerUrl());
                ownClient.connect(connectOptions);
            } catch (Exception startException) {
                stopClient = false;
                throw closeOwnedClient(ownClient, startException);
            }
            client = ownClient;
        }
    }

    @Override
    protected void doStop() throws Exception {
        MqttClient ownedClient = stopClient ? client : null;
        Exception stopException = null;
        try {
            super.doStop();

            if (ownedClient != null && ownedClient.isConnected()) {
                LOG.debug("Disconnecting client: {} from broker: {}", clientId,
                        getEndpoint().getConfiguration().getBrokerUrl());
                ownedClient.disconnect();
            }
        } catch (Exception e) {
            stopException = e;
        } finally {
            stopClient = false;
            if (ownedClient != null) {
                // an externally provided client is kept, so that the producer uses it again when it starts again
                client = null;
                stopException = closeOwnedClient(ownedClient, stopException);
            }
        }
        if (stopException != null) {
            throw stopException;
        }
    }

    MqttClient createClient() throws MqttException {
        return new MqttClient(
                getEndpoint().getConfiguration().getBrokerUrl(),
                clientId,
                PahoEndpoint.createMqttClientPersistence(getEndpoint().getConfiguration()));
    }

    private static Exception closeOwnedClient(MqttClient ownedClient, Exception primaryException) {
        try {
            ownedClient.close(true);
        } catch (Exception closeException) {
            if (primaryException == null) {
                return closeException;
            }
            primaryException.addSuppressed(closeException);
        }
        return primaryException;
    }

}
