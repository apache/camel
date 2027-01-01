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
 * The form of a recording ({@link RecordForm}).
 */
class RecordFormTest {

    @TempDir
    Path dir;

    private final RecordForm form = new RecordForm();
    private final IntegrationInfo info = new IntegrationInfo();

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
        info.pid = "1234";
        info.name = "shop";
        info.directory = dir.toString();
        for (String id : List.of("audit", "orders", "GET /shipping")) {
            RouteInfo route = new RouteInfo();
            route.routeId = id;
            info.routes.add(route);
        }
    }

    private MessageRecordings.Request press(KeyCode key) {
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

    private void recorded(String folder) throws Exception {
        Files.writeString(Files.createDirectories(dir.resolve(folder)).resolve("001.txt"), "Hello");
    }

    @Test
    void recordsTheSelectedRouteToAFolderOfItsOwn() {
        form.open(info, "orders");
        assertThat(screen()).contains("Record messages of shop for a replay").contains("orders  ◂ ▸ 2 of 3")
                .contains("recordings/orders").contains("do not commit");

        assertThat(press(KeyCode.ENTER)).isEqualTo(new MessageRecordings.Request(
                "1234", "shop", "orders", dir.resolve("recordings/orders"), "recordings/orders", 20, false));
        assertThat(form.isVisible()).isFalse();
    }

    @Test
    void theFolderIsANewOne() throws Exception {
        recorded("recordings/orders");
        recorded("recordings/orders-2");
        form.open(info, "orders");

        assertThat(press(KeyCode.ENTER).shortName()).isEqualTo("recordings/orders-3");
    }

    @Test
    void theFolderFollowsTheRouteUntilItIsChanged() {
        form.open(info, "orders");
        press(KeyCode.RIGHT);
        assertThat(screen()).contains("recordings/GET--shipping");

        press(KeyCode.DOWN);
        type("-new");
        press(KeyCode.UP);
        press(KeyCode.LEFT);
        MessageRecordings.Request request = press(KeyCode.ENTER);
        assertThat(request.route()).isEqualTo("orders");
        assertThat(request.shortName()).isEqualTo("recordings/GET--shipping-new");
    }

    @Test
    void aFolderWithMessagesIsRefused() throws Exception {
        recorded("other");
        form.open(info, "orders");
        press(KeyCode.DOWN);
        for (int i = 0; i < "recordings/orders".length(); i++) {
            press(KeyCode.BACKSPACE);
        }
        type("other");

        assertThat(press(KeyCode.ENTER)).isNull();
        assertThat(screen()).contains("has messages already");
        press(KeyCode.ESCAPE);
        assertThat(form.isVisible()).isFalse();
    }

    @Test
    void theNumberOfMessagesAndTheMask() {
        form.open(info, "orders");
        press(KeyCode.DOWN);
        press(KeyCode.DOWN);
        type("00");
        assertThat(press(KeyCode.ENTER)).isNull();
        assertThat(screen()).contains("A number from 1 to 999");

        press(KeyCode.BACKSPACE);
        press(KeyCode.DOWN);
        type(" ");
        assertThat(screen()).contains("[x]");
        MessageRecordings.Request request = press(KeyCode.ENTER);
        assertThat(request.count()).isEqualTo(200);
        assertThat(request.mask()).isTrue();
    }
}
