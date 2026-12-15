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
package org.apache.camel.component.microsoft.teams;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ScheduledPollEndpoint;

/**
 * Receive the new messages of a Microsoft Teams channel and post messages to it.
 */
@UriEndpoint(firstVersion = "4.25.0", scheme = "microsoft-teams", title = "Microsoft Teams",
             syntax = "microsoft-teams:teamId/channelId", category = { Category.CHAT },
             headersClass = MicrosoftTeamsConstants.class)
public class MicrosoftTeamsEndpoint extends ScheduledPollEndpoint {

    public static final long DEFAULT_CONSUMER_DELAY = 60_000L;

    @UriParam
    private final MicrosoftTeamsConfiguration configuration;

    @UriParam(defaultValue = "" + DEFAULT_CONSUMER_DELAY, javaType = "java.time.Duration",
              label = "consumer,scheduler", description = "Milliseconds before the next poll.")
    private long delay = DEFAULT_CONSUMER_DELAY;

    public MicrosoftTeamsEndpoint(String uri, MicrosoftTeamsComponent component, MicrosoftTeamsConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
        // the default delay of ScheduledPollConsumer is too short for polling Microsoft Graph
        setDelay(DEFAULT_CONSUMER_DELAY);
    }

    @Override
    public Producer createProducer() throws Exception {
        return new MicrosoftTeamsProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        MicrosoftTeamsConsumer consumer = new MicrosoftTeamsConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    public MicrosoftTeamsConfiguration getConfiguration() {
        return configuration;
    }

    public long getDelay() {
        return delay;
    }

    /**
     * Milliseconds before the next poll.
     */
    @Override
    public void setDelay(long delay) {
        super.setDelay(delay);
        this.delay = delay;
    }
}
