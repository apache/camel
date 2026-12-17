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

import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * A step of the base model that only changes the message or sends it to a local producer ({@code log},
 * {@code setHeader}, {@code marshal}, {@code to("log:...")} and the like). It has no effect and keeps nothing, so it is
 * not a step of the search: the exchange passes it at once. A {@code setHeader} step gives the exchange the header, so
 * that a {@link FilterModel} on that header can be decided. A bean is taken as local too, which is printed on the
 * Assumed line, as it may write to a database or call a service. A step that no model covers is a local step with a
 * limitation rule ({@link #outside}), so the routes that have it are not checked.
 */
public final class LocalStep extends Step {

    private final String text;
    private final String header;
    private final boolean bean;
    private final String rule;
    private final String assumption;

    public LocalStep(String text) {
        this(text, null, false, null);
    }

    private LocalStep(String text, String header, boolean bean, String rule) {
        this(text, header, bean, rule, null);
    }

    private LocalStep(String text, String header, boolean bean, String rule, String assumption) {
        this.text = text;
        this.header = header;
        this.bean = bean;
        this.rule = rule;
        this.assumption = assumption;
    }

    /**
     * A step that no model covers, such as an EIP of phase 2: its rule says why, and the routes are not checked.
     */
    public static LocalStep outside(String text, String rule) {
        return new LocalStep(text, null, false, rule);
    }

    /**
     * A limitation rule of the route that is not a step of it, such as the error handler of its route builder: the
     * route line does not show it, and the rule says what it is about.
     */
    public static LocalStep rule(String rule) {
        return new LocalStep("", null, false, rule);
    }

    /**
     * An assumption of the route that is not a step of it, such as about code that runs while the routes are built: the
     * route line does not show it, and the Assumed line says it.
     */
    public static LocalStep assumption(String assumption) {
        return new LocalStep("", null, false, null, assumption);
    }

    /**
     * A bean or a custom processor, such as {@code bean:processInput}, taken as a local step without a side effect.
     */
    public static LocalStep bean(String text) {
        return new LocalStep(text, null, true, null);
    }

    public static LocalStep log() {
        return new LocalStep("log");
    }

    /**
     * A {@code setHeader} step, which sets the header of the given name.
     */
    public static LocalStep setHeader(String name) {
        return new LocalStep("setHeader(" + name + ")", name, false, null);
    }

    /**
     * The header this step sets, or null.
     */
    String header() {
        return header;
    }

    @Override
    public String text() {
        return text;
    }

    @Override
    List<String> limitations() {
        return rule != null ? List.of(rule) : List.of();
    }

    @Override
    List<String> assumptions() {
        if (assumption != null) {
            return List.of(assumption);
        }
        return bean ? List.of(text + " is taken as local, without a side effect") : List.of();
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        throw new IllegalStateException("A local step is passed at once: " + text);
    }
}
