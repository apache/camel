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
package org.apache.camel.component.discord.connection;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DiscordConnectionListenerTest extends DiscordConnectionFixture {

    @Test
    void aMessageGoesOnlyToListenersOfItsChannel() throws Exception {
        acquireReady(KEY, first);
        new Acquire(KEY, second).get();

        fakes.get(0).message("2", "hello");
        fakes.get(0).message("3", "nobody listens");

        assertThat(second.events).containsExactly("message hello for 42");
        assertThat(first.events).isEmpty();
    }

    @Test
    void listenersCanChangeDuringADispatch() throws Exception {
        RecordingListener another = new RecordingListener("1");
        DiscordConnection connection = acquireReady(KEY, first);
        new Acquire(KEY, another).get();
        first.onEvent = () -> registry.release(connection, first);

        fakes.get(0).message("1", "a");
        fakes.get(0).message("1", "b");

        assertThat(first.events).containsExactly("message a for 42");
        assertThat(another.events).containsExactly("message a for 42", "message b for 42");
    }

    @Test
    void aFailingListenerDoesNotStopTheOthers() throws Exception {
        RecordingListener another = new RecordingListener("1");
        acquireReady(KEY, first);
        new Acquire(KEY, another).get();
        first.onEvent = () -> {
            throw new IllegalStateException("listener bug");
        };

        fakes.get(0).message("1", "hello");
        fakes.get(0).serverClose(INTENT_NOT_ALLOWED);

        assertThat(another.events).containsExactly("message hello for 42", "fatal 4014");
    }

    @Test
    void aListenerErrorDoesNotStopTheOthers() throws Exception {
        RecordingListener another = new RecordingListener("1");
        acquireReady(KEY, first);
        new Acquire(KEY, another).get();
        first.onEvent = () -> {
            throw new NoClassDefFoundError("listener bug");
        };

        fakes.get(0).message("1", "hello");
        fakes.get(0).serverClose(INTENT_NOT_ALLOWED);

        assertThat(another.events).containsExactly("message hello for 42", "fatal 4014");
    }

    @Test
    void aListenerWithoutAUsableChannelDoesNotStopTheOthers() throws Exception {
        acquireReady(KEY, new RecordingListener(() -> null));
        new Acquire(KEY, new RecordingListener(() -> {
            throw new IllegalStateException("listener bug");
        })).get();
        new Acquire(KEY, first).get();

        fakes.get(0).message("1", "hello");

        assertThat(first.events).containsExactly("message hello for 42");
    }
}
