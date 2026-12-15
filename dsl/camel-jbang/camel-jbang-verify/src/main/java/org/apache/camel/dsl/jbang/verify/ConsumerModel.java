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
 * The consumer of a route: what starts its exchanges. Exactly one route reads the messages of the bounds from outside
 * (a {@link FileConsumerModel} or an {@link ExternalConsumerModel}); the other routes take them from a route that hands
 * them over ({@link DirectConsumerModel}, {@link SedaConsumerModel}).
 */
public abstract sealed class ConsumerModel extends Model
        permits FileConsumerModel, ExternalConsumerModel, DirectConsumerModel, SedaConsumerModel {

    /**
     * Whether this consumer reads the messages of the bounds from outside.
     */
    boolean readsBounds() {
        return false;
    }

    /**
     * Whether the exchanges of this consumer expect a reply (exchange pattern InOut).
     */
    boolean replies() {
        return false;
    }

    /**
     * The word for a message of this consumer in the bounds and the story, such as "file".
     */
    String noun() {
        return "message";
    }

    /**
     * In: the messages a read can pick now, by name.
     */
    List<String> readable(State s, Program program) {
        return List.of();
    }

    /**
     * In: the consumer reads the message, and the route of index {@code route} starts with an exchange for it.
     */
    void read(Search.Successors next, int route, String name) {
        throw new IllegalStateException("This consumer reads no message from outside: " + text());
    }
}
