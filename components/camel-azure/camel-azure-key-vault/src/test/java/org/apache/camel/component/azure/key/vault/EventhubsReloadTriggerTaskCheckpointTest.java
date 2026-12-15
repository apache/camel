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
package org.apache.camel.component.azure.key.vault;

import java.time.Instant;

import com.azure.messaging.eventhubs.EventData;
import com.azure.messaging.eventhubs.models.EventContext;
import com.azure.messaging.eventhubs.models.PartitionContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that onEventListener calls updateCheckpoint() after processing, so that the Event Hubs processor advances
 * its offset on restart instead of replaying from the beginning.
 */
class EventhubsReloadTriggerTaskCheckpointTest {

    @Test
    void testUpdateCheckpointIsCalledAfterProcessing() throws Exception {
        // A JSON array that does not match the SECRET_VERSION_ADD event type —
        // simplest payload that makes the loop execute without triggering reload
        String payload = "[{\"subject\":\"irrelevant\",\"eventType\":\"Other.Event\"}]";

        EventData eventData = mock(EventData.class);
        when(eventData.getBodyAsString()).thenReturn(payload);
        when(eventData.getEnqueuedTime()).thenReturn(Instant.now());

        PartitionContext partitionContext = mock(PartitionContext.class);
        EventContext eventContext = mock(EventContext.class);
        when(eventContext.getEventData()).thenReturn(eventData);
        when(eventContext.getPartitionContext()).thenReturn(partitionContext);

        EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
        task.setCamelContext(new DefaultCamelContext());

        task.onEventListener(eventContext);

        // The checkpoint must be written regardless of whether a reload was triggered
        verify(eventContext).updateCheckpoint();
    }
}
