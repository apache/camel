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
package org.apache.camel.component.discord.client;

import java.util.function.DoubleSupplier;

/**
 * Counts the failures of a gateway session: how long to wait before the next connection, which URL to use for a resume,
 * and when to give up resuming. Failed connections alone never end the session, however long an outage takes.
 */
final class GatewayRetries {

    private static final long FIRST_BACKOFF = 1_000;
    private static final long MAX_BACKOFF = 60_000;
    private static final int MAX_BACKOFF_SHIFT = 6;
    /** Discord allows one Identify in 5 seconds. */
    private static final long IDENTIFY_INTERVAL = 5_000;
    private static final int MAX_RESUMES = 3;
    private static final int MAX_CONNECTS_WITHOUT_HELLO = 3;

    private final DoubleSupplier random;
    private int failures;
    private int invalidSessions;
    private boolean identifyTooSoon;
    private int resumesWithoutAnswer;
    private int connectsWithoutHello;

    GatewayRetries(DoubleSupplier random) {
        this.random = random;
    }

    void connecting() {
        connectsWithoutHello++;
    }

    void helloReceived() {
        connectsWithoutHello = 0;
    }

    void identifySent() {
        identifyTooSoon = true;
    }

    void resumeSent() {
        resumesWithoutAnswer++;
    }

    void ready() {
        resumesWithoutAnswer = 0;
    }

    void sessionDropped() {
        identifyTooSoon = true;
        resumesWithoutAnswer = 0;
    }

    /** The session has stayed ready for long enough to forget the earlier failures. */
    void stable() {
        invalidSessions = 0;
        failures = 0;
    }

    boolean isResumeUrlUnreachable() {
        return connectsWithoutHello >= MAX_CONNECTS_WITHOUT_HELLO;
    }

    boolean areResumesUsedUp() {
        return resumesWithoutAnswer >= MAX_RESUMES;
    }

    /**
     * Counts a lost connection and returns the time to wait after it, in milliseconds.
     *
     * @param identifies whether the next connection starts a new session
     */
    long nextDelay(boolean identifies) {
        long minimum = identifies && identifyTooSoon ? IDENTIFY_INTERVAL : 0;
        identifyTooSoon = false;
        return Math.max(minimum, backoff(failures++));
    }

    /**
     * Counts an Invalid Session answer and returns the time to wait after it, in milliseconds. It grows only with these
     * answers, so that an outage before the first one does not delay the new session.
     */
    long nextInvalidSessionDelay() {
        identifyTooSoon = false;
        failures++;
        return Math.max((long) (1_000 + 4_000 * random.getAsDouble()), backoff(invalidSessions++));
    }

    private long backoff(int earlier) {
        long limit = Math.min(MAX_BACKOFF, FIRST_BACKOFF << Math.min(earlier, MAX_BACKOFF_SHIFT));
        return (long) (limit * (0.5 + 0.5 * random.getAsDouble()));
    }
}
