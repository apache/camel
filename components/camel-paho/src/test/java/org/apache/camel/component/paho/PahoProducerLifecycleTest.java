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

import org.apache.camel.CamelContext;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PahoProducerLifecycleTest {

    @Test
    void externalClientIsKeptOnRestart() throws Exception {
        MqttClient external = mock(MqttClient.class);
        MqttClient created = mock(MqttClient.class);
        PahoProducer producer = createProducer(created);
        producer.setClient(external);

        producer.doStart();
        producer.doStop();
        producer.doStart();

        assertThat(producer.getClient()).isSameAs(external);
        verify(created, never()).connect(any(MqttConnectOptions.class));
        verify(external, never()).connect(any(MqttConnectOptions.class));
        verify(external, never()).disconnect();
        verify(external, never()).close(true);
    }

    @Test
    void stopDisconnectsAndClosesOwnClient() throws Exception {
        MqttClient created = mock(MqttClient.class);
        when(created.isConnected()).thenReturn(true);
        PahoProducer producer = createProducer(created);

        producer.doStart();
        assertThat(producer.getClient()).isSameAs(created);
        verify(created).connect(any(MqttConnectOptions.class));

        producer.doStop();

        verify(created).disconnect();
        verify(created).close(true);
        assertThat(producer.getClient()).isNull();
    }

    @Test
    void stopClosesOwnClientWhenDisconnected() throws Exception {
        MqttClient created = mock(MqttClient.class);
        PahoProducer producer = createProducer(created);

        producer.doStart();
        producer.doStop();

        verify(created, never()).disconnect();
        verify(created).close(true);
    }

    @Test
    void failedStopSuppressesCloseFailure() throws Exception {
        MqttClient created = mock(MqttClient.class);
        MqttException disconnectException = new MqttException(MqttException.REASON_CODE_CLIENT_DISCONNECTING);
        MqttException closeException = new MqttException(MqttException.REASON_CODE_CLIENT_EXCEPTION);
        when(created.isConnected()).thenReturn(true);
        doThrow(disconnectException).when(created).disconnect();
        doThrow(closeException).when(created).close(true);
        PahoProducer producer = createProducer(created);
        producer.doStart();

        MqttException thrown = catchThrowableOfType(MqttException.class, producer::doStop);

        assertThat(thrown).isSameAs(disconnectException);
        assertThat(thrown.getSuppressed()).containsExactly(closeException);
        assertThat(producer.getClient()).isNull();
    }

    @Test
    void failedStartClosesOwnClient() throws Exception {
        MqttClient created = mock(MqttClient.class);
        MqttException connectException = new MqttException(MqttException.REASON_CODE_CLIENT_EXCEPTION);
        doThrow(connectException).when(created).connect(any(MqttConnectOptions.class));
        PahoProducer producer = createProducer(created);

        MqttException thrown = catchThrowableOfType(MqttException.class, producer::doStart);

        assertThat(thrown).isSameAs(connectException);
        verify(created).close(true);
        assertThat(producer.getClient()).isNull();
    }

    private static PahoProducer createProducer(MqttClient createdClient) {
        CamelContext context = mock(CamelContext.class);
        PahoEndpoint endpoint = new PahoEndpoint(
                "pahoest", "test", new PahoComponent(context), new PahoConfiguration());
        return new PahoProducer(endpoint) {
            @Override
            MqttClient createClient() {
                return createdClient;
            }
        };
    }
}
