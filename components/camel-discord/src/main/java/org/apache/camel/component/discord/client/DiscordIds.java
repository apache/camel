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
package org.apache.camel.component.discord.client;

import java.util.regex.Pattern;

/**
 * Checks the IDs (snowflakes) of Discord, which are unsigned 64-bit numbers.
 */
public final class DiscordIds {

    private static final Pattern SNOWFLAKE = Pattern.compile("\\d{1,20}");

    private DiscordIds() {
    }

    /**
     * @param  value                    the ID to check
     * @param  what                     the name of the ID, used in the error message
     * @return                          the value
     * @throws IllegalArgumentException if the value is not a numeric ID
     */
    public static String requireId(String value, String what) {
        if (value == null || !SNOWFLAKE.matcher(value).matches()) {
            throw new IllegalArgumentException("The " + what + " must be a numeric Discord ID of 1 to 20 digits");
        }
        return value;
    }
}
