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
 * A step of the base model: a send to {@code direct:name}. The exchange runs the steps of the route whose consumer is
 * that {@link DirectConsumerModel} on its own thread, and then goes on after this step, so the program of the route has
 * those steps in place of this one. A route that calls itself through direct, or a direct endpoint that no route
 * consumes, is outside the model.
 */
public final class DirectCallModel extends Step {

    private final String name;

    public DirectCallModel(String name) {
        this.name = name;
    }

    String endpoint() {
        return name;
    }

    @Override
    public String text() {
        return "direct:" + name;
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        throw new IllegalStateException("A direct call is replaced by the steps of its route: " + text());
    }
}
