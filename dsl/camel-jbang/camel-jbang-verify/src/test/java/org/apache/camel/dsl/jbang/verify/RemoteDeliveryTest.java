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

import org.apache.camel.dsl.jbang.verify.Result.Verdict;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the return of a remote send means, read from the options of the kafka, jms and sjms producers: kept by the
 * remote system, lost after it, written twice, a producer that does not start, or an assumption when the options cannot
 * be read. The bounds have no crash, so a verdict that fails comes from the options of the send.
 */
class RemoteDeliveryTest {

    /** What a record that the send keeps depends on: settings of the broker that verify takes as given. */
    private static final String ISR
            = "while an in-sync replica stays alive (taken as given: min.insync.replicas of the broker or the topic, 1 by default, sets how many replicas have it, and the broker does not elect an unclean leader, unclean.leader.election.enable being false by default)";

    private static final Bounds BOUNDS = Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0);

    private static RemoteSend send(String uri, String... options) {
        RemoteSend send = new RemoteSend(uri);
        for (int i = 0; i < options.length; i += 2) {
            send = send.option(options[i], options[i + 1]);
        }
        return send;
    }

    private static VerifyRoute fromFile(RemoteSend send) {
        return VerifyRoute.of(new FileConsumerModel("in"), send);
    }

    private static Result check(VerifyRoute route) {
        return Verifier.check(route, BOUNDS);
    }

    /**
     * The text report with every run of white space as one space, so that a sentence is found as it is, however the
     * report wraps it.
     */
    private static String text(VerifyRoute route) {
        return TextReport.render(route, BOUNDS).replaceAll("\\s+", " ");
    }

    @Test
    void kafkaWithTheDefaultsKeepsARecordAndWritesItOnce() {
        VerifyRoute route = fromFile(send("kafka:orders"));
        assertThat(check(route).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(check(route).verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.OK);
        assertThat(text(route)).contains(
                "Assumed kafka:orders requestRequiredAcks=all (default), enableIdempotence=true (default): a record is kept"
                                         + " once the send returns, " + ISR + ", and a retry does not write it"
                                         + " twice");
        // -1 is all
        assertThat(check(fromFile(send("kafka:orders", "requestRequiredAcks", "-1"))).limitations()).isEmpty();
    }

    @Test
    void kafkaWithAcksOneLosesARecordAfterTheSendReturnsAndARetryWritesItTwice() {
        VerifyRoute route = fromFile(send("kafka:orders", "requestRequiredAcks", "1", "enableIdempotence", "false"));
        Result result = check(route);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(result.guarantee()).isEqualTo("none");
        // the defaults keep the record and write it once, which the other settings show
        assertThat(TextReport.render(route, BOUNDS)).isEqualTo(
                """
                        Route    file:in -> kafka:orders
                        Models   file (Camel 4.25.0); kafka:orders is a remote send
                        Assumed  kafka:orders requestRequiredAcks=1, enableIdempotence=false: a record can be lost after the send returns, and
                                 a retry after a lost acknowledgement can write it twice
                        Bounds   1 file, at most 1 failed call

                        NoLoss              FAILED   counterexample below
                        NoDuplicateEffect   FAILED   counterexample below

                        Guarantee: none. kafka:orders can lose a message after the send to it returns (requestRequiredAcks=1: the leader
                        acknowledges the record before a follower has a copy, and fails), and kafka:orders can write a message twice for one
                        send (enableIdempotence=false: the acknowledgement of the record is lost, and the producer sends it again).

                        How NoLoss fails:
                          1. f1 (body A) is read. kafka:orders is called with A, and the send returns, but A is lost (requestRequiredAcks=1:
                             the leader acknowledges the record before a follower has a copy, and fails). f1 is moved to .camel.
                          kafka:orders lost A after the send to it returned, and no step meant to drop it. No error was logged.

                        How NoDuplicateEffect fails:
                          1. f1 (body A) is read. kafka:orders is called with A, and A is written twice (enableIdempotence=false: the
                             acknowledgement of the record is lost, and the producer sends it again).
                          So kafka:orders has A twice.

                        Other settings, same bounds:
                          requestRequiredAcks=all, enableIdempotence=true effectively once: no counterexample within these bounds
                        """);
    }

    @Test
    void kafkaWithAcksZeroLosesARecordAndDoesNotRetry() {
        Result result = check(fromFile(send("kafka:orders", "requestRequiredAcks", "0", "enableIdempotence", "false")));
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.OK);
        assertThat(result.guarantee()).isEqualTo("at most once");
    }

    @Test
    void kafkaWithoutIdempotenceKeepsARecordButARetryWritesItTwice() {
        VerifyRoute route = fromFile(send("kafka:orders", "enableIdempotence", "false"));
        Result result = check(route);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(text(route)).contains("Guarantee: at least once. kafka:orders can write a message twice for one"
                                         + " send (enableIdempotence=false:")
                .contains(" enableIdempotence=true effectively once");
        // without retries, the record is not sent again
        Result noRetry = check(fromFile(send("kafka:orders", "enableIdempotence", "false", "retries", "0")));
        assertThat(noRetry.guarantee()).isEqualTo("effectively once");
        assertThat(text(fromFile(send("kafka:orders", "enableIdempotence", "false", "retries", "0"))))
                .contains("kafka:orders requestRequiredAcks=all (default), enableIdempotence=false, retries=0: a record"
                          + " is kept once the send returns, " + ISR + ", and is not sent again")
                .doesNotContain("Other settings");
    }

    @Test
    void kafkaRefusesIdempotenceWithOtherAcksNoRetriesOrManyRequestsInFlight() {
        for (String[] options : List.of(
                new String[] { "requestRequiredAcks", "1" },
                new String[] { "retries", "0" },
                new String[] { "maxInFlightRequest", "6" },
                new String[] { "requestRequiredAcks", "0", "enableIdempotence", "true" })) {
            Result result = check(fromFile(send("kafka:orders", options)));
            assertThat(result.verdict(Property.NO_LOSS)).as(options[0]).isEqualTo(Verdict.NOT_CHECKED);
            assertThat(result.limitations()).as(options[0]).singleElement().asString()
                    .startsWith("kafka:orders: " + options[0] + "=" + options[1] + " with enableIdempotence=true")
                    .contains("the Kafka client refuses it, so the producer does not start");
        }
    }

    @Test
    void kafkaAdditionalPropertiesComeLast() {
        Result result = check(fromFile(send("kafka:orders", "requestRequiredAcks", "all", "enableIdempotence", "false",
                "additionalProperties.acks", "0")));
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(text(fromFile(send("kafka:orders", "additionalProperties.enable.idempotence", "false"))))
                .contains("kafka:orders requestRequiredAcks=all (default), additionalProperties.enable.idempotence=false:")
                .doesNotContain("enableIdempotence=");
    }

    @Test
    void kafkaOptionsThatCannotBeReadStayAnAssumption() {
        for (String[] options : List.of(
                new String[] { "requestRequiredAcks", "{{acks}}" },
                new String[] { "enableIdempotence", "{{idempotent}}" },
                new String[] { "retries", "many" },
                new String[] { "configuration", "#kafkaConfiguration" },
                new String[] { "requestRequiredAcks", "#acks" })) {
            VerifyRoute route = fromFile(send("kafka:orders", "enableIdempotence", "false", options[0], options[1]));
            Result result = check(route);
            assertThat(result.limitations()).as(options[1]).isEmpty();
            assertThat(result.verdict(Property.NO_LOSS)).as(options[1]).isEqualTo(Verdict.OK);
            assertThat(text(route)).as(options[1])
                    .contains("Assumed kafka:orders keeps a record once the send to it returns, which verify cannot"
                              + " check: " + options[0] + "=" + options[1]);
        }
    }

    @Test
    void aTransactionalKafkaProducerStaysAnAssumption() {
        for (String[] options : List.of(
                new String[] { "transacted", "true" },
                new String[] { "transactionalId", "tx" },
                new String[] { "exactlyOnce", "true" },
                new String[] { "additionalProperties.transactional.id", "tx" })) {
            VerifyRoute route = fromFile(send("kafka:orders", "requestRequiredAcks", "0", "enableIdempotence", "false",
                    options[0], options[1]));
            assertThat(check(route).verdict(Property.NO_LOSS)).as(options[0]).isEqualTo(Verdict.OK);
            assertThat(text(route)).as(options[0]).contains("which verify cannot check: with " + options[0] + "="
                                                            + options[1] + " the records are kept when the Kafka");
        }
        assertThat(check(fromFile(send("kafka:orders", "requestRequiredAcks", "0", "enableIdempotence", "false",
                "transacted", "false"))).verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
    }

    @Test
    void aNonPersistentJmsMessageSentInOnlyCanBeLost() {
        for (String scheme : List.of("jms", "sjms")) {
            VerifyRoute route = fromFile(send(scheme + ":queue:orders", "deliveryPersistent", "false"));
            Result result = check(route);
            assertThat(result.verdict(Property.NO_LOSS)).as(scheme).isEqualTo(Verdict.FAILED);
            assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).as(scheme).isEqualTo(Verdict.OK);
            assertThat(text(route)).as(scheme)
                    .contains(scheme + ":queue:orders is called with A, and the send returns, but A is lost"
                              + " (deliveryPersistent=false: the")
                    .contains(" deliveryPersistent=true effectively once");
        }
        assertThat(check(fromFile(send("jms:queue:orders", "deliveryMode", "1"))).verdict(Property.NO_LOSS))
                .isEqualTo(Verdict.FAILED);
        assertThat(text(fromFile(send("jms:queue:orders", "deliveryMode", "1")))).contains(" deliveryMode=2 ");
    }

    @Test
    void aPersistentJmsMessageIsKept() {
        assertThat(text(fromFile(send("jms:queue:orders")))).contains(
                "Assumed jms:queue:orders deliveryPersistent=true (default): a message is kept once the send returns,"
                                                                      + " as JMS has it for a PERSISTENT message that"
                                                                      + " the connection factory sends synchronously"
                                                                      + " (its default)");
        // deliveryMode wins over deliveryPersistent
        assertThat(check(fromFile(send("jms:queue:orders", "deliveryPersistent", "false", "deliveryMode", "2")))
                .verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        // without explicitQosEnabled the producer does not use the delivery mode of the endpoint
        VerifyRoute route = fromFile(send("jms:queue:orders", "deliveryPersistent", "false", "explicitQosEnabled", "false"));
        assertThat(check(route).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(text(route)).contains("explicitQosEnabled=false: the producer sends with the default delivery mode"
                                         + " of JMS, PERSISTENT");
    }

    @Test
    void aJmsSendThatWaitsForTheReplyIsNotLost() {
        // a consumer that replies makes the exchange InOut, and so the send
        VerifyRoute inOut = VerifyRoute.of(new ExternalConsumerModel("platform-http:/orders").inOut(),
                send("jms:queue:orders", "deliveryPersistent", "false"));
        Bounds bounds = Bounds.of(new VerifyMessage("r1", "A")).withCrashes(0);
        assertThat(Verifier.check(inOut, bounds).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        // unless it does not wait for a reply
        VerifyRoute disabled = VerifyRoute.of(new ExternalConsumerModel("platform-http:/orders").inOut(),
                send("jms:queue:orders", "deliveryPersistent", "false", "disableReplyTo", "true"));
        assertThat(Verifier.check(disabled, bounds).verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        // or the send is InOnly
        VerifyRoute inOnly = VerifyRoute.of(new ExternalConsumerModel("platform-http:/orders").inOut(),
                send("jms:queue:orders", "deliveryPersistent", "false").pattern(false));
        assertThat(Verifier.check(inOnly, bounds).verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        // and a send InOut from a file waits for the reply
        VerifyRoute fromFile = fromFile(send("jms:queue:orders", "deliveryPersistent", "false").pattern(true));
        assertThat(check(fromFile).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(text(fromFile)).contains("deliveryPersistent=false: the send waits for the reply (InOut), which"
                                            + " shows that the message got");
    }

    @Test
    void jmsOptionsThatCannotBeReadStayAnAssumption() {
        for (String[] options : List.of(
                new String[] { "preserveMessageQos", "true" },
                new String[] { "transacted", "true" },
                new String[] { "deliveryMode", "{{mode}}" },
                new String[] { "explicitQosEnabled", "{{qos}}" },
                new String[] { "configuration", "#jmsConfiguration" })) {
            VerifyRoute route = fromFile(send("jms:queue:orders", "deliveryPersistent", "false", options[0], options[1]));
            assertThat(check(route).verdict(Property.NO_LOSS)).as(options[0]).isEqualTo(Verdict.OK);
            assertThat(text(route)).as(options[0])
                    .contains("Assumed jms:queue:orders keeps a message once the send to it returns, which verify"
                              + " cannot check:");
        }
    }

    @Test
    void aLossOrASecondWriteIsAFailedCall() {
        RemoteSend kafka = send("kafka:orders", "requestRequiredAcks", "1", "enableIdempotence", "false");
        assertThat(Verifier.check(fromFile(kafka), BOUNDS.withFailedCalls(1)).guarantee()).isEqualTo("none");
        Result none = Verifier.check(fromFile(kafka), BOUNDS.withFailedCalls(0));
        assertThat(none.guarantee()).isEqualTo("effectively once");
        // and a component whose options are not read keeps the message
        Result http = check(fromFile(send("http:api", "requestRequiredAcks", "0")));
        assertThat(http.guarantee()).isEqualTo("effectively once");
    }

    @Test
    void aPersistentJmsMessageThatCanExpireOrGoesToATopicStaysAnAssumption() {
        // timeToLive turns explicitQosEnabled on, and the broker drops a message that is not consumed in time
        VerifyRoute ttl = fromFile(send("jms:queue:orders", "timeToLive", "1000"));
        assertThat(check(ttl).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(text(ttl)).contains("Assumed jms:queue:orders keeps a message once the send to it returns, which"
                                       + " verify cannot check: timeToLive=1000: the broker drops a message that is"
                                       + " not consumed within that time");
        // a time-to-live is a long: 30 days does not fit in an int and is still read
        assertThat(text(fromFile(send("jms:queue:orders", "timeToLive", "2592000000"))))
                .contains("verify cannot check: timeToLive=2592000000: the broker drops a message")
                .doesNotContain("is not a value it can read");
        assertThat(text(fromFile(send("sjms:queue:orders", "timeToLive", "{{ttl}}"))))
                .contains("which verify cannot check: timeToLive={{ttl}} is not a value it can read");
        // without explicit QoS the producer does not set it; -1 is the default, no expiry
        assertThat(text(fromFile(send("jms:queue:orders", "timeToLive", "1000", "explicitQosEnabled", "false"))))
                .contains("deliveryPersistent=true (default): a message is kept").doesNotContain("timeToLive");
        assertThat(text(fromFile(send("jms:queue:orders", "timeToLive", "-1"))))
                .contains("deliveryPersistent=true (default): a message is kept");
        // a topic keeps a message only for its subscribers at the time of the send
        for (String uri : List.of("jms:topic:orders", "sjms:topic:orders", "jms:temp-topic:replies")) {
            assertThat(text(fromFile(send(uri)))).as(uri).contains(
                    "Assumed " + uri + " keeps a message once the send to it returns, which verify cannot check: a"
                                                                   + " message sent to a topic is kept only for the"
                                                                   + " subscribers that the topic has at the time of the"
                                                                   + " send");
        }
        // a NON_PERSISTENT message to a topic can still be lost
        assertThat(check(fromFile(send("jms:topic:orders", "deliveryPersistent", "false"))).verdict(Property.NO_LOSS))
                .isEqualTo(Verdict.FAILED);
    }

    @Test
    void aJmsPatternThatCannotBeReadStaysAnAssumption() {
        Bounds bounds = Bounds.of(new VerifyMessage("r1", "A")).withCrashes(0);
        VerifyRoute route = VerifyRoute.of(new ExternalConsumerModel("platform-http:/orders").inOut(),
                send("jms:queue:orders", "deliveryPersistent", "false", "exchangePattern", "{{mep}}"));
        assertThat(Verifier.check(route, bounds).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(TextReport.render(route, bounds).replaceAll("\\s+", " "))
                .contains("jms:queue:orders keeps a message once the send to it returns, which verify cannot check:"
                          + " exchangePattern={{mep}} is not a value it can read");
        // without it, the send of an InOut exchange waits for the reply
        VerifyRoute inOut = VerifyRoute.of(new ExternalConsumerModel("platform-http:/orders").inOut(),
                send("jms:queue:orders", "deliveryPersistent", "false", "exchangePattern", "InOut"));
        assertThat(TextReport.render(inOut, bounds)).contains("the send waits for the reply (InOut)");
    }

    @Test
    void settingsThatTheReaderCannotReadStayAnAssumption() {
        for (String uri : List.of("kafka:orders", "jms:queue:orders", "sjms:queue:orders")) {
            VerifyRoute route = fromFile(send(uri, "requestRequiredAcks", "0", "enableIdempotence", "false",
                    "deliveryPersistent", "false", RemoteSend.UNREAD, "camel.component.x.configuration.foo"));
            assertThat(check(route).verdict(Property.NO_LOSS)).as(uri).isEqualTo(Verdict.OK);
            assertThat(text(route)).as(uri).contains("which verify cannot check: camel.component.x.configuration.foo in"
                                                     + " the properties or on the URI: a key that is none of the"
                                                     + " options of the"
                                                     + " component, or one option in two spellings with two values,"
                                                     + " which verify does not read");
        }
        // a client factory of the project gets the settings of the client, and may change them
        assertThat(text(fromFile(send("kafka:orders", "requestRequiredAcks", "0", "enableIdempotence", "false",
                "kafkaClientFactory", "myFactory"))))
                .contains("which verify cannot check: kafkaClientFactory=myFactory is a bean");
        // the Kafka client reads acks in lower case only, so ALL is not a value it accepts
        assertThat(text(fromFile(send("kafka:orders", "requestRequiredAcks", "ALL"))))
                .contains("which verify cannot check: requestRequiredAcks=ALL is not a value it can read");
        // a flag with white space around it is read as Camel reads the others
        assertThat(check(fromFile(send("jms:queue:orders", "deliveryPersistent", "false", "disableReplyTo", "true ")))
                .verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
    }

    @Test
    void aValueThatIsNotPlainTextStaysAnAssumption() {
        // the map of additionalProperties as a bean, applied last by the client, may hold any acks
        for (String[] options : List.of(
                new String[] { "additionalProperties", "#myProps", "is a bean" },
                new String[] { "additionalProperties", "myProps", "is a bean" },
                new String[] { "additionalProperties.acks", "#bean:acks", "is a bean" },
                new String[] { "additionalProperties.acks", "{{acks}}", "is not a value it can read" },
                new String[] {
                        "additionalProperties.enable.idempotence", "${header.idempotence}",
                        "is not a value it can read" },
                new String[] { "retries", "${header.retries}", "is not a value it can read" })) {
            VerifyRoute route = fromFile(send("kafka:orders", options[0], options[1]));
            assertThat(check(route).verdict(Property.NO_LOSS)).as(options[1]).isEqualTo(Verdict.OK);
            // a value of additionalProperties, which may hold credentials, is never printed
            String shown = options[0].startsWith("additionalProperties") ? options[0] : options[0] + "=" + options[1];
            assertThat(text(route)).as(options[1]).contains("kafka:orders keeps a record once the send to it returns,"
                                                            + " which verify cannot check: " + shown + " "
                                                            + options[2]);
            if (options[0].startsWith("additionalProperties")) {
                assertThat(text(route)).as(options[1]).doesNotContain(options[1]);
            }
        }
        // a key of additionalProperties that the model does not read is ignored, and its value never printed
        VerifyRoute sasl = fromFile(send("kafka:orders", "additionalProperties.sasl.jaas.config",
                "${file:/etc/kafka/jaas.properties:sasl.jaas.config}"));
        assertThat(check(sasl).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(text(sasl)).contains("enableIdempotence=true (default): a record is kept")
                .doesNotContain("sasl").doesNotContain("jaas").doesNotContain("cannot check");
        for (String[] options : List.of(
                new String[] { "deliveryPersistent", "#bean:persistent", "is a bean" },
                new String[] { "deliveryMode", "${header.mode}", "is not a value it can read" },
                new String[] { "disableReplyTo", "#reply", "is a bean" })) {
            VerifyRoute route = fromFile(send("jms:queue:orders", "deliveryPersistent", "false", options[0], options[1]));
            assertThat(text(route)).as(options[1]).contains("jms:queue:orders keeps a message once the send to it"
                                                            + " returns, which verify cannot check: " + options[0]
                                                            + "=" + options[1] + " " + options[2]);
        }
    }

    @Test
    void aTopicInTheFormWithSlashesStaysAnAssumption() {
        for (String uri : List.of("jms://topic:orders", "sjms://topic:orders", "jms:TOPIC:orders")) {
            assertThat(text(fromFile(send(uri)))).as(uri).contains("which verify cannot check: a message sent to a topic"
                                                                   + " is kept only for the subscribers");
        }
        assertThat(text(fromFile(send("jms://queue:orders")))).contains("a message is kept once the send returns");
    }

    @Test
    void aBeanThatCamelMayAutowireOrAnAsynchronousSendLeavesAKeptSendAnAssumption() {
        String bean = "the bean kcf (com.example.MyFactory) may be a KafkaClientFactory";
        VerifyRoute kafka = fromFile(send("kafka:orders", RemoteSend.AUTOWIRED, bean));
        assertThat(check(kafka).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(text(kafka)).contains("Assumed kafka:orders keeps a record once the send to it returns, which verify"
                                         + " cannot check: " + bean)
                .doesNotContain("(default)");
        // a bean only adds to what is not known: a send that the options lose, write twice, or both, still does, and
        // the Assumed line names the bean as well
        for (String[] options : List.of(
                new String[] { "0", "false", "FAILED", "OK" },
                new String[] { "all", "false", "OK", "FAILED" },
                new String[] { "1", "false", "FAILED", "FAILED" })) {
            VerifyRoute route = fromFile(send("kafka:orders", "requestRequiredAcks", options[0], "enableIdempotence",
                    options[1], RemoteSend.AUTOWIRED, bean));
            Result result = check(route);
            assertThat(result.verdict(Property.NO_LOSS)).as(options[0]).isEqualTo(Verdict.valueOf(options[2]));
            assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).as(options[0])
                    .isEqualTo(Verdict.valueOf(options[3]));
            assertThat(text(route)).as(options[0]).contains("; what else may happen, verify cannot check: " + bean)
                    .contains("Other settings");
        }
        VerifyRoute jms = fromFile(send("jms:queue:orders", RemoteSend.ASYNC_SEND, "beans.xml (useAsyncSend=true)",
                RemoteSend.AUTOWIRED, "the bean cf"));
        assertThat(text(jms)).contains("jms:queue:orders keeps a message once the send to it returns, which verify"
                                       + " cannot check: beans.xml (useAsyncSend=true) makes a connection factory send"
                                       + " asynchronously, so the send may return before the broker has the message;"
                                       + " the bean cf");
        assertThat(text(fromFile(send("sjms:queue:orders", RemoteSend.AUTOWIRED, "the bean cf"))))
                .contains("which verify cannot check: the bean cf");
        VerifyRoute lost = fromFile(send("jms:queue:orders", "deliveryPersistent", "false", RemoteSend.ASYNC_SEND, "x",
                RemoteSend.AUTOWIRED, "the bean cf"));
        assertThat(check(lost).verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(text(lost)).contains("; what else may happen, verify cannot check: x makes a connection factory send"
                                        + " asynchronously, so the send may return before the broker has the message;"
                                        + " the bean cf");
        // each reason alone keeps the loss too
        VerifyRoute autowired = fromFile(send("jms:queue:orders", "deliveryPersistent", "false", RemoteSend.AUTOWIRED,
                "the bean cf"));
        assertThat(check(autowired).verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(text(autowired)).contains("; what else may happen, verify cannot check: the bean cf");
        VerifyRoute async = fromFile(send("jms:queue:orders", "deliveryPersistent", "false", RemoteSend.ASYNC_SEND,
                "jms.xml (useAsyncSend=true)"));
        assertThat(check(async).verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(text(async)).contains("; what else may happen, verify cannot check: jms.xml (useAsyncSend=true) makes"
                                         + " a connection factory send asynchronously");
    }

    @Test
    void aLabelledSendStartsTheSentenceOfTheLoss() {
        VerifyRoute route = fromFile(send("kafka:orders", "requestRequiredAcks", "0", "enableIdempotence", "false")
                .label("the broker"));
        assertThat(text(route)).contains("The broker lost A after the send to it returned");
        // an idempotent remote system ignores the second write, so the other setting is of no use
        VerifyRoute idempotent = fromFile(send("kafka:orders", "enableIdempotence", "false").asIdempotent());
        assertThat(check(idempotent).guarantee()).isEqualTo("effectively once");
        assertThat(text(idempotent)).doesNotContain("Other settings");
    }

    @Test
    void theReductionKeepsTheVerdictsOfASendThatLosesOrWritesTwice() {
        VerifyRoute route = fromFile(send("kafka:orders", "requestRequiredAcks", "1", "enableIdempotence", "false"));
        Bounds bounds = Bounds.of(new VerifyMessage("f1", "A"), new VerifyMessage("f2", "B"));
        Program program = new Program(VerifyIntegration.of(route), bounds, Map.of());
        Search.Explored reduced = new Search(program, bounds, true).run();
        Search.Explored full = new Search(program, bounds, false).run();
        assertThat(reduced.runs().keySet()).isEqualTo(full.runs().keySet())
                .contains(Property.NO_LOSS, Property.NO_DUPLICATE_EFFECT);
    }
}
