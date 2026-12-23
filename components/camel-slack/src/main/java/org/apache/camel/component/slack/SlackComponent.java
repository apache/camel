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
package org.apache.camel.component.slack;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HealthCheckComponent;

@Component("slack")
public class SlackComponent extends HealthCheckComponent {

    @Metadata(label = "producer,security", secret = true,
              description = "The URL of a Slack incoming webhook that the producers post the message to as JSON. It"
                            + " starts with https://hooks.slack.com/services/. Endpoints use it unless they set their own"
                            + " webhookUrl, and only when no token is set.")
    private String webhookUrl;

    @Metadata(label = "common,security", secret = true,
              description = "The OAuth token of a Slack app, a bot token (xoxb-) or a user token (xoxp-), that endpoints"
                            + " use unless they set their own token. The producer needs the chat:write scope, the consumer"
                            + " the history and read scopes of its conversationType, such as channels:history and"
                            + " channels:read.")
    private String token;

    public SlackComponent() {
        this(null);
    }

    public SlackComponent(CamelContext context) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String channelName, Map<String, Object> parameters) throws Exception {
        Endpoint endpoint = new SlackEndpoint(uri, channelName, this);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    public String getWebhookUrl() {
        return webhookUrl;
    }

    /**
     * The URL of a Slack incoming webhook that the producers post the message to as JSON. It starts with
     * https://hooks.slack.com/services/. Endpoints use it unless they set their own webhookUrl, and only when no token
     * is set.
     */
    public void setWebhookUrl(String webhookUrl) {
        this.webhookUrl = webhookUrl;
    }

    public String getToken() {
        return token;
    }

    /**
     * The OAuth token of a Slack app, a bot token (xoxb-) or a user token (xoxp-), that endpoints use unless they set
     * their own token. The producer needs the chat:write scope, the consumer the history and read scopes of its
     * conversationType, such as channels:history and channels:read.
     */
    public void setToken(String token) {
        this.token = token;
    }
}
