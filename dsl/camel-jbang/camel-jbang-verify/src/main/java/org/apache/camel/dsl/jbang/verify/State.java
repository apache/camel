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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.SortedSet;

/**
 * A state of the search: the JVM, the files in the inbox, the keys in the repositories, the exchange in flight, and
 * what each message has done so far. It is immutable and compares by value, so the search visits each state once.
 *
 * @param up       whether the application runs
 * @param stopping whether a graceful stop has started, so the consumer reads no new file
 * @param crashes  the crashes so far
 * @param stops    the graceful stops so far
 * @param failures the failed calls so far
 * @param inbox    the files in the directory of the consumer, by name
 * @param keys     the keys in each repository, with the message that stored each one
 * @param exchange the exchange in flight, or null when the consumer is idle
 * @param effects  how many times each effect step (by its index in the program) happened for each message
 * @param drops    the last time each idempotent consumer skipped a message, with the key and the message that stored it
 */
record State(
        boolean up, boolean stopping, int crashes, int stops, int failures,
        SortedSet<String> inbox,
        Map<String, Map<String, String>> keys,
        Exchange exchange,
        SortedMap<EffectKey, Integer> effects,
        SortedMap<DropKey, Drop> drops) {

    /**
     * An exchange in flight: the message, where it is in the program of the route, whether it failed, and the
     * completions it registered, the last one on top (they run last in, first out, as in a unit of work).
     */
    record Exchange(String message, int pc, boolean failed, List<Completion> completions) {

        Exchange at(int pc) {
            return new Exchange(message, pc, failed, completions);
        }

        Exchange failing() {
            return new Exchange(message, pc, true, completions);
        }

        Exchange push(Completion completion) {
            List<Completion> copy = new ArrayList<>(completions);
            copy.add(completion);
            return new Exchange(message, pc, failed, List.copyOf(copy));
        }

        Exchange without(Completion completion) {
            List<Completion> copy = new ArrayList<>(completions);
            copy.remove(copy.lastIndexOf(completion));
            return new Exchange(message, pc, failed, List.copyOf(copy));
        }

        Completion top() {
            return completions.get(completions.size() - 1);
        }

        /**
         * The completion that the idempotent consumer at {@code owner} registered to run when its block ends, or null.
         */
        Completion atBlockEnd(int owner) {
            return completions.stream().filter(c -> c.owner() == owner && c.atBlockEnd()).findFirst().orElse(null);
        }
    }

    /**
     * Work to do when the exchange completes or fails.
     *
     * @param owner      the index in the program of the step that registered it, or {@link #INPUT} for the consumer
     * @param key        the key to store, confirm or remove
     * @param atBlockEnd whether it runs when the block of its idempotent consumer ends ({@code completionEager})
     */
    record Completion(int owner, String key, boolean atBlockEnd) {
        static final int INPUT = -1;
    }

    /**
     * An effect step, by its index in the program (the size of the program for the end of the route), and a message.
     */
    record EffectKey(int step, String message) implements Comparable<EffectKey> {
        @Override
        public int compareTo(EffectKey o) {
            int c = Integer.compare(step, o.step);
            return c != 0 ? c : message.compareTo(o.message);
        }
    }

    /**
     * An idempotent consumer, by its index in the program, and a message it skipped.
     */
    record DropKey(int step, String message) implements Comparable<DropKey> {
        @Override
        public int compareTo(DropKey o) {
            int c = Integer.compare(step, o.step);
            return c != 0 ? c : message.compareTo(o.message);
        }
    }

    /**
     * The key of a skipped message, and the message that stored that key.
     */
    record Drop(String key, String storer) {
    }
}
