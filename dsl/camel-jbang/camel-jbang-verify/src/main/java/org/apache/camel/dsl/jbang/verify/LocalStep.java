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

import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * A step of the base model that only changes the message or sends it to a local producer ({@code log},
 * {@code setHeader}, {@code marshal}, {@code to("log:...")} and the like). It has no effect and keeps nothing, so it is
 * not a step of the search: the exchange passes it at once.
 */
public final class LocalStep extends Step {

    private final String text;

    public LocalStep(String text) {
        this.text = text;
    }

    public static LocalStep log() {
        return new LocalStep("log");
    }

    @Override
    public String text() {
        return text;
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        throw new IllegalStateException("A local step is passed at once: " + text);
    }
}
