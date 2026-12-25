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
package org.apache.camel.component.twitter;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.HealthCheckComponent;

/**
 * Base Twitter component
 */
@Deprecated(since = "4.25")
public abstract class AbstractTwitterComponent extends HealthCheckComponent {
    @Metadata(label = "security", security = "secret",
              description = "The OAuth consumer key (API key) of the Twitter app, for all endpoints of the "
                            + "component. An endpoint can override it. The four consumerKey, consumerSecret, "
                            + "accessToken and accessTokenSecret options are required, here or on the endpoint.")
    private String consumerKey;
    @Metadata(label = "security", security = "secret",
              description = "The OAuth consumer secret (API key secret) of the Twitter app, for all endpoints of "
                            + "the component. An endpoint can override it.")
    private String consumerSecret;
    @Metadata(label = "security", security = "secret",
              description = "The OAuth access token of the Twitter account that the endpoints act as, for all "
                            + "endpoints of the component. An endpoint can override it.")
    private String accessToken;
    @Metadata(label = "security", security = "secret",
              description = "The OAuth access token secret that goes with accessToken, for all endpoints of the "
                            + "component. An endpoint can override it.")
    private String accessTokenSecret;
    @Metadata(label = "proxy",
              description = "The host name of an HTTP proxy to call the Twitter API through, for all endpoints of "
                            + "the component. When set, httpProxyPort must be set too. An endpoint can override it.")
    private String httpProxyHost;
    @Metadata(label = "proxy",
              description = "The user name to authenticate on the HTTP proxy with, together with "
                            + "httpProxyPassword, for all endpoints of the component. An endpoint can override it.")
    private String httpProxyUser;
    @Metadata(label = "proxy", security = "secret",
              description = "The password of httpProxyUser on the HTTP proxy, for all endpoints of the component. "
                            + "An endpoint can override it.")
    private String httpProxyPassword;
    @Metadata(label = "proxy",
              description = "The port of the HTTP proxy, required when httpProxyHost is set, for all endpoints of "
                            + "the component. An endpoint can override it.")
    private Integer httpProxyPort;

    protected AbstractTwitterComponent(String componentVerifierScheme) {
        this(null, componentVerifierScheme);
    }

    protected AbstractTwitterComponent(CamelContext context, String componentVerifierScheme) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        TwitterConfiguration properties = new TwitterConfiguration();
        properties.setConsumerKey(consumerKey);
        properties.setConsumerSecret(consumerSecret);
        properties.setAccessToken(accessToken);
        properties.setAccessTokenSecret(accessTokenSecret);
        properties.setHttpProxyHost(httpProxyHost);
        properties.setHttpProxyUser(httpProxyUser);
        properties.setHttpProxyPassword(httpProxyPassword);
        if (httpProxyPort != null) {
            properties.setHttpProxyPort(httpProxyPort);
        }

        // and then override from parameters
        setProperties(properties, parameters);
        Endpoint answer = doCreateEndpoint(properties, uri, remaining, parameters);
        // ensure properties have been configured with required options
        properties.checkComplete();
        return answer;
    }

    protected abstract Endpoint doCreateEndpoint(
            TwitterConfiguration properties, String uri, String remaining, Map<String, Object> parameters)
            throws Exception;

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The OAuth access token of the Twitter account that the endpoints act as, for all endpoints of the component. An
     * endpoint can override it.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public String getAccessTokenSecret() {
        return accessTokenSecret;
    }

    /**
     * The OAuth access token secret that goes with accessToken, for all endpoints of the component. An endpoint can
     * override it.
     */
    public void setAccessTokenSecret(String accessTokenSecret) {
        this.accessTokenSecret = accessTokenSecret;
    }

    public String getConsumerKey() {
        return consumerKey;
    }

    /**
     * The OAuth consumer key (API key) of the Twitter app, for all endpoints of the component. An endpoint can override
     * it. The four consumerKey, consumerSecret, accessToken and accessTokenSecret options are required, here or on the
     * endpoint.
     */
    public void setConsumerKey(String consumerKey) {
        this.consumerKey = consumerKey;
    }

    public String getConsumerSecret() {
        return consumerSecret;
    }

    /**
     * The OAuth consumer secret (API key secret) of the Twitter app, for all endpoints of the component. An endpoint
     * can override it.
     */
    public void setConsumerSecret(String consumerSecret) {
        this.consumerSecret = consumerSecret;
    }

    /**
     * The host name of an HTTP proxy to call the Twitter API through, for all endpoints of the component. When set,
     * httpProxyPort must be set too. An endpoint can override it.
     */
    public void setHttpProxyHost(String httpProxyHost) {
        this.httpProxyHost = httpProxyHost;
    }

    public String getHttpProxyHost() {
        return httpProxyHost;
    }

    /**
     * The user name to authenticate on the HTTP proxy with, together with httpProxyPassword, for all endpoints of the
     * component. An endpoint can override it.
     */
    public void setHttpProxyUser(String httpProxyUser) {
        this.httpProxyUser = httpProxyUser;
    }

    public String getHttpProxyUser() {
        return httpProxyUser;
    }

    /**
     * The password of httpProxyUser on the HTTP proxy, for all endpoints of the component. An endpoint can override it.
     */
    public void setHttpProxyPassword(String httpProxyPassword) {
        this.httpProxyPassword = httpProxyPassword;
    }

    public String getHttpProxyPassword() {
        return httpProxyPassword;
    }

    /**
     * The port of the HTTP proxy, required when httpProxyHost is set, for all endpoints of the component. An endpoint
     * can override it.
     */
    public void setHttpProxyPort(int httpProxyPort) {
        this.httpProxyPort = httpProxyPort;
    }

    public Integer getHttpProxyPort() {
        return httpProxyPort;
    }

}
