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
import java.util.Map;
import java.util.Set;

import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * A step of the base model: a send to a producer that is not local and has no model of its own, such as
 * {@code http:costly-api-call}. The send is an effect of the message, taken as not idempotent unless the user says
 * otherwise. It can fail, up to the bound of failed calls; the default error handler does not redeliver, so the
 * exchange fails. A failed call is taken as one that had no effect: a call that fails after the remote system acted,
 * such as one that times out, is not in the model.
 * <p>
 * What a return means is read from the options of the send for kafka, jms and sjms ({@link Delivery}): the remote
 * system keeps the message once the send returns, or may lose it after that (the send returns and the exchange goes on,
 * but the message has no effect), or may write it twice. A loss or a second write is a fault of the remote system, so
 * it counts as a failed call, within the same bound. A send of any other component, or one whose options the model
 * cannot read, is taken as kept by the remote system once it returns, which the Assumed line says.
 * <p>
 * The phrases are the words of the story about the call, without a full stop.
 */
public final class RemoteSend extends Step {

    /** The prefix of the options that the kafka producer gives the Kafka client as they are, after the others. */
    public static final String ADDITIONAL = Delivery.KAFKA_ADDITIONAL;
    /** The keys of the Kafka client in {@code additionalProperties} that the model reads; the others are ignored. */
    public static final Set<String> ADDITIONAL_KEYS = Delivery.KAFKA_CLIENT_KEYS;
    /**
     * The option that names the settings of the component in the properties that the reader cannot read as one value of
     * an option, such as a key that is none of its options, or one option given twice with different values.
     */
    public static final String UNREAD = Delivery.UNREAD;
    /** The option that names the beans of the sources that Camel may autowire into the component of the send. */
    public static final String AUTOWIRED = Delivery.AUTOWIRED;
    /** The option that names the settings of the sources that make a JMS connection factory send asynchronously. */
    public static final String ASYNC_SEND = Delivery.ASYNC_SEND;

    private final String uri;
    private final String label;
    private final boolean idempotent;
    private final Options options;
    private final Boolean inOut;
    private final Delivery delivery;

    public RemoteSend(String uri) {
        this(uri, uri, false, Options.NONE, null);
    }

    private RemoteSend(String uri, String label, boolean idempotent, Options options, Boolean inOut) {
        this.uri = uri;
        this.label = label;
        this.idempotent = idempotent;
        this.options = options;
        this.inOut = inOut;
        this.delivery = Delivery.of(uri, options, inOut);
    }

    /**
     * This send, with the name the story gives the remote system, such as "the API".
     */
    public RemoteSend label(String label) {
        return new RemoteSend(uri, label, idempotent, options, inOut);
    }

    /**
     * This send, marked as idempotent: the remote system ignores a repeat of the same message.
     */
    public RemoteSend asIdempotent() {
        return new RemoteSend(uri, label, true, options, inOut);
    }

    /**
     * This send, with an option of the endpoint or of its component, such as {@code requestRequiredAcks=1}. Only the
     * options that decide what a return means are read ({@link #deliveryOptions(String)}); the others are ignored.
     */
    public RemoteSend option(String name, String value) {
        return new RemoteSend(uri, label, idempotent, options.with(name, value), inOut);
    }

    /**
     * This send, with the exchange pattern of the send ({@code to(ExchangePattern.InOut, ...)}, or
     * {@code exchangePattern} on the URI, which wins, as in {@code SendProcessor}): true for InOut, false for InOnly.
     */
    public RemoteSend pattern(boolean inOut) {
        return new RemoteSend(uri, label, idempotent, options, inOut);
    }

    /**
     * The options of the producer of the component that decide what a return means, which the reader looks up in the
     * properties of the component ({@code camel.component.kafka.requestRequiredAcks}) when the endpoint does not set
     * them; empty for a component whose options are not read. For kafka, the options of {@code additionalProperties}
     * are read too, by the name {@code additionalProperties.acks} and the like.
     */
    public static List<String> deliveryOptions(String scheme) {
        return Delivery.OPTIONS.getOrDefault(scheme, List.of());
    }

    @Override
    public String text() {
        return uri;
    }

    boolean idempotent() {
        return idempotent;
    }

    @Override
    List<String> assumptions() {
        return delivery.assumed == null ? List.of() : List.of(delivery.assumed);
    }

    @Override
    List<String> limitations() {
        return delivery.rule == null ? List.of() : List.of(delivery.rule);
    }

    /**
     * The setting that keeps the message once the send returns and writes it once, for a send that may lose it or write
     * it twice.
     */
    @Override
    List<Variant> variants() {
        // an idempotent remote system ignores the second write, so only a loss is left to avoid
        if (delivery.setting == null || idempotent && delivery.lost == null) {
            return List.of();
        }
        RemoteSend other = this;
        for (Map.Entry<String, String> option : delivery.settingOptions.entrySet()) {
            other = other.option(option.getKey(), option.getValue());
        }
        return List.of(new Variant(delivery.setting, other));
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
            // a send that waits for the reply returns with it: a pattern of the send itself is decided by the delivery,
            // so only that of the exchange is left
            if (delivery.lost != null && !(delivery.lostInOnly && x.inOut())) {
                // the send returns, and the exchange goes on, but the remote system loses the message
                Change lost = next.branch();
                lost.failures++;
                lost.event(new Event.LostAfterReturn(this, m));
                lost.advance();
            }
            if (delivery.twice != null) {
                Change twice = next.branch();
                twice.failures++;
                twice.effect();
                twice.effect();
                twice.event(new Event.WrittenTwice(this, m));
                twice.advance();
            }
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

    /** The sentence of a send that returns, after which the remote system loses the message. */
    String lostAfterReturn(VerifyMessage m) {
        return done(m) + ", and the send returns, but " + m.body() + " is lost (" + delivery.lost + ")";
    }

    /** The end of a run in which the remote system lost the message after the send returned. */
    String lostAfter(VerifyMessage m) {
        return start() + " lost " + m.body() + " after the send to it returned";
    }

    /** Why the remote system can lose a message after the send returns, in words that start in lower case. */
    String losesWhy() {
        return label + " can lose a message after the send to it returns (" + delivery.lost + ")";
    }

    /** The sentence of a send that the remote system writes twice. */
    String writtenTwice(VerifyMessage m) {
        return done(m) + ", and " + m.body() + " is written twice (" + delivery.twice + ")";
    }

    /** Why the remote system can write a message twice, in words that start in lower case. */
    String twiceWhy() {
        return label + " can write a message twice for one send (" + delivery.twice + ")";
    }

    /** The end of a run in which the remote system wrote the message twice. */
    String hasTwice(VerifyMessage m) {
        return label + " has " + m.body() + " twice";
    }
}
