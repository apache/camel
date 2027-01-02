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

import java.net.URI;
import java.util.Locale;

import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Builds and reads the frames of the Discord gateway. When reading, a value of an unexpected type counts as missing.
 */
final class GatewayFrames {

    static final int DISPATCH = 0;
    static final int HEARTBEAT = 1;
    static final int IDENTIFY = 2;
    static final int RESUME = 6;
    static final int RECONNECT = 7;
    static final int INVALID_SESSION = 9;
    static final int HELLO = 10;
    static final int HEARTBEAT_ACK = 11;

    private static final String QUERY = "/?v=10&encoding=json";
    private static final int GUILD_MESSAGES = 1 << 9;
    private static final int MESSAGE_CONTENT = 1 << 15;

    private GatewayFrames() {
    }

    /**
     * @param url the gateway URL, without the query that chooses the version and the format of the frames
     */
    static URI uri(String url) {
        return URI.create((url.endsWith("/") ? url.substring(0, url.length() - 1) : url) + QUERY);
    }

    static int intents(boolean messageContent) {
        return messageContent ? GUILD_MESSAGES | MESSAGE_CONTENT : GUILD_MESSAGES;
    }

    static String identify(String token, int intents) {
        JsonObject properties = new JsonObject();
        properties.put("os", System.getProperty("os.name").toLowerCase(Locale.ROOT));
        properties.put("browser", "camel");
        properties.put("device", "camel");
        JsonObject data = new JsonObject();
        data.put("token", token);
        data.put("intents", intents);
        data.put("properties", properties);
        return frame(IDENTIFY, data);
    }

    static String resume(String token, String sessionId, Long sequence) {
        JsonObject data = new JsonObject();
        data.put("token", token);
        data.put("session_id", sessionId);
        data.put("seq", sequence);
        return frame(RESUME, data);
    }

    /**
     * @param sequence the last sequence number that was received, or null
     */
    static String heartbeat(Long sequence) {
        return frame(HEARTBEAT, sequence);
    }

    private static String frame(int op, Object data) {
        JsonObject frame = new JsonObject();
        frame.put("op", op);
        frame.put("d", data);
        return frame.toJson();
    }

    /**
     * @return the frame, or null when the text is not a JSON object
     */
    static JsonObject parse(String text) {
        try {
            return Jsoner.deserialize(text) instanceof JsonObject object ? object : null;
        } catch (DeserializationException e) {
            return null;
        }
    }

    /**
     * @return the op code, or -1 when there is none
     */
    static int op(JsonObject frame) {
        return frame.get("op") instanceof Number number ? number.intValue() : -1;
    }

    /**
     * @return the object, or an empty one when it is missing
     */
    static JsonObject object(JsonObject parent, String key) {
        return parent.get(key) instanceof JsonObject object ? object : new JsonObject();
    }

    /**
     * @return the text, or null when it is missing
     */
    static String string(JsonObject parent, String key) {
        return parent.get(key) instanceof String text ? text : null;
    }

    /**
     * @return the number, or 0 when it is missing or negative
     */
    static long positive(JsonObject parent, String key) {
        return parent.get(key) instanceof Number number ? Math.max(0, number.longValue()) : 0;
    }
}
