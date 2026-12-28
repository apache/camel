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

/**
 * What the close codes of the Discord gateway mean for the session.
 */
public final class GatewayCloseCodes {

    /**
     * What to do after a close.
     */
    public enum Action {
        /** Connect again and resume the session. */
        RESUME,
        /** Connect again with a new session. */
        IDENTIFY,
        /** Give up: connecting again cannot help. */
        FATAL
    }

    private GatewayCloseCodes() {
    }

    /**
     * @param code the close code, or -1 when there was no close frame
     */
    public static Action actionFor(int code) {
        return switch (code) {
            case 4004, 4010, 4011, 4012, 4013, 4014 -> Action.FATAL;
            // not 1000 and 1001: they end the session only when the client closes with them
            case 4003, 4007, 4009 -> Action.IDENTIFY;
            default -> Action.RESUME;
        };
    }

    /**
     * @param code the close code, or -1 when there was no close frame
     */
    public static String describe(int code) {
        return switch (code) {
            case -1 -> "The connection to the Discord gateway was lost";
            case 4004 -> "Discord rejected the bot token";
            case 4010 -> "Discord rejected the shard of the gateway session";
            case 4011 -> "The bot is in too many servers for a gateway session without shards";
            case 4012 -> "Discord no longer supports this version of the gateway";
            case 4013 -> "Discord rejected the intents of the gateway session";
            case 4014 -> "Message Content intent is not enabled for this bot in the developer portal";
            default -> "The Discord gateway closed the connection with code " + code;
        };
    }
}
