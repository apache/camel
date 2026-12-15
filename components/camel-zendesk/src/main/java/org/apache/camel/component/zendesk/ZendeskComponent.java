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
package org.apache.camel.component.zendesk;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.component.zendesk.internal.ZendeskApiCollection;
import org.apache.camel.component.zendesk.internal.ZendeskApiMethod;
import org.apache.camel.component.zendesk.internal.ZendeskApiName;
import org.apache.camel.component.zendesk.internal.ZendeskHelper;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.component.AbstractApiComponent;
import org.apache.camel.util.IOHelper;
import org.zendesk.client.v2.Zendesk;

@Component("zendesk")
public class ZendeskComponent extends AbstractApiComponent<ZendeskApiName, ZendeskConfiguration, ZendeskApiCollection> {

    @Metadata(description = "The URL of the Zendesk account, such as https://yourcompany.zendesk.com. The client adds /api/v2 to it.")
    private String serverUrl;
    @Metadata(label = "security", security = "secret",
              description = "The email address of the Zendesk user, sent with password or token in basic authentication. Not used with oauthToken.")
    private String username;
    @Metadata(label = "security", security = "secret",
              description = "The OAuth access token, sent as a bearer token without username. Not used when password is set; takes precedence over token.")
    private String oauthToken;
    @Metadata(label = "security", security = "secret",
              description = "The Zendesk API token, sent with username as username/token in basic authentication. Not used when password or oauthToken is set.")
    private String token;
    @Metadata(label = "security", security = "secret",
              description = "The password of the Zendesk user, sent with username in basic authentication. Takes precedence over oauthToken and token.")
    private String password;
    @Metadata(label = "advanced",
              description = "A Zendesk client to share. An endpoint uses it only when its connection settings"
                            + " (serverUrl, username, password, token, oauthToken) are equal to those of the"
                            + " component configuration; otherwise the endpoint creates its own client.")
    private Zendesk zendesk;

    public ZendeskComponent() {
        super(ZendeskApiName.class, ZendeskApiCollection.getCollection());
    }

    public ZendeskComponent(CamelContext context) {
        super(context, ZendeskApiName.class, ZendeskApiCollection.getCollection());
    }

    @Override
    protected ZendeskApiName getApiName(String apiNameStr) {
        // zendesk has a single API (DEFAULT) with an empty name, so zendesk:methodName has no API name in the path
        if (apiNameStr == null || apiNameStr.isEmpty()) {
            return ZendeskApiName.DEFAULT;
        }
        return getCamelContext().getTypeConverter().convertTo(ZendeskApiName.class, apiNameStr);
    }

    /**
     * To use the shared configuration
     */
    @Override
    public void setConfiguration(ZendeskConfiguration configuration) {
        super.setConfiguration(configuration);
    }

    /**
     * To use the shared configuration
     */
    @Override
    public ZendeskConfiguration getConfiguration() {
        return super.getConfiguration();
    }

    public Zendesk getZendesk() {
        return zendesk;
    }

    /**
     * A Zendesk client to share. An endpoint uses it only when its connection settings (serverUrl, username, password,
     * token, oauthToken) are equal to those of the component configuration; otherwise the endpoint creates its own
     * client.
     */
    public void setZendesk(Zendesk zendesk) {
        this.zendesk = zendesk;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    /**
     * The URL of the Zendesk account, such as https://yourcompany.zendesk.com. The client adds /api/v2 to it.
     */
    public void setServerUrl(String url) {
        this.serverUrl = url;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The email address of the Zendesk user, sent with password or token in basic authentication. Not used with
     * oauthToken.
     */
    public void setUsername(String user) {
        this.username = user;
    }

    public String getToken() {
        return token;
    }

    /**
     * The Zendesk API token, sent with username as username/token in basic authentication. Not used when password or
     * oauthToken is set.
     */
    public void setToken(String token) {
        this.token = token;
    }

    public String getOauthToken() {
        return oauthToken;
    }

    /**
     * The OAuth access token, sent as a bearer token without username. Not used when password is set; takes precedence
     * over token.
     */
    public void setOauthToken(String token) {
        this.oauthToken = token;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the Zendesk user, sent with username in basic authentication. Takes precedence over oauthToken
     * and token.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    @Override
    protected Endpoint createEndpoint(
            String uri, String methodName, ZendeskApiName apiName,
            ZendeskConfiguration endpointConfiguration) {

        endpointConfiguration.setMethodName(getCamelContext().getTypeConverter().convertTo(ZendeskApiMethod.class, methodName));

        if (endpointConfiguration.getServerUrl() == null) {
            endpointConfiguration.setServerUrl(serverUrl);
        }
        if (endpointConfiguration.getUsername() == null) {
            endpointConfiguration.setUsername(username);
        }
        if (endpointConfiguration.getPassword() == null) {
            endpointConfiguration.setPassword(password);
        }
        if (endpointConfiguration.getOauthToken() == null) {
            endpointConfiguration.setOauthToken(oauthToken);
        }
        if (endpointConfiguration.getToken() == null) {
            endpointConfiguration.setToken(token);
        }

        return new ZendeskEndpoint(uri, this, apiName, methodName, endpointConfiguration);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (zendesk == null && configuration != null) {
            zendesk = ZendeskHelper.create(configuration);
        }
    }

    @Override
    protected void doStop() throws Exception {
        IOHelper.close(zendesk);
        super.doStop();
    }

}
