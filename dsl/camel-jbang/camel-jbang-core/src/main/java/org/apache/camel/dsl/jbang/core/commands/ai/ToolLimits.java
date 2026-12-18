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
 * The one rule for the {@code limit} argument of the tools: nothing or a value below 1 gives the default, a number is
 * taken as it is, and anything else is an error (it is not silently ignored).
 */
public final class ToolLimits {

    private ToolLimits() {
    }

    /**
     * @param  name                   the argument, for the error
     * @param  raw                    the argument, or null
     * @param  dflt                   the limit when there is none
     * @return                        the limit, always above 0 when the default is
     * @throws ToolExecutionException when the argument is not a whole number
     */
    public static int limit(String name, String raw, int dflt) {
        if (raw == null || raw.isBlank()) {
            return dflt;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return value <= 0 ? dflt : value;
        } catch (NumberFormatException e) {
            throw new ToolExecutionException(name + " must be a whole number, got: " + raw);
        }
    }
}
