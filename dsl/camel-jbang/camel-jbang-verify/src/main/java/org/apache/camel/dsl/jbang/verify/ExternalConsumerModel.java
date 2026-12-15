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
 * A consumer of the base model that reads messages from outside and has no model of its own, such as {@code stream:in}
 * or a TCP server ({@code mina}, {@code netty}). It gives each message of the bounds once, in their order and one at a
 * time. It commits nothing and keeps nothing, so a message that is in flight when the JVM goes down is not given again
 * after the restart. With {@link #inOut()} its exchanges expect a reply, as for a TCP server with {@code sync=true},
 * and the reply, or the failure, goes back to the client. As there is no model to check this against, it is printed on
 * the Assumed line.
 */
public final class ExternalConsumerModel extends ConsumerModel {

    private final String uri;
    private final boolean inOut;

    public ExternalConsumerModel(String uri) {
        this(uri, false);
    }

    private ExternalConsumerModel(String uri, boolean inOut) {
        this.uri = uri;
        this.inOut = inOut;
    }

    /**
     * This consumer, with exchanges that expect a reply.
     */
    public ExternalConsumerModel inOut() {
        return new ExternalConsumerModel(uri, true);
    }

    @Override
    public String text() {
        return uri;
    }

    @Override
    boolean readsBounds() {
        return true;
    }

    @Override
    boolean replies() {
        return inOut;
    }

    @Override
    String noun() {
        return inOut ? "request" : "message";
    }

    @Override
    List<String> assumptions() {
        String reply = inOut ? ", and the reply or the failure goes back to the client" : "";
        String given = uri + " gives each " + noun() + " once, in order and one at a time, and not again after a restart"
                       + reply + " (a consumer without a model)";
        return inOut
                ? List.of(given, "a client that gets a failure may send the request again; that is not modelled")
                : List.of(given);
    }

    /**
     * In: the next message of the bounds that the consumer has not given yet.
     */
    @Override
    List<String> readable(State s, Program program) {
        return program.messages().stream().map(VerifyMessage::name).filter(s.inbox()::contains).limit(1).toList();
    }

    @Override
    void read(Search.Successors next, int route, String name) {
        Change change = next.branch();
        change.event(new Event.Read(next.message(name)));
        change.removeFile(name);
        change.start(route, name, null);
    }
}
