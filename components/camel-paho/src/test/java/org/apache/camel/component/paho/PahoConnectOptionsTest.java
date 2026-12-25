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

import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PahoConnectOptionsTest {

    @Test
    void userNameWithoutPasswordIsSent() {
        PahoConfiguration configuration = new PahoConfiguration();
        configuration.setUserName("scott");

        MqttConnectOptions options = PahoEndpoint.createMqttConnectOptions(configuration);

        assertThat(options.getUserName()).isEqualTo("scott");
        assertThat(options.getPassword()).isNull();
    }

    @Test
    void userNameAndPasswordAreSent() {
        PahoConfiguration configuration = new PahoConfiguration();
        configuration.setUserName("scott");
        configuration.setPassword("tiger");

        MqttConnectOptions options = PahoEndpoint.createMqttConnectOptions(configuration);

        assertThat(options.getUserName()).isEqualTo("scott");
        assertThat(options.getPassword()).containsExactly('t', 'i', 'g', 'e', 'r');
    }

    @Test
    void passwordWithoutUserNameIsNotSent() {
        PahoConfiguration configuration = new PahoConfiguration();
        configuration.setPassword("tiger");

        MqttConnectOptions options = PahoEndpoint.createMqttConnectOptions(configuration);

        assertThat(options.getUserName()).isNull();
        assertThat(options.getPassword()).isNull();
    }
}
