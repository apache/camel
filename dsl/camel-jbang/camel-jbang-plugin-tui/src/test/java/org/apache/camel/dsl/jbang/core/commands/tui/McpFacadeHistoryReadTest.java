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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The Inspect tab reads the message history when it opens. An agent (the AI panel, an MCP client) that reads the tab
 * while another tab is shown gets the history as of now, not an empty list, and is told that the history holds only the
 * last completed message.
 */
class McpFacadeHistoryReadTest {

    private static final List<Long> PIDS = List.of(123L);

    private final MonitorContext ctx = new MonitorContext(
            new AtomicReference<>(List.of()), new AtomicReference<>(List.of()));
    private final DataRefreshService data = mock(DataRefreshService.class);
    private final TabRegistry tabs = mock(TabRegistry.class);
    private final McpFacade.MonitorBridge bridge = mock(McpFacade.MonitorBridge.class);
    private HistoryTab inspect;
    private McpFacade facade;

    @BeforeEach
    void setUp() {
        ctx.dataService = data;
        ctx.selectedPid = "123";
        when(data.selectedPidAsList()).thenReturn(PIDS);
        when(data.loadHistoryData(PIDS)).thenReturn(List.of(step("from1", true, false), step("log1", false, true)));
        inspect = new HistoryTab(ctx, new AtomicReference<>(List.of()), new HashMap<>());
        when(tabs.findTabByName("Inspect")).thenReturn(inspect);
        facade = new McpFacade(
                ctx, new AtomicReference<>(List.of()), null, null, null, null, null, null, null, null, tabs, null,
                bridge);
    }

    @Test
    void anAgentReadsTheHistoryWithoutTheTabBeingOpened() {
        when(bridge.activeTab()).thenReturn(mock(MonitorTab.class));

        JsonObject read = facade.getTableData("Inspect");

        verify(data).loadHistoryData(PIDS);
        verify(data).refreshTraceData(PIDS);
        assertThat(read.getString("view")).isEqualTo("History");
        assertThat((JsonArray) read.get("rows")).hasSize(2);
        assertThat(read.getString("note")).isEqualTo(HistoryTab.HISTORY_NOTE)
                .contains("last completed message only", "many recent exchanges, not just one");
    }

    @Test
    void whileTheTabIsShownTheAgentReadsTheViewTheUserSees() {
        when(bridge.activeTab()).thenReturn(inspect);

        JsonObject read = facade.getTableData("Inspect");

        verify(data, never()).loadHistoryData(PIDS);
        assertThat((JsonArray) read.get("rows")).isEmpty();
    }

    @Test
    void anEmptyHistorySaysWhy() {
        when(bridge.activeTab()).thenReturn(mock(MonitorTab.class));
        when(data.loadHistoryData(PIDS)).thenReturn(List.of());

        JsonObject read = facade.getTableData("Inspect");

        assertThat((JsonArray) read.get("rows")).isEmpty();
        assertThat(read.getString("note")).isEqualTo(HistoryTab.HISTORY_EMPTY_NOTE)
                .contains("no message has completed yet", "records no message history");
    }

    private static HistoryEntry step(String nodeId, boolean first, boolean last) {
        HistoryEntry e = new HistoryEntry();
        e.pid = "123";
        e.exchangeId = "EX-1";
        e.routeId = "route1";
        e.nodeId = nodeId;
        e.first = first;
        e.last = last;
        return e;
    }
}
