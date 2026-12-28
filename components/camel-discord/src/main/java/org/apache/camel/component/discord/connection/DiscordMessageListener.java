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
package org.apache.camel.component.discord.connection;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.util.json.JsonObject;

/**
 * Receives the messages of one channel from a {@link DiscordConnection}. The methods are called on the thread of the
 * gateway session and must not block. As soon as the session is ready they can be called, which can be shortly before
 * {@link DiscordConnectionRegistry#acquire} returns. A call that is already under way can still arrive shortly after
 * {@link DiscordConnectionRegistry#release} returns.
 */
public interface DiscordMessageListener {

    /** The channel to receive the messages of. */
    String channelId();

    /** A message was posted to the channel. The own user ID is the one of the bot. */
    void onMessage(JsonObject message, String ownUserId);

    /**
     * The session has ended and does not come back. Called at most once, and never for a failure that
     * {@link DiscordConnectionRegistry#acquire} throws.
     */
    void onFatal(DiscordException cause);
}
