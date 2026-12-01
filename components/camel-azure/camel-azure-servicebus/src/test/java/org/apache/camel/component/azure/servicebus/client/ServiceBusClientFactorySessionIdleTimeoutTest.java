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
package org.apache.camel.component.azure.servicebus.client;

import java.time.Duration;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import org.apache.camel.component.azure.servicebus.ServiceBusConfiguration;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Verifies that sessionIdleTimeout is wired to the session processor builder when configured, and skipped when -1.
 */
class ServiceBusClientFactorySessionIdleTimeoutTest {

    private static final String CONNECTION_STRING
            = "Endpoint=sb://camel.servicebus.windows.net/;SharedAccessKeyName=k;SharedAccessKey=s";

    private ServiceBusConfiguration baseConfiguration() {
        ServiceBusConfiguration cfg = new ServiceBusConfiguration();
        cfg.setConnectionString(CONNECTION_STRING);
        cfg.setTopicOrQueueName("myqueue");
        cfg.setSessionEnabled(true);
        return cfg;
    }

    @Test
    void positiveSessionIdleTimeoutIsPassedToBuilder() {
        ServiceBusConfiguration cfg = baseConfiguration();
        cfg.setSessionIdleTimeout(30_000L);

        ServiceBusClientBuilder.ServiceBusSessionProcessorClientBuilder sessionBuilder
                = mock(ServiceBusClientBuilder.ServiceBusSessionProcessorClientBuilder.class, RETURNS_SELF);
        when(sessionBuilder.buildProcessorClient()).thenReturn(mock(ServiceBusProcessorClient.class));

        try (MockedConstruction<ServiceBusClientBuilder> builders = mockConstruction(ServiceBusClientBuilder.class,
                withSettings().defaultAnswer(RETURNS_SELF),
                (mock, context) -> when(mock.sessionProcessor()).thenReturn(sessionBuilder))) {

            new ServiceBusClientFactory().createServiceBusSessionProcessorClient(cfg, ctx -> {
            }, err -> {
            });

            verify(sessionBuilder).sessionIdleTimeout(Duration.ofMillis(30_000L));
        }
    }

    @Test
    void zeroSessionIdleTimeoutSkipsBuilderCall() {
        ServiceBusConfiguration cfg = baseConfiguration();
        // 0 is rejected: Duration.ZERO would close every session immediately on the SDK side
        cfg.setSessionIdleTimeout(0L);

        ServiceBusClientBuilder.ServiceBusSessionProcessorClientBuilder sessionBuilder
                = mock(ServiceBusClientBuilder.ServiceBusSessionProcessorClientBuilder.class, RETURNS_SELF);
        when(sessionBuilder.buildProcessorClient()).thenReturn(mock(ServiceBusProcessorClient.class));

        try (MockedConstruction<ServiceBusClientBuilder> builders = mockConstruction(ServiceBusClientBuilder.class,
                withSettings().defaultAnswer(RETURNS_SELF),
                (mock, context) -> when(mock.sessionProcessor()).thenReturn(sessionBuilder))) {

            new ServiceBusClientFactory().createServiceBusSessionProcessorClient(cfg, ctx -> {
            }, err -> {
            });

            verify(sessionBuilder, never()).sessionIdleTimeout(any());
        }
    }

    @Test
    void defaultMinusOneSessionIdleTimeoutSkipsBuilderCall() {
        ServiceBusConfiguration cfg = baseConfiguration();
        // -1 is the default: "use SDK default"
        cfg.setSessionIdleTimeout(-1L);

        ServiceBusClientBuilder.ServiceBusSessionProcessorClientBuilder sessionBuilder
                = mock(ServiceBusClientBuilder.ServiceBusSessionProcessorClientBuilder.class, RETURNS_SELF);
        when(sessionBuilder.buildProcessorClient()).thenReturn(mock(ServiceBusProcessorClient.class));

        try (MockedConstruction<ServiceBusClientBuilder> builders = mockConstruction(ServiceBusClientBuilder.class,
                withSettings().defaultAnswer(RETURNS_SELF),
                (mock, context) -> when(mock.sessionProcessor()).thenReturn(sessionBuilder))) {

            new ServiceBusClientFactory().createServiceBusSessionProcessorClient(cfg, ctx -> {
            }, err -> {
            });

            verify(sessionBuilder, never()).sessionIdleTimeout(any());
        }
    }
}
