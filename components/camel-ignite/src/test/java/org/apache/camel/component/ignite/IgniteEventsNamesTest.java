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
package org.apache.camel.component.ignite;

import java.util.Map;

import org.apache.camel.component.ignite.events.IgniteEventsComponent;
import org.apache.camel.component.ignite.events.IgniteEventsEndpoint;
import org.apache.ignite.events.EventType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The names in the events option of ignite-events. No Ignite node is needed.
 */
class IgniteEventsNamesTest {

    @Test
    void testAllEventsByDefault() {
        assertThat(ids(null)).containsExactly(EventType.EVTS_ALL);
    }

    @Test
    void testNamesWithSpacesAndInLowerCase() {
        assertThat(ids("EVT_CACHE_OBJECT_PUT, evt_cache_object_removed ,EVT_CACHE_OBJECT_READ"))
                .containsExactly(EventType.EVT_CACHE_OBJECT_PUT, EventType.EVT_CACHE_OBJECT_REMOVED,
                        EventType.EVT_CACHE_OBJECT_READ);
    }

    @Test
    void testGroups() {
        assertThat(ids("EVTS_TX")).containsExactly(EventType.EVTS_TX);
        assertThat(ids("evts_all")).containsExactly(EventType.EVTS_ALL);
        // each event type once
        assertThat(ids("EVT_CACHE_OBJECT_PUT,EVTS_CACHE")).containsExactlyInAnyOrder(EventType.EVTS_CACHE);
    }

    @Test
    void testUnknownNameFails() {
        assertThatThrownBy(() -> ids("EVT_CACHE_OBJECT_PUT,EVT_CACHE_PUT"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown Ignite event type 'EVT_CACHE_PUT'");
        assertThatThrownBy(() -> ids("")).isInstanceOf(IllegalArgumentException.class);
    }

    private static int[] ids(String events) {
        IgniteEventsEndpoint endpoint
                = new IgniteEventsEndpoint("ignite-events:test", "test", Map.of(), new IgniteEventsComponent());
        if (events != null) {
            endpoint.setEvents(events);
        }
        return endpoint.getEventsAsIds().stream().mapToInt(Integer::intValue).toArray();
    }
}
