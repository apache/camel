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
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * The deprecated executorServiceTimeout option has no effect, but a URI that sets it still starts.
 */
class PahoExecutorServiceTimeoutTest {

    @Test
    void uriWithExecutorServiceTimeoutStarts() throws Exception {
        MqttClient client = mock(MqttClient.class);
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("myClient", client);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").to("paho:out?executorServiceTimeout=5&client=#myClient");
                    from("paho:in?executorServiceTimeout=5&client=#myClient").to("log:in");
                }
            });
            context.start();

            PahoEndpoint endpoint = context.getEndpoint("paho:out?executorServiceTimeout=5&client=#myClient",
                    PahoEndpoint.class);
            assertThat(endpoint.getConfiguration().getExecutorServiceTimeout()).isEqualTo(5);

            context.createProducerTemplate().sendBody("direct:start", "Hello");

            verify(client).subscribe(eq("in"), anyInt());
            verify(client).publish(eq("out"), any(MqttMessage.class));
        }
    }
}
