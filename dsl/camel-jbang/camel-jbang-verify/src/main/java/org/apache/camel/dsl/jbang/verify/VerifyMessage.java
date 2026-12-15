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
 * A message of the bounds: a file, or another message the input reads, with its name and its body. The name is the
 * identity of the message; the body is what an idempotent consumer with the key {@code ${body}} compares. A
 * {@link SplitModel} splits it into its records, which are messages of their own: record 1 of {@code f1} is
 * {@code f1#1}, with the body {@code A#1}.
 *
 * @param name  the name of the message, such as {@code f1}
 * @param body  the body of the message, such as {@code A}
 * @param parts the records a split makes of it, at least 1
 */
public record VerifyMessage(String name, String body, int parts) {

    public VerifyMessage {
        if (parts < 1) {
            throw new IllegalArgumentException("A message has at least 1 record, got: " + parts);
        }
    }

    public VerifyMessage(String name, String body) {
        this(name, body, 1);
    }

    /**
     * This message, with the records a split makes of it.
     */
    public VerifyMessage withParts(int parts) {
        return new VerifyMessage(name, body, parts);
    }

    /**
     * Record {@code index} of this message, from 1.
     */
    VerifyMessage part(int index) {
        return new VerifyMessage(name + "#" + index, body + "#" + index);
    }
}
