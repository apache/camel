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
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the return of a remote send says about the remote system, read from the options of the send: the remote system
 * keeps the message once the send returns, or may lose it after that, or may write it twice. Read for the producers of
 * {@code kafka}, {@code jms} and {@code sjms}, from the code of these components on main:
 * <ul>
 * <li><b>kafka</b>: the producer goes on, in both its synchronous and its asynchronous mode, only when the Kafka client
 * has the acknowledgement that {@code requestRequiredAcks} asks for ({@code acks}, {@code all} by default). With
 * {@code all} the record is kept while an in-sync replica stays alive, as many as {@code min.insync.replicas} of the
 * broker have it and no unclean leader is elected, which the Assumed line takes as given; with {@code 1} the leader
 * acknowledges it before a follower has a copy, so a failure of the leader loses it; with {@code 0} the producer does
 * not wait for the broker at all. Camel always gives the client {@code enable.idempotence} ({@code enableIdempotence},
 * true by default), so the client takes it as set by the user: with idempotence on, it refuses {@code acks} other than
 * {@code all}, {@code retries=0} and more than 5 in-flight requests, and the producer does not start
 * ({@code ProducerConfig} of kafka-clients 4.4.0). With idempotence off, a retry after a lost acknowledgement writes
 * the record twice, unless {@code retries=0} (the client retries by default) or {@code acks=0}, which does not retry.
 * The options of {@code additionalProperties} come after the others, so {@code additionalProperties.acks} wins. A
 * transactional producer ({@code transacted}, {@code transactionalId}, {@code exactlyOnce}) commits the records when
 * the exchange completes, which the model does not have. {@code deliveryTimeoutMs}, {@code synchronous} and
 * {@code recordMetadata} do not change what a return means.</li>
 * <li><b>jms</b> and <b>sjms</b>: the delivery mode is {@code deliveryMode} (1 or 2), else {@code deliveryPersistent}
 * (true by default). Setting either turns {@code explicitQosEnabled} on, unless that is set; with it off, the producer
 * sends with the default of JMS, PERSISTENT. A NON_PERSISTENT message is lost when the broker fails. A send that waits
 * for a reply (InOut, unless {@code disableReplyTo}) only returns with the reply, which shows that the message got
 * there. With {@code preserveMessageQos} the delivery mode comes from the headers of each message, and a transacted
 * producer ({@code transacted}) may commit when the exchange completes (sjms always does), which the model does not
 * have.</li>
 * </ul>
 * What the model cannot read (a placeholder that does not resolve, a bean reference, the configuration of the component
 * given as a bean) leaves the send as kept by the remote system, an assumption that the Assumed line says with the
 * reason. Any other component is taken as keeping a message once the send returns.
 */
final class Delivery {

    /** The options of the producers that decide what a return means, as the reader looks them up for the component. */
    static final Map<String, List<String>> OPTIONS = Map.of(
            "kafka", List.of("requestRequiredAcks", "enableIdempotence", "retries", "maxInFlightRequest", "transacted",
                    "transactionalId", "exactlyOnce", "configuration",
                    "kafkaClientFactory", "additionalProperties"),
            "jms", List.of("deliveryPersistent", "deliveryMode", "explicitQosEnabled", "preserveMessageQos",
                    "transacted", "disableReplyTo", "timeToLive", "configuration"),
            "sjms", List.of("deliveryPersistent", "deliveryMode", "explicitQosEnabled", "preserveMessageQos",
                    "transacted", "disableReplyTo", "timeToLive"));

    /** The prefix of the options that the kafka producer gives the Kafka client as they are, after the others. */
    static final String KAFKA_ADDITIONAL = "additionalProperties.";
    /**
     * The keys of the Kafka client in {@code additionalProperties} that decide what a return means, and that the model
     * reads; the others, such as {@code sasl.jaas.config}, are ignored, and their values never printed. A value of
     * these keys is printed only when it is plain text; one that is not, a placeholder or a bean, by its key only.
     */
    static final Set<String> KAFKA_CLIENT_KEYS = Set.of(
            "acks", "enable.idempotence", "retries", "max.in.flight.requests.per.connection", "transactional.id");
    /**
     * What a record that the send keeps depends on, beyond the options: settings of the broker that verify cannot read.
     */
    private static final String ISR = ", while an in-sync replica stays alive (taken as given: min.insync.replicas of"
                                      + " the broker or the topic, 1 by default, sets how many replicas have it, and"
                                      + " the broker does not elect an unclean leader, unclean.leader.election.enable"
                                      + " being false by default)";
    /** The option that names the settings of the component that the reader cannot read ({@link RemoteSend#UNREAD}). */
    static final String UNREAD = "(unread settings)";
    /** The option that names the beans that Camel may autowire into the component ({@link RemoteSend#AUTOWIRED}). */
    static final String AUTOWIRED = "(autowired beans)";
    /** The option that names the settings of an asynchronous JMS send ({@link RemoteSend#ASYNC_SEND}). */
    static final String ASYNC_SEND = "(asynchronous sends)";

    /** The entry of the Assumed line, or null for a send that does not start. */
    final String assumed;
    /** The limitation rule, or null. */
    final String rule;
    /** Why the remote system may lose a message after the send returns, or null. */
    final String lost;
    /**
     * Whether the loss applies only when the exchange is InOnly: the send has no pattern of its own and no
     * disableReplyTo, so it waits for the reply of an InOut exchange.
     */
    final boolean lostInOnly;
    /** Why the remote system may write a message twice, or null. */
    final String twice;
    /** The setting that keeps the message and writes it once, as a label, and its options; or null. */
    final String setting;
    final Map<String, String> settingOptions;

    private Delivery(String assumed, String rule, String lost, boolean lostInOnly, String twice, String setting,
                     Map<String, String> settingOptions) {
        this.assumed = assumed;
        this.rule = rule;
        this.lost = lost;
        this.lostInOnly = lostInOnly;
        this.twice = twice;
        this.setting = setting;
        this.settingOptions = settingOptions;
    }

    private static Delivery kept(String assumed) {
        return new Delivery(assumed, null, null, false, null, null, Map.of());
    }

    /**
     * The delivery of a send to {@code uri} with the options, and the exchange pattern of the send (null for the one of
     * the exchange).
     */
    static Delivery of(String uri, Options options, Boolean inOut) {
        int colon = uri.indexOf(':');
        String scheme = colon > 0 ? uri.substring(0, colon).toLowerCase(Locale.ROOT) : "";
        Delivery delivery = switch (scheme) {
            case "kafka" -> kafka(uri, options);
            case "jms", "sjms" -> jms(uri, options, inOut);
            default -> kept(uri + " keeps a message once the send to it returns (the options that decide this are read"
                            + " for kafka, jms and sjms only)");
        };
        // a bean or a setting of the sources may change what the options decide: it only adds to what is not known, so
        // a send that the options keep and write once becomes an assumption, and one that they lose or write twice
        // keeps that, with the reason on its Assumed line too
        List<String> reasons = new ArrayList<>();
        if (options.isSet(ASYNC_SEND)) {
            reasons.add(options.get(ASYNC_SEND, null) + " makes a connection factory send asynchronously, so the send"
                        + " may return before the broker has the message");
        }
        if (options.isSet(AUTOWIRED)) {
            reasons.add(options.get(AUTOWIRED, null));
        }
        String why = reasons.isEmpty() ? null : String.join("; ", reasons);
        if (why == null || delivery.rule != null || delivery.assumed == null || delivery.assumed.contains(CANNOT)) {
            return delivery;
        }
        if (delivery.lost == null && delivery.twice == null) {
            return kept(uri + ("kafka".equals(scheme) ? " keeps a record" : " keeps a message")
                        + " once the send to it returns" + CANNOT + why);
        }
        return new Delivery(
                delivery.assumed + "; what else may happen, verify cannot check: " + why, null, delivery.lost,
                delivery.lostInOnly, delivery.twice, delivery.setting, delivery.settingOptions);
    }

    private static final String CANNOT = ", which verify cannot check: ";

    private static Delivery kafka(String uri, Options o) {
        String kept = uri + " keeps a record once the send to it returns";
        String unread = unread(o, "kafka");
        if (unread != null) {
            return kept(kept + ", which verify cannot check: " + unread);
        }
        // a flag turns the transactions on unless it is false; an id turns them on when it is set
        for (String option : List.of("transacted", "exactlyOnce", "transactionalId", KAFKA_ADDITIONAL + "transactional.id")) {
            String value = o.get(option, null);
            boolean flag = "transacted".equals(option) || "exactlyOnce".equals(option);
            if (value != null && (!flag || !"false".equalsIgnoreCase(value.strip()))) {
                return kept(kept + ", which verify cannot check: with " + option + "=" + value + " the records are kept"
                            + " when the Kafka transaction commits, as the exchange completes, which the model does not"
                            + " have");
            }
        }
        Value acks = value(o, "acks", "requestRequiredAcks", "all");
        Value idempotence = value(o, "enable.idempotence", "enableIdempotence", "true");
        Value retries = value(o, "retries", "retries", null);
        Value inFlight = value(o, "max.in.flight.requests.per.connection", "maxInFlightRequest", "5");
        // the Kafka client reads acks after a strip, in this case only
        String ack = acks.text.strip();
        ack = "-1".equals(ack) ? "all" : ack;
        Boolean idempotent = bool(idempotence.text);
        Integer retry = retries.text == null ? Integer.valueOf(Integer.MAX_VALUE) : number(retries.text);
        Integer flight = number(inFlight.text);
        for (Value v : List.of(acks, idempotence, retries, inFlight)) {
            if (v.text != null && (v == acks && !List.of("all", "1", "0").contains(ack)
                    || v == idempotence && idempotent == null || v == retries && (retry == null || retry < 0)
                    || v == inFlight && (flight == null || flight < 1))) {
                return kept(kept + ", which verify cannot check: " + unreadShown(v.option, v.text) + " is not a value it"
                            + " can read, such as"
                            + " a property placeholder it does not resolve");
            }
        }
        List<String> settings = new ArrayList<>(List.of(acks.shown(), idempotence.shown()));
        if (retries.text != null) {
            settings.add(retries.shown());
        }
        String shown = String.join(", ", settings);
        if (idempotent) {
            String refused = !"all".equals(ack) ? acks.shown()
                    : retry == 0 ? retries.shown() : flight > 5 ? inFlight.shown() : null;
            if (refused != null) {
                return new Delivery(
                        null, refused + " with " + idempotence.shown() + ": the Kafka client refuses it, so the producer"
                              + " does not start (with lazyStartProducer, every send fails), which the models do not"
                              + " have",
                        null, false, null, null, Map.of());
            }
            return kept(uri + " " + shown + ": a record is kept once the send returns" + ISR + ", and a retry does not"
                        + " write it twice");
        }
        String lost = switch (ack) {
            case "0" -> acks.shown() + ": the producer does not wait for the broker, which may never get the record";
            case "1" -> acks.shown() + ": the leader acknowledges the record before a follower has a copy, and fails";
            default -> null;
        };
        String twice = !"0".equals(ack) && retry > 0
                ? idempotence.shown() + ": the acknowledgement of the record is lost, and the producer sends it again"
                : null;
        if (lost == null && twice == null) {
            return kept(uri + " " + shown + ": a record is kept once the send returns" + ISR + ", and is not sent"
                        + " again");
        }
        List<String> what = new ArrayList<>();
        if (lost != null) {
            what.add("a record can be lost after the send returns");
        } else {
            what.add("a record is kept once the send returns" + ISR);
        }
        if (twice != null) {
            what.add("a retry after a lost acknowledgement can write it twice");
        }
        // the defaults keep a record and write it once, unless the client would refuse them with these options
        String setting = null;
        Map<String, String> options = Map.of();
        if (retry > 0 && flight <= 5) {
            List<String> labels = new ArrayList<>();
            if (!"all".equals(ack)) {
                labels.add(acks.option + "=all");
            }
            labels.add(idempotence.option + "=true");
            setting = String.join(", ", labels);
            options = Map.of(acks.option, "all", idempotence.option, "true");
        }
        return new Delivery(
                uri + " " + shown + ": " + String.join(", and ", what), null, lost, false, twice, setting,
                options);
    }

    private static Delivery jms(String uri, Options o, Boolean inOut) {
        String kept = uri + " keeps a message once the send to it returns";
        String unread = unread(o, uri.substring(0, uri.indexOf(':')).toLowerCase(Locale.ROOT));
        if (unread != null) {
            return kept(kept + ", which verify cannot check: " + unread);
        }
        for (String flag : List.of("preserveMessageQos", "transacted", "disableReplyTo", "deliveryPersistent",
                "explicitQosEnabled")) {
            if (o.isSet(flag) && bool(o.get(flag, null)) == null) {
                return kept(kept + ", which verify cannot check: " + flag + "=" + o.get(flag, null) + " is not a value"
                            + " it can read, such as a property placeholder it does not resolve");
            }
        }
        String mep = o.get("exchangePattern", null);
        if (mep != null && !"InOut".equalsIgnoreCase(mep.strip()) && !"InOnly".equalsIgnoreCase(mep.strip())) {
            return kept(kept + ", which verify cannot check: exchangePattern=" + mep + " is not a value it can read,"
                        + " such as a property placeholder it does not resolve, and the pattern decides whether the"
                        + " send waits for the reply");
        }
        String ttl = o.get("timeToLive", null);
        // a JMS time-to-live is a long in milliseconds, so 30 days (2592000000) is a value it can read
        Long live = ttl == null ? Long.valueOf(-1) : longNumber(ttl);
        if (live == null) {
            return kept(kept + ", which verify cannot check: timeToLive=" + ttl + " is not a value it can read, such as"
                        + " a property placeholder it does not resolve");
        }
        if (flag(o, "preserveMessageQos", false)) {
            return kept(kept + ", which verify cannot check: with preserveMessageQos=true the delivery mode comes from"
                        + " the JMSDeliveryMode header of each message");
        }
        if (flag(o, "transacted", false)) {
            return kept(kept + ", which verify cannot check: with transacted=true the message is kept when its JMS"
                        + " transaction commits, which may be when the exchange completes, which the model does not"
                        + " have");
        }
        String mode = o.get("deliveryMode", null);
        boolean persistent;
        String shown;
        if (mode != null) {
            if (!"1".equals(mode.strip()) && !"2".equals(mode.strip())) {
                return kept(kept + ", which verify cannot check: deliveryMode=" + mode + " is not a value it can read,"
                            + " such as a property placeholder it does not resolve");
            }
            persistent = "2".equals(mode.strip());
            shown = "deliveryMode=" + mode.strip();
        } else {
            persistent = flag(o, "deliveryPersistent", true);
            shown = "deliveryPersistent=" + persistent + (o.isSet("deliveryPersistent") ? "" : " (default)");
        }
        // setting the delivery mode or timeToLive turns explicitQosEnabled on, unless that is set (configuredQoS)
        boolean explicit = o.isSet("explicitQosEnabled")
                ? flag(o, "explicitQosEnabled", false) : mode != null || o.isSet("deliveryPersistent") || ttl != null;
        if (persistent || !explicit) {
            String why = persistent
                    ? shown : shown + ", explicitQosEnabled=false: the producer sends with the default delivery mode of"
                              + " JMS, PERSISTENT, so";
            // jms:topic:orders, or jms://topic:orders, which Camel reads the same
            String path = uri.substring(uri.indexOf(':') + 1).toLowerCase(Locale.ROOT);
            path = path.startsWith("//") ? path.substring(2) : path;
            if (path.startsWith("topic:") || path.startsWith("temp-topic:")) {
                return kept(kept + ", which verify cannot check: a message sent to a topic is kept only for the"
                            + " subscribers that the topic has at the time of the send, durable ones included");
            }
            if (explicit && live > 0) {
                return kept(kept + ", which verify cannot check: timeToLive=" + ttl.strip() + ": the broker drops a"
                            + " message that is not consumed within that time");
            }
            return kept(uri + " " + why + (persistent ? ":" : "") + " a message is kept once the send returns, as JMS"
                        + " has it for a PERSISTENT message that the connection factory sends synchronously (its"
                        + " default)");
        }
        boolean inOnly = flag(o, "disableReplyTo", false) || Boolean.FALSE.equals(inOut);
        if (!inOnly && Boolean.TRUE.equals(inOut)) {
            return kept(uri + " " + shown + ": the send waits for the reply (InOut), which shows that the message got"
                        + " there");
        }
        String setting = mode != null ? "deliveryMode=2" : "deliveryPersistent=true";
        return new Delivery(
                uri + " " + shown + ": a NON_PERSISTENT message can be lost after the send returns, when the broker"
                            + " fails" + (inOnly ? "" : ", unless the send waits for the reply (InOut)"),
                null, shown + ": the broker fails, and does not keep a NON_PERSISTENT message", !inOnly, null, setting,
                mode != null ? Map.of("deliveryMode", "2") : Map.of("deliveryPersistent", "true"));
    }

    /**
     * The first of the options of the component that decide what a return means and that the model cannot read, or
     * null: a bean of the project ({@code configuration}, {@code kafkaClientFactory}, the map of
     * {@code additionalProperties}, or a value such as {@code #acks} or {@code #bean:acks}), or a value that is not
     * plain text, such as a property placeholder that does not resolve or an expression of a {@code toD}. The other
     * options of the send, such as a serializer, do not change what a return means.
     */
    private static String unread(Options o, String scheme) {
        if (o.isSet(UNREAD)) {
            return o.get(UNREAD, null) + " in the properties or on the URI: a key that is none of the options of the"
                   + " component, or one option in two spellings with two values, which verify does not read";
        }
        for (Map.Entry<String, String> option : o.values().entrySet()) {
            String name = option.getKey();
            String value = option.getValue();
            boolean decides = OPTIONS.get(scheme).contains(name) || name.startsWith(KAFKA_ADDITIONAL)
                    && KAFKA_CLIENT_KEYS.contains(name.substring(KAFKA_ADDITIONAL.length()));
            if (!decides) {
                continue;
            }
            boolean bean = "configuration".equals(name) || "kafkaClientFactory".equals(name)
                    || "additionalProperties".equals(name);
            if (bean || value != null && value.strip().startsWith("#")) {
                return unreadShown(name, value) + " is a bean, whose settings verify does not read";
            }
            if (value == null || value.contains("{{") || value.contains("${") || value.contains("}}")) {
                return unreadShown(name, value) + " is not a value it can read, such as a property placeholder it does"
                       + " not resolve";
            }
        }
        return null;
    }

    /**
     * An option whose value the model cannot read, as the Assumed line names it: with its value, but an option of
     * {@code additionalProperties} by its key only, as the map may hold credentials.
     */
    private static String unreadShown(String name, String value) {
        return name.startsWith("additionalProperties") ? name : name + "=" + value;
    }

    /**
     * A setting of the Kafka client: the option of {@code additionalProperties} when it is given, which the producer
     * applies last, else the option of the endpoint, else its default.
     */
    private static Value value(Options o, String client, String option, String defaultValue) {
        String additional = KAFKA_ADDITIONAL + client;
        if (o.isSet(additional)) {
            return new Value(additional, o.get(additional, null), false);
        }
        return new Value(option, o.isSet(option) ? o.get(option, null) : defaultValue, !o.isSet(option));
    }

    private record Value(String option, String text, boolean byDefault) {
        String shown() {
            return option + "=" + text + (byDefault ? " (default)" : "");
        }
    }

    /** A flag of the options, read as {@link #bool(String)} reads it, or its default when it is not set. */
    private static boolean flag(Options o, String name, boolean defaultValue) {
        Boolean value = bool(o.get(name, null));
        return value != null ? value : defaultValue;
    }

    /** True or false, as Camel and the Kafka client read a flag, ignoring case; null for anything else. */
    private static Boolean bool(String text) {
        if (text == null) {
            return null;
        }
        String t = text.strip();
        return "true".equalsIgnoreCase(t) ? Boolean.TRUE : "false".equalsIgnoreCase(t) ? Boolean.FALSE : null;
    }

    private static Long longNumber(String text) {
        try {
            return Long.valueOf(text.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer number(String text) {
        try {
            return Integer.valueOf(text.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
