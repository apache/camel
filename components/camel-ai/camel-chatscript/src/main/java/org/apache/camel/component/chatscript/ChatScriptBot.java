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
package org.apache.camel.component.chatscript;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ChatScriptBot {

    private static final transient Logger LOG = LoggerFactory.getLogger(ChatScriptBot.class);
    private static final int CONNECT_TIMEOUT_MILLIS = 30000;
    private static final int READ_TIMEOUT_MILLIS = 30000;
    String host;
    int port;
    String message;
    String botName;
    String userName;
    // the users whose conversation was started with the empty message, as the ChatScript protocol requires
    private final Set<String> startedUsers = ConcurrentHashMap.newKeySet();

    public ChatScriptBot(String iHost, int port, String iBotName, String iUserName) {
        this.host = iHost;
        this.port = port;
        this.botName = iBotName;
        this.userName = iUserName;
    }

    public String sendChat(String input) throws Exception {
        return sendChat(new ChatScriptMessage(this.userName, this.botName, input));
    }

    /**
     * Sends the message and returns the reply of the bot. The first message starts the conversation of its user with an
     * empty message, as the ChatScript protocol requires, and is then sent too; when the message has no text the reply
     * is the greeting of the bot.
     */
    public String sendChat(ChatScriptMessage input) throws Exception {
        if (!startedUsers.contains(userOf(input))) {
            String greeting = init(input);
            if (input.getBody() == null || input.getBody().isEmpty()) {
                // the empty message that started the conversation was the message itself
                return greeting;
            }
        }
        return doMessage(input.toCSFormat());
    }

    private String doMessage(ChatScriptMessage msg) throws Exception {
        return doMessage(msg.toCSFormat());
    }

    private String doMessage(String msg) throws Exception {
        String resp = "";

        try (Socket echoSocket = new Socket()) {
            echoSocket.connect(new InetSocketAddress(this.host, this.port), CONNECT_TIMEOUT_MILLIS);
            echoSocket.setSoTimeout(READ_TIMEOUT_MILLIS);
            OutputStream out = echoSocket.getOutputStream();
            out.write((msg + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            // the server sends the reply and closes the connection, and the reply can have several lines
            InputStream in = echoSocket.getInputStream();
            resp = trimReply(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new Exception("Unable to send message to ChatScript Server. Reason:" + e.getMessage(), e);
        }

        return resp;
    }

    private static String trimReply(String reply) {
        // remove the line break and the null characters at the end of the reply
        int end = reply.length();
        while (end > 0) {
            char c = reply.charAt(end - 1);
            if (c == '\n' || c == '\r' || c == 0) {
                end--;
            } else {
                break;
            }
        }
        return reply.substring(0, end);
    }

    private static String userOf(ChatScriptMessage input) {
        return input.getUserName() != null ? input.getUserName() : "";
    }

    /**
     * Starts the conversation of the user of the message by sending an empty message, and returns the greeting of the
     * bot. The text of the message is not sent.
     */
    public String init(ChatScriptMessage input) throws Exception {
        ChatScriptMessage g = new ChatScriptMessage(input.getUserName(), this.botName, "");
        String response = doMessage(g);
        LOG.info("Conversation started between the bot {} and {}", this.botName, input.getUserName());
        startedUsers.add(userOf(input));
        return response;
    }

    public String getBotType() {
        return "ChatSCript";
    }

    /**
     * Resets the conversation of the user of this bot (the chatUserName option of the endpoint).
     */
    public void reset() {
        reset(this.userName);
    }

    /**
     * Resets the conversation of the given user with the ChatScript :reset command, so the next message starts a new
     * conversation.
     */
    public void reset(String user) {
        try {
            doMessage(new ChatScriptMessage(user, this.botName, ":reset").toCSFormat());
            startedUsers.remove(user != null ? user : "");
        } catch (Exception e) {
            LOG.warn("Failed to reset the ChatScript conversation: {}", e.getMessage(), e);
        }
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int iPort) {
        this.port = iPort;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String iMessage) {
        this.message = iMessage;
    }

    public String getBotName() {
        return botName;
    }

    public void setBotName(String iBotName) {
        this.botName = iBotName;
    }

    public String getUserName() {
        return userName;
    }

    public void setUserName(String iUserName) {
        this.userName = iUserName;
    }

    /**
     * Whether the conversation of the user of this bot (the chatUserName option of the endpoint) was started.
     */
    public boolean isInitialized() {
        return startedUsers.contains(this.userName != null ? this.userName : "");
    }

    /**
     * Marks the conversation of the user of this bot (the chatUserName option of the endpoint) as started or not.
     */
    public void setInitialized(boolean initialized) {
        String user = this.userName != null ? this.userName : "";
        if (initialized) {
            startedUsers.add(user);
        } else {
            startedUsers.remove(user);
        }
    }

}
