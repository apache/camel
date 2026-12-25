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
package org.apache.camel.component.lumberjack.io;

import java.util.ArrayList;
import java.util.List;

import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.lumberjack.io.LumberjackConstants.VERSION_V2;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies when a window is acknowledged, if the messages of a connection complete in a different order than they were
 * received. The test completes each message itself, so it does not depend on timing.
 */
public class LumberjackAckOrderTest {

    private final List<LumberjackMessageProcessor.Callback> callbacks = new ArrayList<>();
    private final EmbeddedChannel channel = new EmbeddedChannel(
            new LumberjackMessageHandler((payload, callback) -> callbacks.add(callback), null));

    @Test
    public void windowIsAcknowledgedAfterAllItsMessages() {
        receiveWindow(3, 3);

        complete(2);
        complete(1);
        assertEquals(List.of(), acks());

        complete(0);
        assertEquals(List.of(3), acks());
    }

    @Test
    public void laterWindowWaitsForEarlierWindow() {
        receiveWindow(2, 2);
        receiveWindow(3, 3);

        // all but the first message of the first window
        complete(1);
        complete(2);
        complete(3);
        complete(4);
        assertEquals(List.of(), acks());

        complete(0);
        assertEquals(List.of(2, 3), acks());
    }

    @Test
    public void windowsAreAcknowledgedUpToTheFirstOneThatIsNotDone() {
        receiveWindow(1, 1);
        receiveWindow(2, 2);
        receiveWindow(3, 3);

        // the third window, then the first one
        complete(3);
        complete(4);
        complete(5);
        assertEquals(List.of(), acks());
        complete(0);
        assertEquals(List.of(1), acks());

        complete(2);
        assertEquals(List.of(), acks());
        complete(1);
        assertEquals(List.of(2, 3), acks());
    }

    @Test
    public void incompleteWindowDoesNotBlockLaterWindow() {
        // 2 of 4 messages received
        receiveWindow(4, 2);
        receiveWindow(3, 3);

        complete(2);
        complete(3);
        complete(4);
        assertEquals(List.of(), acks());

        complete(0);
        complete(1);
        assertEquals(List.of(2, 3), acks());
    }

    @Test
    public void emptyWindowWaitsForEarlierWindow() {
        receiveWindow(1, 1);
        receiveWindow(5, 0);
        assertEquals(List.of(), acks());

        complete(0);
        assertEquals(List.of(1, 0), acks());
    }

    @Test
    public void laterWindowIsNotAcknowledgedWhenEarlierWindowFails() {
        receiveWindow(2, 2);
        receiveWindow(1, 1);

        complete(0);
        callbacks.get(1).onComplete(false);
        complete(2);

        assertEquals(List.of(), acks());
        assertFalse(channel.isOpen(), "the connection should be closed, so the client sends both windows again");
    }

    @Test
    public void acknowledgedWindowsAreNotAcknowledgedAgain() {
        receiveWindow(1, 1);
        complete(0);
        assertEquals(List.of(1), acks());

        receiveWindow(2, 2);
        complete(1);
        complete(2);
        assertEquals(List.of(2), acks());
        assertTrue(channel.isOpen());
    }

    private void receiveWindow(int size, int messages) {
        LumberjackWindow window = new LumberjackWindow(VERSION_V2, size);
        for (int i = 1; i <= messages; i++) {
            window.addMessage(new LumberjackMessage(i, "message " + i));
        }
        channel.writeInbound(window);
    }

    private void complete(int message) {
        callbacks.get(message).onComplete(true);
    }

    private List<Integer> acks() {
        channel.runPendingTasks();
        channel.checkException();
        List<Integer> acks = new ArrayList<>();
        LumberjackAck ack;
        while ((ack = channel.readOutbound()) != null) {
            acks.add(ack.getWindowSize());
        }
        return acks;
    }
}
