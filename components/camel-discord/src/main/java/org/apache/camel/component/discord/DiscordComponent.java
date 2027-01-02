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

import java.time.Duration;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.component.discord.client.DiscordIds;
import org.apache.camel.component.discord.connection.DiscordConnection;
import org.apache.camel.component.discord.connection.DiscordConnectionRegistry;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

@Component("discord")
public class DiscordComponent extends DefaultComponent {

    private static final Duration START_TIMEOUT = Duration.ofSeconds(30);

    private final DiscordConnectionRegistry connectionRegistry
            = new DiscordConnectionRegistry(key -> DiscordConnection.create(key, getCamelContext()), START_TIMEOUT);

    @Metadata(description = "The configuration that the endpoints of this component start from. Each endpoint gets a copy of"
                            + " it, and the options of the endpoint replace its values.")
    private DiscordConfiguration configuration = new DiscordConfiguration();

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        DiscordConfiguration configuration = this.configuration.copy();
        configuration.setChannelId(DiscordIds.requireId(remaining, "channelId"));
        DiscordEndpoint endpoint = new DiscordEndpoint(uri, this, configuration);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        connectionRegistry.closeAll();
    }

    /**
     * The gateway sessions that the consumers of this component share.
     */
    public DiscordConnectionRegistry getConnectionRegistry() {
        return connectionRegistry;
    }

    public DiscordConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration that the endpoints of this component start from. Each endpoint gets a copy of it, and the
     * options of the endpoint replace its values.
     */
    public void setConfiguration(DiscordConfiguration configuration) {
        this.configuration = configuration;
    }

    @Metadata(label = "security", security = "secret", description = "The token of the Discord bot, without the 'Bot ' prefix.")
    public String getToken() {
        return configuration.getToken();
    }

    /**
     * The token of the Discord bot, without the 'Bot ' prefix.
     */
    public void setToken(String token) {
        configuration.setToken(token);
    }
}
