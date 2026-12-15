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
import java.util.TreeSet;

/**
 * A state of the search: the JVM, the messages the input has still to give, the keys in the repositories, the exchanges
 * in flight and the aggregation groups, and what each message has done so far. It is immutable and compares by value,
 * so the search visits each state once.
 *
 * @param up        whether the application runs
 * @param stopping  whether a graceful stop has started, so the consumers that do not defer their stop read nothing new
 * @param drained   whether the stop has waited for the exchanges in flight
 * @param crashes   the crashes so far
 * @param stops     the graceful stops so far
 * @param failures  the failed calls so far
 * @param inbox     the messages the input has still to give, by name: the files in the directory of a file consumer
 * @param keys      the keys in each repository, with the message that stored each one
 * @param exchanges the exchanges in flight, in the order of their threads, and in the order they came in on one thread
 * @param groups    the messages in the group of each aggregator, by the id of the aggregator
 * @param completed the groups that each aggregator with a recoverable repository completed and has not confirmed yet,
 *                  sorted, each as often as it was completed (the repository keeps each by the id of its exchange)
 * @param effects   how many times each effect step (by its id in the program) happened for each message, 1 or 2 for
 *                  more than once
 * @param drops     the last time a step dropped a message on purpose, by the id of the step
 * @param lost      the aggregation groups that were dropped without being completed
 */
record State(
        boolean up, boolean stopping, boolean drained, int crashes, int stops, int failures,
        SortedSet<String> inbox,
        Map<String, Map<String, String>> keys,
        List<Exchange> exchanges,
        Map<Integer, List<String>> groups,
        Map<Integer, List<String>> completed,
        SortedMap<EffectKey, Integer> effects,
        SortedMap<DropKey, Drop> drops,
        List<Lost> lost) {

    /**
     * The first exchange in flight, or null: the exchange of a route with a single consumer thread.
     */
    Exchange exchange() {
        return exchanges.isEmpty() ? null : exchanges.get(0);
    }

    /**
     * An exchange in flight.
     *
     * @param thread      the thread it runs on (see {@link Program#thread})
     * @param route       the index of the route whose program it runs
     * @param pc          where it is in that program
     * @param units       the messages it carries: one, a record of a split message, or the messages of a completed
     *                    group
     * @param inOut       whether it expects a reply (exchange pattern InOut)
     * @param failed      whether it failed
     * @param headers     the names of the headers that its route set
     * @param completions the completions it registered, the last one on top (they run last in, first out, as in a unit
     *                    of work)
     * @param part        the record of a split it is in, or null
     * @param origin      for an exchange that an aggregator completed, the index of that aggregator in the program,
     *                    else -1: the exchange is done at the end of the block of the aggregator
     */
    record Exchange(
            int thread, int route, int pc, List<String> units, boolean inOut, boolean failed,
            SortedSet<String> headers, List<Completion> completions, Part part, int origin) {

        /**
         * The first message it carries.
         */
        String message() {
            return units.get(0);
        }

        Exchange at(int pc) {
            return new Exchange(thread, route, pc, units, inOut, failed, headers, completions, part, origin);
        }

        Exchange failing(boolean failed) {
            return new Exchange(thread, route, pc, units, inOut, failed, headers, completions, part, origin);
        }

        Exchange carrying(List<String> units, Part part) {
            return new Exchange(
                    thread, route, pc, List.copyOf(units), inOut, failed, headers, completions, part, origin);
        }

        Exchange withHeader(String name) {
            SortedSet<String> copy = new TreeSet<>(headers);
            copy.add(name);
            return new Exchange(thread, route, pc, units, inOut, failed, copy, completions, part, origin);
        }

        Exchange withCompletions(List<Completion> completions) {
            return new Exchange(
                    thread, route, pc, units, inOut, failed, headers, List.copyOf(completions), part, origin);
        }

        Exchange push(Completion completion) {
            List<Completion> copy = new ArrayList<>(completions);
            copy.add(completion);
            return withCompletions(copy);
        }

        Exchange without(Completion completion) {
            List<Completion> copy = new ArrayList<>(completions);
            copy.remove(copy.lastIndexOf(completion));
            return withCompletions(copy);
        }

        Completion top() {
            return completions.get(completions.size() - 1);
        }

        /**
         * The completion that the idempotent consumer at {@code owner} of its route registered to run when its block
         * ends, or null.
         */
        Completion atBlockEnd(int owner) {
            return completions.stream().filter(c -> c.route() == route && c.owner() == owner && c.atBlockEnd())
                    .findFirst().orElse(null);
        }
    }

    /**
     * A record of a split message, which an exchange carries through the block of the split.
     *
     * @param at     the index of the split in the program
     * @param whole  the message that is split
     * @param index  the record, from 1
     * @param failed whether a record before this one failed, so the split fails at its end
     */
    record Part(int at, String whole, int index, boolean failed) {
    }

    /**
     * Work to do when the exchange completes or fails.
     *
     * @param route      the index of the route of the step that registered it
     * @param owner      the index of that step in the program of the route, or {@link #INPUT} for the consumer
     * @param key        the key to store, confirm or remove: the name of the file for the consumer, the group for an
     *                   aggregator, or null for a group that its repository did not store
     * @param atBlockEnd whether it runs when the block of its idempotent consumer ends ({@code completionEager})
     */
    record Completion(int route, int owner, String key, boolean atBlockEnd) {
        static final int INPUT = -1;
    }

    /**
     * An effect step, by its id in the program, and a message.
     */
    record EffectKey(int step, String message) implements Comparable<EffectKey> {
        @Override
        public int compareTo(EffectKey o) {
            int c = Integer.compare(step, o.step);
            return c != 0 ? c : message.compareTo(o.message);
        }
    }

    /**
     * A step that drops messages on purpose, by its id in the program, and a message it dropped.
     */
    record DropKey(int step, String message) implements Comparable<DropKey> {
        @Override
        public int compareTo(DropKey o) {
            int c = Integer.compare(step, o.step);
            return c != 0 ? c : message.compareTo(o.message);
        }
    }

    /**
     * A drop: for an idempotent consumer, the key of the skipped message and the message that stored that key; for the
     * other steps both are null, as their drop is always intended.
     */
    record Drop(String key, String storer) {
    }

    /**
     * An aggregation group that was dropped without being completed: the id of its aggregator and its messages.
     */
    record Lost(int aggregator, List<String> units) {
    }
}
