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
package org.apache.camel.component.discord;

import java.util.Map;

import org.apache.camel.component.discord.connection.DiscordConnection;
import org.apache.camel.health.HealthCheckResultBuilder;
import org.apache.camel.impl.health.AbstractHealthCheck;

/**
 * Discord consumer readiness health-check: whether the gateway session is up.
 */
public class DiscordConsumerHealthCheck extends AbstractHealthCheck {

    private final DiscordConsumer consumer;
    private final String routeId;

    public DiscordConsumerHealthCheck(DiscordConsumer consumer, String routeId) {
        super("camel", "consumer:discord-" + routeId);
        this.consumer = consumer;
        this.routeId = routeId;
    }

    @Override
    protected void doCall(HealthCheckResultBuilder builder, Map<String, Object> options) {
        Throwable fatalError = consumer.getFatalError();
        DiscordConnection connection = consumer.getConnection();
        if (fatalError == null && connection != null && connection.isReady()) {
            builder.up();
            return;
        }
        builder.down();
        builder.detail("channel.id", consumer.channelId());
        if (routeId != null) {
            builder.detail("route.id", routeId);
        }
        if (fatalError != null) {
            builder.message("The consumer stopped after a fatal error. Restart the route to start it again.");
            builder.error(fatalError);
            return;
        }
        DiscordException failure = connection != null ? connection.failure() : null;
        if (failure != null) {
            builder.message(failure.getMessage());
            builder.error(failure);
            return;
        }
        String reason = connection != null ? connection.lastDisconnectReason() : null;
        builder.message("Not connected to the Discord gateway" + (reason != null ? ". Last problem: " + reason : ""));
    }
}
