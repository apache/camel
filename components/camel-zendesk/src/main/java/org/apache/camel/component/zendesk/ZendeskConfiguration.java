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

import org.apache.camel.component.zendesk.internal.ZendeskApiMethod;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;

/**
 * Component configuration for Zendesk component.
 */
@UriParams
@Configurer(extended = true)
public class ZendeskConfiguration {

    @UriPath(description = "The method of the Zendesk client to call, such as getTicket or createTicket.")
    @Metadata(required = true)
    private ZendeskApiMethod methodName;
    @UriParam(description = "The URL of the Zendesk account, such as https://yourcompany.zendesk.com. The client adds /api/v2 to it.")
    private String serverUrl;
    @UriParam(label = "security", security = "secret",
              description = "The email address of the Zendesk user, sent with password or token in basic authentication. Not used with oauthToken.")
    private String username;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth access token, sent as a bearer token without username. Not used when password is set; takes precedence over token.")
    private String oauthToken;
    @UriParam(label = "security", security = "secret",
              description = "The Zendesk API token, sent with username as username/token in basic authentication. Not used when password or oauthToken is set.")
    private String token;
    @UriParam(label = "security", security = "secret",
              description = "The password of the Zendesk user, sent with username in basic authentication. Takes precedence over oauthToken and token.")
    private String password;

    public ZendeskApiMethod getMethodName() {
        return methodName;
    }

    /**
     * The method of the Zendesk client to call, such as getTicket or createTicket.
     */
    public void setMethodName(ZendeskApiMethod methodName) {
        this.methodName = methodName;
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
    public boolean equals(Object other) {
        if (other instanceof ZendeskConfiguration) {
            ZendeskConfiguration otherZendeskConf = (ZendeskConfiguration) other;
            return ObjectHelper.equal(methodName, otherZendeskConf.getMethodName())
                    && ObjectHelper.equal(serverUrl, otherZendeskConf.getServerUrl())
                    && ObjectHelper.equal(username, otherZendeskConf.getUsername())
                    && ObjectHelper.equal(password, otherZendeskConf.getPassword())
                    && ObjectHelper.equal(token, otherZendeskConf.getToken())
                    && ObjectHelper.equal(oauthToken, otherZendeskConf.getOauthToken());
        }
        return false;
    }

    @Override
    public String toString() {
        return String.format(
                "ZendeskConfiguration:[methodName=%s, serverUrl=%s, username=%s, password=%s, token=%s, oauthToken=%s]",
                methodName, serverUrl, username, mask(password), mask(token), mask(oauthToken));
    }

    /**
     * Masks a credential so that logging or a JMX attribute of this configuration cannot leak it. {@code xxxxxx} is the
     * mask Camel uses when it sanitizes a URI, and whether the value was set at all is still visible.
     */
    private static String mask(Object secret) {
        return secret != null ? "xxxxxx" : "null";
    }

    @Override
    public int hashCode() {
        return toString().hashCode();
    }
}
