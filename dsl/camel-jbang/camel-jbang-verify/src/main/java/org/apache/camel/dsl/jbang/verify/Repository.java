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

/**
 * An idempotent repository, by its name. Two steps that name the same repository share its keys. A repository that is
 * not persistent is in the memory of the JVM, and a crash empties it.
 * <p>
 * The keys are plain strings: a file consumer stores the directory and the name of the file ({@code in/f1}), standing
 * in for the absolute path Camel uses, and an idempotent consumer the value of its expression. Two steps that name the
 * same repository share it, but a key by {@code ${header.CamelFileName}} (the relative name) does not match the key of
 * the file consumer.
 *
 * @param name       the name of the repository, such as the name of its bean
 * @param persistent whether the repository survives a crash (file, JDBC, JPA, Kafka) or not (memory); true when it may
 *                   be either
 * @param assumption why it is taken as persistent or in memory, when that is not known from the route files (printed on
 *                   the Assumed line), or null when it is known
 * @param either     whether the route files leave open which of the two it is (a class the model does not know, or one
 *                   whose answer depends on its configuration): {@link Verifier} then checks both answers, and each
 *                   verdict is the worse of the two
 * @param recovers   for an aggregation repository, whether its class is a {@code RecoverableAggregationRepository}, so
 *                   that its recover task sends again a completed group it has not confirmed; true unless its class is
 *                   known not to be one
 */
public record Repository(String name, boolean persistent, String assumption, boolean either, boolean recovers) {

    public Repository(String name, boolean persistent, String assumption) {
        this(name, persistent, assumption, false, true);
    }

    public Repository(String name, boolean persistent, String assumption, boolean either) {
        this(name, persistent, assumption, either, true);
    }

    public static Repository persistent(String name) {
        return new Repository(name, true, null);
    }

    public static Repository memory(String name) {
        return new Repository(name, false, null);
    }

    /**
     * A repository that may be persistent or in memory, for the reason given: both answers are checked.
     */
    public static Repository either(String name, String why) {
        return new Repository(name, true, why, true);
    }

    /**
     * This repository, with the reason why it is taken as persistent or in memory.
     */
    public Repository assumed(String why) {
        return new Repository(name, persistent, why, either, recovers);
    }

    /**
     * This aggregation repository, of a class that is not a {@code RecoverableAggregationRepository}: when it is
     * persistent, its groups survive a crash, but no recover task sends a completed group again.
     */
    public Repository withoutRecovery() {
        return new Repository(name, persistent, assumption, either, false);
    }

    String describe() {
        String kind
                = either ? " is persistent or in memory, both are checked" : persistent ? " is persistent" : " is in memory";
        return name + kind + (assumption != null ? " (" + assumption + ")" : "");
    }
}
