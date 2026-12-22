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
package org.apache.camel.dsl.jbang.core.commands.ai;

/**
 * Unchecked exception thrown when a tool execution fails.
 */
public class ToolExecutionException extends RuntimeException {

    private final boolean sameEachTime;

    public ToolExecutionException(String message) {
        this(message, false);
    }

    public ToolExecutionException(String message, Throwable cause) {
        super(message, cause);
        this.sameEachTime = false;
    }

    /**
     * @param message      the error
     * @param sameEachTime whether the same call fails the same way each time, see {@link #isSameEachTime()}
     */
    public ToolExecutionException(String message, boolean sameEachTime) {
        super(message);
        this.sameEachTime = sameEachTime;
    }

    /**
     * Whether the failure is the answer of the tool to its arguments, so the same call fails the same way each time, as
     * an expression that does not evaluate on the message does: such a failure counts against the repeat budget of a
     * deterministic tool ({@link RepeatedToolCalls#recordFailedAnswer}). A failure of the environment, such as an
     * integration that does not answer in time, is not.
     */
    public boolean isSameEachTime() {
        return sameEachTime;
    }
}
