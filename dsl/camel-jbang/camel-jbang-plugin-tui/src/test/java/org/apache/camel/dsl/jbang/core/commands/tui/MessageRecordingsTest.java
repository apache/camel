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
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.dsl.jbang.core.commands.tui.MessageRecordings.Recorded;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The recording of messages for a replay ({@link MessageRecordings}).
 */
class MessageRecordingsTest {

    private final List<Runnable> tasks = new ArrayList<>();
    private final List<String> notifications = new ArrayList<>();
    private Recorded recorded = new Recorded(3, 3, "");
    private Exception failure;

    private final MessageRecordings recordings = new MessageRecordings(run -> {
        if (failure != null) {
            throw failure;
        }
        run.saved(recorded.saved());
        return recorded;
    }, tasks::add);

    static MessageRecordings.Request request() {
        return new MessageRecordings.Request(
                "1234", "shop", "orders", Path.of("recordings", "orders").toAbsolutePath(), "recordings/orders", 20, false);
    }

    private void record() {
        recordings.setNotifier((message, error) -> notifications.add(message + " " + error));
        recordings.start(request());
        tasks.remove(0).run();
    }

    @Test
    void saysWhatWasRecorded() {
        record();

        assertThat(recordings.running()).isNull();
        assertThat(notifications).containsExactly(
                "Recorded 3 messages of orders in recordings/orders: F2, Replay Messages sends them again false");
        // the replay form opens with it, once
        assertThat(recordings.takeRecorded()).isEqualTo(request());
        assertThat(recordings.takeRecorded()).isNull();
    }

    @Test
    void saysWhatIsMissing() {
        recorded = new Recorded(2, 1, " (1 not saved: the tracer cut its body)");
        record();

        assertThat(notifications).containsExactly(
                "Recorded 2 messages of orders in recordings/orders, 1 without an answer"
                                                  + " (1 not saved: the tracer cut its body): F2, Replay Messages sends them again false");
    }

    @Test
    void nothingRecordedIsNotReplayed() {
        recorded = new Recorded(0, 0, "");
        record();

        assertThat(notifications).containsExactly("No messages of orders recorded true");
        assertThat(recordings.takeRecorded()).isNull();
    }

    @Test
    void aFailureIsTold() {
        failure = new IllegalStateException("shop is not running");
        record();

        assertThat(recordings.running()).isNull();
        assertThat(notifications).containsExactly("Recording of orders: shop is not running true");
    }

    @Test
    void oneRecordingAtATimeWhichCanBeStopped() throws Exception {
        recordings.setNotifier((message, error) -> notifications.add(message + " " + error));
        recordings.start(request());
        MessageRecordings.Run run = recordings.running();
        assertThat(run.request()).isEqualTo(request());

        recordings.start(request());
        assertThat(tasks).hasSize(1);
        assertThat(notifications).containsExactly("A recording is running true");

        recordings.stop();
        assertThat(run.isStopped()).isTrue();
        // at exit it does not wait any more
        run.close();
        run.pause(Long.MAX_VALUE);
        assertThat(recordings.running()).isSameAs(run);
        tasks.remove(0).run();
        assertThat(recordings.running()).isNull();
        recordings.close();
    }
}
