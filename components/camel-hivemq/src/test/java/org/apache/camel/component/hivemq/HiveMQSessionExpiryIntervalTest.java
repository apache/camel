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

import com.hivemq.client.mqtt.MqttVersion;
import com.hivemq.client.mqtt.mqtt5.message.connect.Mqtt5Connect;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HiveMQSessionExpiryIntervalTest {

    private DefaultCamelContext camelContext;

    @BeforeEach
    void setUp() {
        camelContext = new DefaultCamelContext();
    }

    @AfterEach
    void tearDown() {
        camelContext.stop();
    }

    @Test
    @DisplayName("By default the MQTT 5 CONNECT has session expiry interval 0, so the session ends on disconnect")
    void defaultSessionExpiryInterval() {
        camelContext.start();
        HiveMQEndpoint endpoint = camelContext.getEndpoint("hivemq:test", HiveMQEndpoint.class);

        assertThat(endpoint.getConfiguration().getSessionExpiryInterval()).isZero();
        Mqtt5Connect connect = connectMessage(endpoint, true);
        assertThat(connect.isCleanStart()).isTrue();
        assertThat(connect.getSessionExpiryInterval()).isZero();
    }

    @Test
    @DisplayName("The sessionExpiryInterval endpoint option is sent in the MQTT 5 CONNECT")
    void endpointSessionExpiryInterval() {
        camelContext.start();
        HiveMQEndpoint endpoint = camelContext.getEndpoint(
                "hivemq:test?cleanStart=false&sessionExpiryInterval=3600", HiveMQEndpoint.class);

        Mqtt5Connect connect = connectMessage(endpoint, endpoint.getConfiguration().isCleanStart());
        assertThat(connect.isCleanStart()).isFalse();
        assertThat(connect.getSessionExpiryInterval()).isEqualTo(3600L);
    }

    @Test
    @DisplayName("The sessionExpiryInterval component option applies to the endpoints, which can replace it")
    void componentSessionExpiryInterval() {
        HiveMQComponent component = new HiveMQComponent();
        component.getConfiguration().setSessionExpiryInterval(Mqtt5Connect.NO_SESSION_EXPIRY);
        camelContext.addComponent("hivemq", component);
        camelContext.start();

        HiveMQEndpoint inherited = camelContext.getEndpoint("hivemq:test", HiveMQEndpoint.class);
        assertThat(connectMessage(inherited, false).getSessionExpiryInterval()).isEqualTo(Mqtt5Connect.NO_SESSION_EXPIRY);

        HiveMQEndpoint replaced = camelContext.getEndpoint("hivemq:other?sessionExpiryInterval=60", HiveMQEndpoint.class);
        assertThat(connectMessage(replaced, false).getSessionExpiryInterval()).isEqualTo(60L);
    }

    @ParameterizedTest
    @ValueSource(longs = { -1L, 4294967296L })
    @DisplayName("A sessionExpiryInterval out of the MQTT 5 range fails the startup of the route")
    void invalidSessionExpiryIntervalFailsStartup(long sessionExpiryInterval) throws Exception {
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("hivemq:test?sessionExpiryInterval=" + sessionExpiryInterval).to("mock:result");
            }
        });

        assertThatThrownBy(() -> camelContext.start())
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .rootCause()
                .hasMessageContaining("sessionExpiryInterval must be between 0 and 4294967295 seconds, was: "
                                      + sessionExpiryInterval);
    }

    @Test
    @DisplayName("With MQTT 3.1.1 the sessionExpiryInterval is ignored and the endpoint starts")
    void mqtt311IgnoresSessionExpiryInterval() {
        camelContext.start();
        HiveMQEndpoint endpoint = camelContext.getEndpoint(
                "hivemq:test?mqttVersion=MQTT_3_1_1&sessionExpiryInterval=3600", HiveMQEndpoint.class);

        assertThat(endpoint.getConfiguration().getMqttVersion()).isEqualTo(MqttVersion.MQTT_3_1_1);
        HiveMQClientAdapter client = endpoint.createClient();
        try {
            assertThat(client).isInstanceOf(Mqtt3ClientAdapter.class);
        } finally {
            client.stop();
        }
    }

    private static Mqtt5Connect connectMessage(HiveMQEndpoint endpoint, boolean cleanStart) {
        HiveMQClientAdapter client = endpoint.createClient();
        try {
            assertThat(client).isInstanceOf(Mqtt5ClientAdapter.class);
            return ((Mqtt5ClientAdapter) client).connectMessage(cleanStart);
        } finally {
            client.stop();
        }
    }
}
