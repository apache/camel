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
 * What happened in one step of a run, as the story tells it. A step of the search has one or more events; the story
 * turns each into a sentence.
 */
sealed interface Event {

    /**
     * The input reads a message: a file consumer reads a file.
     */
    record Read(VerifyMessage m) implements Event {
    }

    /**
     * A file consumer stores the name of a file in its idempotent repository.
     */
    record NameStored(VerifyMessage m, String repository) implements Event {
    }

    /**
     * A file consumer removes the name of a failed file from its idempotent repository.
     */
    record NameRemoved(VerifyMessage m, String repository) implements Event {
    }

    /**
     * The idempotent consumer with the id {@code step} stores a key.
     */
    record KeyStored(String key, VerifyMessage m, boolean eager, int step) implements Event {
    }

    /**
     * An idempotent consumer with {@code eager=false} finds the key not stored yet.
     */
    record KeyNotStored(String key) implements Event {
    }

    /**
     * The idempotent consumer with the id {@code step} finds the key stored already, by {@code storer}, and skips the
     * message or not.
     */
    record Duplicate(String key, VerifyMessage m, String storer, boolean skipped, int step) implements Event {
    }

    /**
     * An idempotent consumer removes the key of a failed exchange.
     */
    record KeyRemoved(String key) implements Event {
    }

    /**
     * A remote call happens, with a message or with the messages of a completed group.
     */
    record Done(RemoteSend step, VerifyMessage m) implements Event {
    }

    /**
     * A remote call returns, and the remote system then loses the message, as the options of the send allow.
     */
    record LostAfterReturn(RemoteSend step, VerifyMessage m) implements Event {
    }

    /**
     * A remote call returns, and the remote system writes the message twice, as the options of the send allow.
     */
    record WrittenTwice(RemoteSend step, VerifyMessage m) implements Event {
    }

    /**
     * A remote call fails.
     */
    record CallFailed(RemoteSend step, VerifyMessage m) implements Event {
    }

    /**
     * A file consumer moves the file to {@code to}, or deletes it when {@code to} is null.
     */
    record Moved(VerifyMessage m, String to) implements Event {
    }

    /**
     * A file consumer leaves the file in its inbox.
     */
    record Stays(VerifyMessage m, String note) implements Event {
    }

    /**
     * A split starts with the first of the records of a message.
     */
    record Split(VerifyMessage m, int parts) implements Event {
    }

    /**
     * A filter lets the message through, or skips its block.
     */
    record Filtered(VerifyMessage m, FilterModel filter, boolean passes) implements Event {
    }

    /**
     * An aggregator puts the message in its group.
     */
    record Aggregated(VerifyMessage m, AggregatorModel aggregator) implements Event {
    }

    /**
     * An aggregator completes its group (by size, predicate, interval, timeout or the stop), which goes through its
     * block as a new exchange.
     */
    record GroupCompleted(VerifyMessage group, AggregatorModel aggregator, String by) implements Event {
    }

    /**
     * An aggregator drops its group on its completion timeout, on purpose.
     */
    record GroupDiscarded(VerifyMessage group, AggregatorModel aggregator) implements Event {
    }

    /**
     * The thread of an aggregator takes the exchange of a completed group and runs its block.
     */
    record GroupTaken(VerifyMessage group, AggregatorModel aggregator) implements Event {
    }

    /**
     * The recover task of an aggregator sends again a group that it completed and has not confirmed.
     */
    record GroupRecovered(VerifyMessage group, AggregatorModel aggregator) implements Event {
    }

    /**
     * A seda producer puts the message in its queue, and waits for the reply or not.
     */
    record Queued(VerifyMessage m, SedaProducerModel producer, boolean waits) implements Event {
    }

    /**
     * A consumer thread of a seda route takes the message from its queue.
     */
    record Taken(VerifyMessage m, SedaConsumerModel consumer) implements Event {
    }

    /**
     * The sender that waits gets the reply of its request, or its failure.
     */
    record Replied(VerifyMessage m, String queue, boolean failed) implements Event {
    }

    /**
     * An exchange of an input that replies fails, and its client gets the failure.
     */
    record FailedBack(VerifyMessage m) implements Event {
    }

    /**
     * The wait of a sender for the reply runs out: the sender fails, and its request is removed from the queue when no
     * consumer has taken it yet. The wait is an outer one when the exchange that took its request waits in turn.
     */
    record TimedOut(VerifyMessage m, String queue, long timeout, boolean removed, boolean outer) implements Event {
    }

    /**
     * A seda producer cannot put the message in its queue, and the exchange fails.
     */
    record SendFailed(VerifyMessage m, SedaProducerModel producer, String why) implements Event {
    }

    /**
     * A seda producer drops the message on purpose.
     */
    record Discarded(VerifyMessage m, SedaProducerModel producer, String why) implements Event {
    }

    /**
     * A graceful stop empties a queue with purgeWhenStopping, on purpose.
     */
    record Purged(String queue, List<VerifyMessage> ms) implements Event {
    }

    /**
     * The JVM goes down: a crash, a graceful stop whose timeout runs out, or one that drained.
     *
     * @param kind     how it goes down
     * @param inFlight the exchanges in flight, which are lost
     * @param cleared  the repositories in memory that lost their keys
     * @param groups   the aggregation groups in memory that are gone, with their messages
     * @param queues   the requests of each seda queue that are gone, with their messages
     */
    record Down(Kind kind, List<InFlight> inFlight, List<String> cleared, List<Gone> groups, List<Gone> queues)
            implements
                Event {
        enum Kind {
            CRASH,
            TIMEOUT,
            EXIT
        }
    }

    /**
     * What is gone when the JVM goes down: an aggregation group, or the requests of a queue, with their messages.
     */
    record Gone(String where, List<VerifyMessage> ms) {
    }

    /**
     * An exchange in flight when the JVM goes down: what it carries, the remote call it is at (or null), whether an
     * idempotent consumer with {@code eager=false} has yet to store its key, and what becomes of what it carries, as a
     * sentence (its file stays in the inbox, for example).
     */
    record InFlight(VerifyMessage m, RemoteSend next, boolean keyPending, String fate) {
    }

    /**
     * A graceful stop starts: the consumers that do not defer their stop read nothing new.
     *
     * @param noun         what the input reads, such as "file"
     * @param notCompleted the aggregators whose group the stop does not complete, as their stop options are off
     */
    record Stop(String noun, List<AggregatorModel> notCompleted) implements Event {
    }

    /**
     * The graceful stop has waited for the exchanges in flight and the queues of the deferred consumers.
     */
    record WaitEnded() implements Event {
    }

    /**
     * The application starts again.
     */
    record Restart() implements Event {
    }
}
