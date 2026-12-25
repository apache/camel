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

import java.net.URI;
import java.net.URISyntaxException;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.chatscript.utils.ChatScriptConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;

import static org.apache.camel.component.chatscript.utils.ChatScriptConstants.DEFAULT_PORT;
import static org.apache.camel.component.chatscript.utils.ChatScriptConstants.DEFAULT_TIMEOUT_MILLIS;

/**
 * Send a message to a bot on a ChatScript server and receive the reply of the bot.
 */
@UriEndpoint(firstVersion = "3.0.0", scheme = "chatscript", title = "ChatScript", syntax = "chatscript:host:port/botName",
             producerOnly = true, category = { Category.AI, Category.CHAT })
@BodyTypes(producerIn = @BodyType(value = { Carrier.POJO, Carrier.TEXT },
                                  description = "A ChatScriptMessage, or its JSON as text with the username and the message"
                                                + " fields. Bytes, a stream, a Map or plain text fail; the bot name always"
                                                + " comes from the endpoint"),
           producerOut = @BodyType(value = Carrier.POJO, javaType = "org.apache.camel.component.chatscript.ChatScriptMessage",
                                   description = "The ChatScriptMessage that was sent, with the answer of the bot in its reply"
                                                 + " (the response field in JSON)"))
public class ChatScriptEndpoint extends DefaultEndpoint {

    private ChatScriptBot bot;

    @UriPath(description = "The hostname or IP address of the ChatScript server.")
    @Metadata(required = true)
    private String host;
    @UriPath(description = "The TCP port of the ChatScript server. The component opens a new connection for every message"
                           + " and waits up to connectTimeout to connect and up to readTimeout for the reply.",
             defaultValue = "" + DEFAULT_PORT)
    private int port;
    @UriPath(description = "The name of the bot to talk to. It is sent as the bot name of every message, in place of the"
                           + " botname of the message body.")
    @Metadata(required = true)
    private String botName;
    @UriParam(description = "The user name of the conversation for a message that has no username of its own. When neither"
                            + " is set, the message is sent with an empty user name.")
    private String chatUserName;
    @UriParam(description = "Whether to reset the conversation of the user of the message with the ChatScript :reset"
                            + " command before every message, so each message starts a new conversation with the bot.",
              defaultValue = "false")
    private boolean resetChat;
    @UriParam(label = "producer",
              description = "How long to wait for the connection to the ChatScript server, in milliseconds or as a duration"
                            + " such as 5s. It must be greater than zero.",
              defaultValue = "30000", javaType = "java.time.Duration")
    private long connectTimeout = DEFAULT_TIMEOUT_MILLIS;
    @UriParam(label = "producer",
              description = "How long to wait for the reply of the ChatScript server, in milliseconds or as a duration such"
                            + " as 5s. It must be greater than zero.",
              defaultValue = "30000", javaType = "java.time.Duration")
    private long readTimeout = DEFAULT_TIMEOUT_MILLIS;

    public ChatScriptEndpoint() {
    }

    public ChatScriptEndpoint(String uri, String remaining,
                              ChatScriptComponent component) throws URISyntaxException {
        super(uri, component);

        URI remainingUri = new URI("tcp://" + remaining);
        port = remainingUri.getPort() == -1 ? DEFAULT_PORT : remainingUri.getPort();
        if (ObjectHelper.isEmpty(remainingUri.getPath())) {
            throw new IllegalArgumentException(ChatScriptConstants.URI_ERROR);
        }
        host = remainingUri.getHost();
        if (ObjectHelper.isEmpty(host)) {
            throw new IllegalArgumentException(ChatScriptConstants.URI_ERROR);
        }
        // the path is the bot name after the leading slash, so a path of only "/" has no bot name
        botName = remainingUri.getPath().substring(1);
        if (ObjectHelper.isEmpty(botName)) {
            throw new IllegalArgumentException(ChatScriptConstants.URI_ERROR);
        }
    }

    public boolean isResetChat() {
        return resetChat;
    }

    /**
     * Whether to reset the conversation of the user of the message with the ChatScript :reset command before every
     * message, so each message starts a new conversation with the bot.
     */
    public void setResetChat(boolean resetChat) {
        this.resetChat = resetChat;
    }

    public String getChatUserName() {
        return chatUserName;
    }

    /**
     * The user name of the conversation for a message that has no username of its own. When neither is set, the message
     * is sent with an empty user name.
     */
    public void setChatUserName(String chatusername) {
        this.chatUserName = chatusername;
    }

    public long getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * How long to wait for the connection to the ChatScript server, in milliseconds or as a duration such as 5s. It
     * must be greater than zero.
     */
    public void setConnectTimeout(long connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public long getReadTimeout() {
        return readTimeout;
    }

    /**
     * How long to wait for the reply of the ChatScript server, in milliseconds or as a duration such as 5s. It must be
     * greater than zero.
     */
    public void setReadTimeout(long readTimeout) {
        this.readTimeout = readTimeout;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        checkTimeout("connectTimeout", connectTimeout);
        checkTimeout("readTimeout", readTimeout);
    }

    private static void checkTimeout(String name, long value) {
        if (value <= 0 || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "The " + name + " option must be greater than zero and at most " + Integer.MAX_VALUE
                                               + " milliseconds, was: " + value);
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        return new ChatScriptProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Chatscript consumer not supported");
    }

    public String getHost() {
        return host;
    }

    /**
     * The hostname or IP address of the ChatScript server.
     */
    public void setHost(String hostName) {
        this.host = hostName;
    }

    public int getPort() {
        return port;
    }

    /**
     * The TCP port of the ChatScript server. The component opens a new connection for every message and waits up to
     * connectTimeout to connect and up to readTimeout for the reply.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public String getBotName() {
        return botName;
    }

    /**
     * The name of the bot to talk to. It is sent as the bot name of every message, in place of the botname of the
     * message body.
     */
    public void setBotName(String botname) {
        this.botName = botname;
    }

    public static int getDefaultPort() {
        return DEFAULT_PORT;
    }

    public ChatScriptBot getBot() {
        if (bot == null) {
            // Created lazily so the chatUserName option (bound after the constructor) is honoured as the
            // conversation user name instead of the previous hardcoded empty string.
            bot = new ChatScriptBot(
                    getHost(), getPort(), getBotName(),
                    ObjectHelper.isNotEmpty(chatUserName) ? chatUserName : "");
            bot.setConnectTimeout((int) connectTimeout);
            bot.setReadTimeout((int) readTimeout);
        }
        return bot;
    }

    public void setBot(ChatScriptBot thisBot) {
        this.bot = thisBot;
    }
}
