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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import dev.tamboui.terminal.Frame;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The form of a replay ({@link ReplayForm}).
 */
class ReplayFormTest {

    @TempDir
    Path dir;

    private final ReplayForm form = new ReplayForm();
    private final IntegrationInfo info = new IntegrationInfo();

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
        info.pid = "1234";
        info.name = "shop";
        info.directory = dir.toString();
        for (String id : List.of("audit", "orders", "shipping")) {
            RouteInfo route = new RouteInfo();
            route.routeId = id;
            info.routes.add(route);
        }
    }

    private Path record(String folder, int messages) throws IOException {
        Path to = Files.createDirectories(dir.resolve(folder));
        for (int i = 1; i <= messages; i++) {
            Files.writeString(to.resolve("00" + i + ".txt"), "Hello");
            Files.writeString(to.resolve("00" + i + ".reply.txt"), "Bye");
        }
        return to;
    }

    private MessageReplays.Request press(KeyCode key) {
        return form.handleKeyEvent(KeyEvent.ofKey(key, KeyModifiers.NONE));
    }

    private void type(String text) {
        text.chars().forEach(c -> form.handleKeyEvent(KeyEvent.ofChar((char) c, KeyModifiers.NONE)));
    }

    private String screen() {
        Rect area = new Rect(0, 0, 120, 30);
        Buffer buffer = Buffer.empty(area);
        form.render(Frame.forTesting(buffer), area);
        return TuiTestHelper.bufferToString(buffer);
    }

    @Test
    void findsTheRecordingAndItsRoute() throws Exception {
        Path recording = record("recordings/orders", 2);
        form.open(info, (String) null);
        assertThat(screen()).contains("Replay recorded messages to shop").contains("2 recorded messages")
                .contains("orders  ◂ ▸ 2 of 3");

        MessageReplays.Request request = press(KeyCode.ENTER);

        assertThat(request).isEqualTo(
                new MessageReplays.Request("1234", "shop", "orders", recording, "recorded", List.of()));
        assertThat(form.messages()).isEqualTo(2);
        assertThat(form.isVisible()).isFalse();
    }

    @Test
    void aFolderWithoutARecordingIsNotReplayed() {
        form.open(info, "orders");
        assertThat(screen()).contains("does not exist");

        assertThat(press(KeyCode.ENTER)).isNull();
        assertThat(form.isVisible()).isTrue();
        press(KeyCode.ESCAPE);
        assertThat(form.isVisible()).isFalse();
    }

    @Test
    void picksARouteAndWhatToIgnore() throws Exception {
        record("recordings", 1);
        form.open(info, "orders");
        press(KeyCode.DOWN);
        type("s");
        press(KeyCode.DOWN);
        press(KeyCode.DOWN);
        type("/id, header:at");

        MessageReplays.Request request = press(KeyCode.ENTER);
        assertThat(request.route()).isEqualTo("shipping");
        assertThat(request.ignore()).containsExactly("/id", "header:at");
    }

    @Test
    void aWrongDelayIsTold() throws Exception {
        record("recordings", 1);
        form.open(info, "orders");
        press(KeyCode.DOWN);
        press(KeyCode.DOWN);
        type("x");

        assertThat(press(KeyCode.ENTER)).isNull();
        assertThat(screen()).contains("delay must be recorded, none or a factor");
    }

    @Test
    void opensWithWhatWasReplayed() throws Exception {
        Path recording = record("other", 1);
        MessageReplays.Request replayed
                = new MessageReplays.Request("1", "shop", "shipping", recording, "none", List.of("/id"));
        form.open(info, replayed);
        type(",/at");

        // the integration was started again
        assertThat(press(KeyCode.ENTER)).isEqualTo(
                new MessageReplays.Request("1234", "shop", "shipping", recording, "none", List.of("/id", "/at")));
    }

    @Test
    void opensWithWhatWasRecordedLast() throws Exception {
        record("recordings/orders", 1);
        Path recording = record("recordings/orders-2", 2);
        form.recorded(new MessageRecordings.Request("1234", "shop", "orders", recording, "recordings/orders-2", 20, false));
        form.open(info, (String) null);

        MessageReplays.Request request = press(KeyCode.ENTER);
        assertThat(request.route()).isEqualTo("orders");
        assertThat(request.folder()).isEqualTo(recording);
    }
}
