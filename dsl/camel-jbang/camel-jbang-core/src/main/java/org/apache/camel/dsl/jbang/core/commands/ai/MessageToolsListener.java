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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.util.List;
import java.util.function.Predicate;

import org.apache.camel.dsl.jbang.core.commands.action.MessageRecording;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;

/**
 * Follows the tools that record the messages of a route and replay them ({@code record_messages} and
 * {@code replay_messages}) while they run: the TUI shows them on its screens, where the user can stop them. It is
 * called on the thread of the tool.
 */
public interface MessageToolsListener {

    /** Follows nothing. */
    MessageToolsListener NONE = new MessageToolsListener() {
    };

    /** A recording that runs. */
    interface Recording {

        /**
         * Is told how many messages are saved so far.
         *
         * @return whether to go on: false when the user stopped it
         */
        default boolean saved(int saved) {
            return true;
        }

        /**
         * The recording ended, or failed.
         *
         * @param withReply how many of the saved messages have an answer of the route, and can be replayed
         */
        default void ended(int withReply) {
        }
    }

    /** A replay that runs: is given each result, and answers whether to go on. */
    interface Replaying extends Predicate<Result> {

        /**
         * The replay ended.
         *
         * @param error why the messages are not replayed, or not all of them; else null
         */
        default void ended(String error) {
        }
    }

    /**
     * A recording starts.
     *
     * @param  pid                    the integration
     * @param  options                what to record
     * @param  folder                 the folder as the call gave it, relative to the directory
     * @throws ToolExecutionException when it cannot start now, such as when the user records
     */
    default Recording recording(long pid, MessageRecording.Options options, String folder) {
        return new Recording() {
        };
    }

    /**
     * A replay starts.
     *
     * @param  pid                    the integration
     * @param  options                what to replay
     * @param  messages               the names of the messages to replay, such as 001
     * @param  all                    whether these are all messages of the recording
     * @throws ToolExecutionException when it cannot start now, such as when the user replays
     */
    default Replaying replaying(long pid, MessageReplay.Options options, List<String> messages, boolean all) {
        return result -> true;
    }
}
