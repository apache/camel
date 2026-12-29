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

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.MultipleConsumersSupport;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Receive the messages of a Discord channel and post messages to it.
 */
@UriEndpoint(firstVersion = "4.25.0", scheme = "discord", title = "Discord", syntax = "discord:channelId",
             category = { Category.CHAT }, headersClass = DiscordConstants.class)
public class DiscordEndpoint extends DefaultEndpoint implements MultipleConsumersSupport {

    @UriParam
    private final DiscordConfiguration configuration;

    public DiscordEndpoint(String uri, DiscordComponent component, DiscordConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new DiscordProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        DiscordConsumer consumer = new DiscordConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    // each consumer gets its own copy of a message
    @Override
    public boolean isMultipleConsumersSupported() {
        return true;
    }

    @Override
    public DiscordComponent getComponent() {
        return (DiscordComponent) super.getComponent();
    }

    public DiscordConfiguration getConfiguration() {
        return configuration;
    }
}
