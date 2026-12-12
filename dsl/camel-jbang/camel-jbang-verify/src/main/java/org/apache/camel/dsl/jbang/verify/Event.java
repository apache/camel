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
package org.apache.camel.dsl.jbang.verify;

import java.util.List;

/**
 * What happened in one step of a run, as the story tells it. A step of the search has one or more events; the story
 * turns each into a sentence.
 */
sealed interface Event {

    /**
     * A file consumer reads a file.
     */
    record Read(VerifyMessage m) implements Event {
    }

    /**
     * A file consumer stores the name of a file in its idempotent repository.
     */
    record NameStored(VerifyMessage m, String repository) implements Event {
    }

    /**
     * A file consumer removes the name of a failed file from its idempotent repository.
     */
    record NameRemoved(VerifyMessage m, String repository) implements Event {
    }

    /**
     * The idempotent consumer at {@code pc} stores a key.
     */
    record KeyStored(String key, VerifyMessage m, boolean eager, int pc) implements Event {
    }

    /**
     * An idempotent consumer with {@code eager=false} finds the key not stored yet.
     */
    record KeyNotStored(String key) implements Event {
    }

    /**
     * The idempotent consumer at {@code pc} finds the key stored already, by {@code storer}, and skips the message or
     * not.
     */
    record Duplicate(String key, VerifyMessage m, String storer, boolean skipped, int pc) implements Event {
    }

    /**
     * An idempotent consumer removes the key of a failed exchange.
     */
    record KeyRemoved(String key) implements Event {
    }

    /**
     * A remote call happens.
     */
    record Done(RemoteSend step, VerifyMessage m) implements Event {
    }

    /**
     * A remote call fails.
     */
    record CallFailed(RemoteSend step, VerifyMessage m) implements Event {
    }

    /**
     * A file consumer moves the file to {@code to}, or deletes it when {@code to} is null.
     */
    record Moved(VerifyMessage m, String to) implements Event {
    }

    /**
     * A file consumer leaves the file in its inbox.
     */
    record Stays(VerifyMessage m, String note) implements Event {
    }

    /**
     * The JVM goes down: a crash, a graceful stop whose timeout runs out, or one that drained.
     *
     * @param kind     how it goes down
     * @param inFlight the exchange in flight, which is lost, or null
     * @param cleared  the repositories in memory that lost their keys
     */
    record Down(Kind kind, InFlight inFlight, List<String> cleared) implements Event {
        enum Kind {
            CRASH,
            TIMEOUT,
            EXIT
        }
    }

    /**
     * The exchange in flight when the JVM goes down: its message, the remote call it is at (or null), and whether an
     * idempotent consumer with {@code eager=false} has yet to store its key.
     */
    record InFlight(VerifyMessage m, RemoteSend next, boolean keyPending) {
    }

    /**
     * A graceful stop starts: the consumers read no new file.
     */
    record Stop() implements Event {
    }

    /**
     * The application starts again.
     */
    record Restart() implements Event {
    }
}
