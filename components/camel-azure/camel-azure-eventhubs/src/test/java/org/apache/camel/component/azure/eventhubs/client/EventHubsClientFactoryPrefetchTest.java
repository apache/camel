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
package org.apache.camel.component.azure.eventhubs.client;

import java.util.function.Consumer;

import com.azure.messaging.eventhubs.CheckpointStore;
import com.azure.messaging.eventhubs.EventProcessorClientBuilder;
import com.azure.messaging.eventhubs.models.ErrorContext;
import com.azure.messaging.eventhubs.models.EventContext;
import org.apache.camel.component.azure.eventhubs.EventHubsConfiguration;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;

/**
 * The prefetchCount option is the prefetch count of the EventProcessorClient of the consumer.
 */
class EventHubsClientFactoryPrefetchTest {

    private final Consumer<EventContext> onEvent = event -> {
    };
    private final Consumer<ErrorContext> onError = error -> {
    };

    @Test
    void prefetchCountIsPassedToTheEventProcessorClient() {
        EventHubsConfiguration configuration = configuration(100);

        try (MockedConstruction<EventProcessorClientBuilder> builders
                = mockConstruction(EventProcessorClientBuilder.class, withSettings().defaultAnswer(RETURNS_SELF))) {
            EventHubsClientFactory.createEventProcessorClient(configuration, onEvent, onError);

            assertEquals(1, builders.constructed().size());
            verify(builders.constructed().get(0)).prefetchCount(100);
        }
    }

    @Test
    void prefetchCountOutOfRangeIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> EventHubsClientFactory.createEventProcessorClient(configuration(0), onEvent, onError));
        assertThrows(IllegalArgumentException.class,
                () -> EventHubsClientFactory.createEventProcessorClient(configuration(8001), onEvent, onError));
    }

    private static EventHubsConfiguration configuration(int prefetchCount) {
        EventHubsConfiguration configuration = new EventHubsConfiguration();
        configuration.setNamespace("namespace");
        configuration.setEventHubName("hub");
        configuration.setSharedAccessName("name");
        configuration.setSharedAccessKey("a2V5");
        configuration.setCheckpointStore(mock(CheckpointStore.class));
        configuration.setPrefetchCount(prefetchCount);
        return configuration;
    }
}
