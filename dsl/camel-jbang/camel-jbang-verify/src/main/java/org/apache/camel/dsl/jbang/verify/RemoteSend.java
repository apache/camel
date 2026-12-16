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
 * A step of the base model: a send to a producer that is not local and has no model of its own, such as
 * {@code http:costly-api-call}. The send is an effect of the message, taken as not idempotent unless the user says
 * otherwise. It can fail, up to the bound of failed calls; the default error handler does not redeliver, so the
 * exchange fails. A failed call is taken as one that had no effect: a call that fails after the remote system acted,
 * such as one that times out, is not in the model. A send that returns is taken as kept by the remote system, which the
 * Assumed line says.
 * <p>
 * The phrases are the words of the story about the call, without a full stop.
 */
public final class RemoteSend extends Step {

    private final String uri;
    private final String label;
    private final boolean idempotent;

    public RemoteSend(String uri) {
        this(uri, uri, false);
    }

    private RemoteSend(String uri, String label, boolean idempotent) {
        this.uri = uri;
        this.label = label;
        this.idempotent = idempotent;
    }

    /**
     * This send, with the name the story gives the remote system, such as "the API".
     */
    public RemoteSend label(String label) {
        return new RemoteSend(uri, label, idempotent);
    }

    /**
     * This send, marked as idempotent: the remote system ignores a repeat of the same message.
     */
    public RemoteSend asIdempotent() {
        return new RemoteSend(uri, label, true);
    }

    @Override
    public String text() {
        return uri;
    }

    boolean idempotent() {
        return idempotent;
    }

    /**
     * A send that returns is taken as kept by the remote system: an option that makes a send return before that, such
     * as requestRequiredAcks=0 of kafka or deliveryPersistent=false of jms, is not checked.
     */
    @Override
    List<String> assumptions() {
        return List.of(uri + " keeps a message once the send to it returns (options that make a send return before"
                       + " that, such as requestRequiredAcks=0 of kafka or deliveryPersistent=false of jms, are not"
                       + " checked)");
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        VerifyMessage m = next.message(x);
        Change ok = next.branch();
        ok.effect();
        ok.event(new Event.Done(this, m));
        ok.advance();
        if (next.failuresLeft()) {
            Change failed = next.branch();
            failed.failures++;
            failed.event(new Event.CallFailed(this, m));
            failed.fail();
        }
    }

    /**
     * The label at the start of a sentence: a label such as "the API" starts with a capital, a URI as it is.
     */
    private String start() {
        return label.equals(uri) ? uri : Character.toUpperCase(label.charAt(0)) + label.substring(1);
    }

    String done(VerifyMessage m) {
        return start() + " is called with " + m.body();
    }

    String missed(VerifyMessage m) {
        return start() + " never got " + m.body();
    }

    String failed(VerifyMessage m) {
        return "the call to " + label + " with " + m.body() + " fails";
    }

    String label() {
        return label;
    }

    String gets() {
        return label + " gets its body";
    }

    String before() {
        // "the API call", and for a send without a label, which the story names by its URI, "the call to http:api"
        return label.equals(uri) ? "the call to " + uri : label + " call";
    }

    String twice() {
        return "calls " + label + " twice";
    }

    String again(VerifyMessage m) {
        return m.body() + " can be sent again";
    }
}
