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
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The bounds of the search: the messages, which the input has to read when the application starts (the files in the
 * inbox of a file consumer), and how many crashes, graceful stops and failed calls the environment may add. The search
 * is exhaustive within them, and gives no verdict past its state limit.
 *
 * @param messages    the messages the input reads, such as the files in the inbox at the start
 * @param crashes     the crashes of the JVM, at most
 * @param stops       the graceful stops of the application, at most; each drains or times out
 * @param failedCalls the failed remote calls, at most
 * @param stateLimit  the states the search visits, at most
 */
public record Bounds(List<VerifyMessage> messages, int crashes, int stops, int failedCalls, int stateLimit) {

    public static final int DEFAULT_STATE_LIMIT = 100_000;

    public Bounds {
        messages = List.copyOf(messages);
        if (messages.stream().map(VerifyMessage::name).distinct().count() != messages.size()) {
            throw new IllegalArgumentException("Two messages have the same name: " + messages);
        }
        if (stateLimit < 1) {
            throw new IllegalArgumentException("The state limit must be at least 1, got: " + stateLimit);
        }
    }

    /**
     * The given messages, at most one crash, no graceful stop and at most one failed call.
     */
    public static Bounds of(VerifyMessage... messages) {
        return new Bounds(List.of(messages), 1, 0, 1, DEFAULT_STATE_LIMIT);
    }

    public Bounds withCrashes(int crashes) {
        return new Bounds(messages, crashes, stops, failedCalls, stateLimit);
    }

    public Bounds withStops(int stops) {
        return new Bounds(messages, crashes, stops, failedCalls, stateLimit);
    }

    public Bounds withFailedCalls(int failedCalls) {
        return new Bounds(messages, crashes, stops, failedCalls, stateLimit);
    }

    public Bounds withStateLimit(int stateLimit) {
        return new Bounds(messages, crashes, stops, failedCalls, stateLimit);
    }

    /**
     * The bounds as the Bounds line prints them for files, such as "3 files (2 with the same body), at most 1 crash".
     */
    public String text() {
        return text("file");
    }

    /**
     * The bounds as the Bounds line prints them, with the word for a message of the input, such as "file".
     */
    public String text(String noun) {
        List<String> parts = new ArrayList<>();
        Map<String, Long> bodies = messages.stream().collect(Collectors.groupingBy(VerifyMessage::body, Collectors.counting()));
        List<Long> repeated = bodies.values().stream().filter(n -> n > 1).toList();
        long same = repeated.stream().mapToLong(Long::longValue).sum();
        String files = messages.size() + " " + noun + (messages.size() == 1 ? "" : "s");
        if (repeated.size() == 1) {
            files += " (" + same + " with the same body)";
        } else if (repeated.size() > 1) {
            files += " (" + same + " with a body another " + noun + " has)";
        }
        List<Integer> records = messages.stream().map(VerifyMessage::parts).distinct().toList();
        if (records.size() == 1 && records.get(0) > 1) {
            files += (messages.size() == 1 ? " of " : ", each of ") + records.get(0) + " records";
        } else if (records.size() > 1) {
            files += " of " + messages.stream().map(m -> String.valueOf(m.parts())).collect(Collectors.joining(", "))
                     + " records";
        }
        parts.add(files);
        Function<Integer, String> most = n -> "at most " + n + " ";
        if (crashes > 0) {
            parts.add(most.apply(crashes) + (crashes == 1 ? "crash" : "crashes"));
        }
        if (stops > 0) {
            parts.add(most.apply(stops) + (stops == 1 ? "graceful stop" : "graceful stops"));
        }
        if (failedCalls > 0) {
            parts.add(most.apply(failedCalls) + (failedCalls == 1 ? "failed call" : "failed calls"));
        }
        return String.join(", ", parts);
    }
}
