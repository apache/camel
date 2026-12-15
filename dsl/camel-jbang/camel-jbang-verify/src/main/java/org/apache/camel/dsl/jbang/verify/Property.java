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

/**
 * The properties of the first models (see "The properties" in {@code design/verify.adoc}).
 */
public enum Property {

    /**
     * At rest, every message produced its effect, or was dropped by a step whose model marks the drop as intended.
     */
    NO_LOSS("NoLoss"),

    /**
     * A side effect that is not idempotent happens at most once per message.
     */
    NO_DUPLICATE_EFFECT("NoDuplicateEffect"),

    /**
     * While a request waits for its reply, some step can still run. Checked when a send to seda can wait for its reply.
     */
    NO_DEADLOCK("NoDeadlock"),

    /**
     * Every aggregation group that can form is completed, or stays in a repository that survives a restart. Checked
     * when a route aggregates.
     */
    GROUP_COMPLETES("GroupCompletes");

    private final String title;

    Property(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
