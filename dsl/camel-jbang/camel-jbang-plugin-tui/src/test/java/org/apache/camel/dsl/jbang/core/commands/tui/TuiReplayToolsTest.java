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

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.dsl.jbang.core.commands.action.MessageRecording;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay;
import org.apache.camel.dsl.jbang.core.commands.ai.MessageToolsListener;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolConfirms;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolExecutionException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The AI tools that record messages and replay them, and what they show on the screens ({@link TuiReplayTools}).
 */
class TuiReplayToolsTest {

    private static final Path FOLDER = Path.of("recordings", "orders").toAbsolutePath();

    private final MonitorContext ctx = context();
    private final McpFacadeConfirmTest.AnsweringBridge bridge = new McpFacadeConfirmTest.AnsweringBridge(false);
    private final McpFacade facade = new McpFacade(
            ctx, new AtomicReference<>(List.of()), null, null, null, null, null, null, null, null, null, null, bridge);
    private final TuiToolRegistry registry = new TuiToolRegistry(facade);
    private final MessageToolsListener screen = new TuiReplayTools.OnScreen(facade, "shop");

    private static MonitorContext context() {
        IntegrationInfo info = new IntegrationInfo();
        info.name = "shop";
        info.pid = "1";
        MonitorContext ctx = new MonitorContext(new AtomicReference<>(List.of(info)), new AtomicReference<>(List.of()));
        ctx.selectedPid = "1";
        return ctx;
    }

    private static MessageRecording.Options recording() {
        return new MessageRecording.Options("orders", FOLDER, 20, true, true);
    }

    private static MessageReplay.Options replay() {
        return new MessageReplay.Options("orders", FOLDER, List.of("/id"), false, 20000, null);
    }

    @Test
    void theToolsAreForTheSelectedIntegration() {
        List<TuiTool> tools = TuiReplayTools.definitions(registry);

        assertThat(tools).extracting(TuiTool::name).containsExactlyElementsOf(TuiReplayTools.TOOLS);
        assertThat(tools).allSatisfy(tool -> assertThat(tool.flags()).isEmpty());
        String record = tools.get(1).def().toString();
        assertThat(record).contains("tui_trace_control", "tui_replay_messages", "seconds", "mask")
                .doesNotContain(" trace_control", " replay_messages", "\"directory\"");
        assertThat(tools.get(2).def().inputSchema().toJson()).contains("routeId", "folder", "messages", "ignore", "delay")
                .doesNotContain("timeout");
        assertThat(registry.getToolDefinitions()).extracting(TuiToolRegistry.ToolDef::name)
                .containsAll(TuiReplayTools.TOOLS);
    }

    @Test
    void aRecordingAsksFirst() throws Exception {
        assertThat(registry.execute(TuiReplayTools.RECORD, Map.of("routeId", "orders", "folder", "recordings/orders")))
                .contains("rejected", "record messages of route orders to files");
        assertThat(registry.execute(TuiReplayTools.RECORD, Map.of("routeId", "orders", "mask", false)))
                .contains("rejected");

        assertThat(bridge.calls).extracting(ToolConfirms.Call::target).containsExactly("recordings/orders", "recordings");
        assertThat(bridge.calls.get(0).reason()).doesNotContain("not hidden");
        assertThat(bridge.calls.get(1).reason()).contains("Authorization", "not hidden");
        // nothing was recorded
        assertThat(facade.replayOffered()).isFalse();
    }

    @Test
    void anIntegrationIsNeeded() {
        ctx.selectedPid = null;

        assertThatThrownBy(() -> registry.execute(TuiReplayTools.REPLAY, Map.of("routeId", "orders", "folder", "x")))
                .isInstanceOf(ToolExecutionException.class).hasMessage("No running integration is selected");
        assertThat(bridge.calls).isEmpty();
    }

    @Test
    void theUserSeesTheRecordingAndStopsIt() {
        MessageToolsListener.Recording recording = screen.recording(1, recording(), "recordings/orders");
        assertThat(recording.saved(2)).isTrue();

        MessageRecordings.Run run = ctx.messageRecordings.running();
        assertThat(run.saved()).isEqualTo(2);
        assertThat(run.request()).isEqualTo(new MessageRecordings.Request(
                "1", "shop", "orders", FOLDER, "recordings/orders", 20, true));
        assertThatThrownBy(() -> screen.recording(1, recording(), "recordings/orders"))
                .isInstanceOf(ToolExecutionException.class).hasMessageContaining("Another recording runs");

        ctx.messageRecordings.stop();
        assertThat(recording.saved(3)).isFalse();
        recording.ended(3);
        assertThat(ctx.messageRecordings.running()).isNull();
        // the form of a replay opens with it
        assertThat(ctx.messageRecordings.takeRecorded()).isEqualTo(run.request());
    }

    @Test
    void aRecordingWithoutAnswersIsNotReplayed() {
        screen.recording(1, recording(), "recordings/orders").ended(0);

        assertThat(ctx.messageRecordings.running()).isNull();
        assertThat(ctx.messageRecordings.takeRecorded()).isNull();
    }

    @Test
    void theEndOfTheMonitorInterruptsTheRecording() {
        MessageToolsListener.Recording recording = screen.recording(1, recording(), "recordings/orders");
        ctx.messageRecordings.running().close();
        // clears it as well
        assertThat(Thread.interrupted()).isTrue();

        recording.ended(0);
        ctx.messageRecordings.close();
        assertThat(Thread.interrupted()).isFalse();
    }

    @Test
    void theReportOfAReplayIsOnTheScreen() {
        MessageToolsListener.Replaying replaying = screen.replaying(1, replay(), List.of("001", "002"), true);
        assertThat(ctx.messageReplays.isBusy()).isTrue();
        assertThatThrownBy(() -> screen.replaying(1, replay(), List.of("001"), false))
                .isInstanceOf(ToolExecutionException.class).hasMessageContaining("Another replay runs");
        assertThat(replaying.test(MessageReplaysTest.same("001"))).isTrue();
        assertThat(replaying.test(MessageReplaysTest.changed("002"))).isTrue();
        replaying.ended(null);

        MessageReplays.Run run = ctx.messageReplays.current();
        assertThat(run.isEnded()).isTrue();
        assertThat(run.total()).isEqualTo(2);
        assertThat(run.different()).isEqualTo(1);
        assertThat(run.request()).isEqualTo(
                new MessageReplays.Request("1", "shop", "orders", FOLDER, "recorded", List.of("/id")));

        // the next time the title says how many were the same before
        replaying = screen.replaying(1, replay(), List.of("001", "002"), true);
        assertThat(ctx.messageReplays.current().before()).isEqualTo(1);
        ctx.messageReplays.current().stop();
        assertThat(replaying.test(MessageReplaysTest.same("001"))).isFalse();
        replaying.ended("calls sql:x" + MessageReplay.OR_ALLOW_REMOTE);
        assertThat(ctx.messageReplays.current().error()).isEqualTo("calls sql:x");
    }

    @Test
    void someOfTheMessagesAreNotComparedWithAll() {
        screen.replaying(1, replay(), List.of("001", "002"), true).ended(null);
        screen.replaying(1, replay(), List.of("002"), false).ended(null);

        MessageReplays.Request request = ctx.messageReplays.current().request();
        assertThat(ctx.messageReplays.current().before()).isEqualTo(-1);
        assertThat(request.replays("002")).isTrue();
        assertThat(request.replays("001")).isFalse();
    }

    @Test
    void aReplayStartsAgainAfterAChange() {
        Map<String, Integer> counts = new HashMap<>();
        String key = TuiReplayTools.REPLAY + " {}";

        assertThat(TuiReplayTools.repeats(counts, TuiReplayTools.REPLAY, key)).isEqualTo(1);
        assertThat(TuiReplayTools.repeats(counts, TuiReplayTools.REPLAY, key)).isEqualTo(2);
        assertThat(TuiReplayTools.repeats(counts, "tui_get_table", "tui_get_table {}")).isEqualTo(1);
        assertThat(TuiReplayTools.repeats(counts, TuiReplayTools.REPLAY, key)).isEqualTo(3);
        assertThat(TuiReplayTools.repeats(counts, "camel_edit_file", "camel_edit_file {}")).isEqualTo(1);
        assertThat(TuiReplayTools.repeats(counts, TuiReplayTools.REPLAY, key)).isEqualTo(1);
        // the others are counted on
        assertThat(TuiReplayTools.repeats(counts, "tui_get_table", "tui_get_table {}")).isEqualTo(2);
        assertThat(TuiReplayTools.repeats(counts, "camel_edit_file", "camel_edit_file {}")).isEqualTo(2);
    }
}
