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

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.component.discord.connection.DiscordConnection.Registration;

/**
 * Shares one {@link DiscordConnection} between all listeners with the same token and settings: the first one starts it,
 * the last one closes it.
 */
public final class DiscordConnectionRegistry {

    private final Function<Key, DiscordConnection> factory;
    private final Duration startTimeout;
    // the lock for itself and for the listeners of its connections, never held while something waits or is called
    private final Map<Key, DiscordConnection> connections = new HashMap<>();

    /** What listeners must have in common to share a connection. */
    public record Key(String token, boolean messageContent, String restBaseUrl, String gatewayUrl) {

        @Override
        public String toString() {
            // without the token
            return "Key[messageContent=" + messageContent + ", restBaseUrl=" + restBaseUrl + ", gatewayUrl=" + gatewayUrl
                   + "]";
        }
    }

    /**
     * @param factory      creates a connection without starting it, which must be quick and use no resources
     * @param startTimeout how long an acquire waits for the connection to be ready
     */
    public DiscordConnectionRegistry(Function<Key, DiscordConnection> factory, Duration startTimeout) {
        this.factory = factory;
        this.startTimeout = startTimeout;
    }

    /**
     * Adds a listener to the connection for the key, which is started when there is none, and waits until the
     * connection is ready. When this fails, the listener is not registered.
     *
     * @throws DiscordException if the connection fails or is not ready in time, or the thread is interrupted
     */
    public DiscordConnection acquire(Key key, DiscordMessageListener listener) {
        DiscordConnection connection;
        Registration registration;
        boolean created = false;
        synchronized (connections) {
            connection = connections.get(key);
            if (connection == null) {
                connection = factory.apply(key);
                connections.put(key, connection);
                created = true;
            }
            registration = connection.register(listener);
        }
        boolean acquired = false;
        try {
            if (created) {
                DiscordConnection started = connection;
                started.start(() -> remove(started));
            }
            connection.awaitReady(registration, startTimeout);
            acquired = true;
            return connection;
        } finally {
            if (!acquired) {
                // only this registration: the listener can have another one that works
                release(connection, candidate -> candidate == registration);
            }
        }
    }

    /**
     * Removes a listener from a connection, which is closed when it was the last one. Has no effect when the listener
     * is not registered there. A callback that is already under way can still reach the listener shortly after this
     * returns.
     */
    public void release(DiscordConnection connection, DiscordMessageListener listener) {
        release(connection, registration -> registration.listener() == listener);
    }

    private void release(DiscordConnection connection, Predicate<Registration> match) {
        boolean last;
        synchronized (connections) {
            last = connection.unregister(match);
            if (last) {
                connections.values().remove(connection);
            }
        }
        if (last) {
            connection.close();
        }
    }

    /** Closes every connection. The registry can be used again afterwards. */
    public void closeAll() {
        List<DiscordConnection> left;
        synchronized (connections) {
            left = List.copyOf(connections.values());
            connections.clear();
        }
        left.forEach(DiscordConnection::close);
    }

    // a connection that has failed: the next acquire starts a new one
    private void remove(DiscordConnection connection) {
        synchronized (connections) {
            connections.values().remove(connection);
        }
    }
}
