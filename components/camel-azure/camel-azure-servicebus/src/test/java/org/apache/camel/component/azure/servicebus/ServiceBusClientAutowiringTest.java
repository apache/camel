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
package org.apache.camel.component.azure.servicebus;

import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.azure.servicebus.client.ServiceBusClientFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A single client bean in the registry is not used by every endpoint: a ServiceBusProcessorClient hands its messages to
 * its own callback, and a ServiceBusSenderClient sends to its own queue or topic.
 */
class ServiceBusClientAutowiringTest extends CamelTestSupport {

    private static final String CONNECTION_STRING
            = "connectionString=RAW(Endpoint=sb://camel.servicebus.windows.net/;SharedAccessKeyName=test;SharedAccessKey=test)";

    private final ServiceBusClientFactory clientFactory = mock();
    private final ServiceBusSenderClient senderBean = mock();
    private final ServiceBusProcessorClient processorBean = mock();

    @Test
    void senderClientBeanDoesNotOverrideTheUri() throws Exception {
        ServiceBusSenderClient created = mock();
        when(clientFactory.createServiceBusSenderClient(any())).thenReturn(created);
        context.getRegistry().bind("mySender", senderBean);

        ServiceBusEndpoint endpoint = endpoint("azure-servicebus:orders?" + CONNECTION_STRING);
        assertThat(endpoint.getConfiguration().getSenderClient()).isNull();

        template.sendBody(endpoint, "hello");

        verify(created).sendMessage(any(ServiceBusMessage.class));
        verifyNoInteractions(senderBean);
    }

    @Test
    void senderClientIsUsedWhenTheEndpointNamesIt() throws Exception {
        context.getRegistry().bind("mySender", senderBean);

        template.sendBody(endpoint("azure-servicebus:orders?senderClient=#mySender"), "hello");

        verify(senderBean).sendMessage(any(ServiceBusMessage.class));
        verifyNoInteractions(clientFactory);
    }

    @Test
    void processorClientBeanDoesNotReplaceTheClientOfTheRoute() throws Exception {
        ServiceBusProcessorClient created = mock();
        when(clientFactory.createServiceBusProcessorClient(any(), any(), any())).thenReturn(created);
        context.getRegistry().bind("myProcessor", processorBean);

        ServiceBusEndpoint endpoint
                = endpoint("azure-servicebus:orders?maxAutoLockRenewDuration=0&" + CONNECTION_STRING);
        assertThat(endpoint.getConfiguration().getProcessorClient()).isNull();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(endpoint).to("mock:result");
            }
        });

        verify(created).start();
        verifyNoInteractions(processorBean);
    }

    @Test
    void processorClientIsUsedWhenTheEndpointNamesIt() throws Exception {
        context.getRegistry().bind("myProcessor", processorBean);

        ServiceBusEndpoint endpoint = endpoint("azure-servicebus:orders?processorClient=#myProcessor");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(endpoint).to("mock:result");
            }
        });

        verify(processorBean).start();
        verify(clientFactory, never()).createServiceBusProcessorClient(any(), any(), any());
    }

    private ServiceBusEndpoint endpoint(String uri) {
        ServiceBusEndpoint endpoint = context.getEndpoint(uri, ServiceBusEndpoint.class);
        endpoint.setServiceBusClientFactory(clientFactory);
        return endpoint;
    }
}
