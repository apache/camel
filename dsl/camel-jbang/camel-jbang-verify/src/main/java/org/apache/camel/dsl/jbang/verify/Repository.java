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
 * @param persistent whether the repository survives a crash (file, JDBC, JPA, Kafka) or not (memory)
 * @param assumption why it is taken as persistent or in memory, when that is not known from the route files (printed on
 *                   the Assumed line), or null when it is known
 */
public record Repository(String name, boolean persistent, String assumption) {

    public static Repository persistent(String name) {
        return new Repository(name, true, null);
    }

    public static Repository memory(String name) {
        return new Repository(name, false, null);
    }

    /**
     * This repository, with the reason why it is taken as persistent or in memory.
     */
    public Repository assumed(String why) {
        return new Repository(name, persistent, why);
    }

    String describe() {
        String kind = persistent ? " is persistent" : " is in memory";
        return name + kind + (assumption != null ? " (" + assumption + ")" : "");
    }
}
