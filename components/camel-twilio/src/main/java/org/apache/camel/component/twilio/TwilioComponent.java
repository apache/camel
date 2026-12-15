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
package org.apache.camel.component.twilio;

import com.twilio.http.TwilioRestClient;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.component.twilio.internal.TwilioApiCollection;
import org.apache.camel.component.twilio.internal.TwilioApiName;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.component.AbstractApiComponent;
import org.apache.camel.util.ObjectHelper;

@Component("twilio")
public class TwilioComponent extends AbstractApiComponent<TwilioApiName, TwilioConfiguration, TwilioApiCollection> {

    @Metadata(label = "common,security", security = "secret",
              description = "The user name of the HTTP basic authentication with Twilio: the Account SID, or the SID of"
                            + " an API key (SK...). Used with password to build the REST client when restClient is not"
                            + " set.")
    private String username;
    @Metadata(label = "common,security", security = "secret",
              description = "The password of the HTTP basic authentication with Twilio: the Auth Token of the account,"
                            + " or the secret of the API key set in username.")
    private String password;
    @Metadata(label = "common,security", security = "secret",
              description = "The SID of the account the requests act on, used when a method is called without"
                            + " pathAccountSid. Set it when username is an API key SID, or to act on a subaccount. When"
                            + " not set, username is used.")
    private String accountSid;
    @Metadata(label = "advanced", autowired = true,
              description = "The TwilioRestClient to use for all calls. When set, username, password and accountSid are"
                            + " not used. When not set, the component builds a client from them when it starts.")
    private TwilioRestClient restClient;

    public TwilioComponent() {
        super(TwilioApiName.class, TwilioApiCollection.getCollection());
    }

    public TwilioComponent(CamelContext context) {
        super(context, TwilioApiName.class, TwilioApiCollection.getCollection());
    }

    @Override
    protected TwilioApiName getApiName(String apiNameStr) {
        return getCamelContext().getTypeConverter().convertTo(TwilioApiName.class, apiNameStr);
    }

    @Override
    protected Endpoint createEndpoint(
            String uri, String methodName, TwilioApiName apiName,
            TwilioConfiguration endpointConfiguration) {
        endpointConfiguration.setApiName(apiName);
        endpointConfiguration.setMethodName(methodName);
        return new TwilioEndpoint(uri, this, apiName, methodName, endpointConfiguration);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (restClient == null) {
            if (ObjectHelper.isEmpty(username) || ObjectHelper.isEmpty(password)) {
                throw new IllegalStateException("Unable to initialise Twilio, Twilio component configuration is missing");
            }
            if (ObjectHelper.isEmpty(accountSid)) {
                accountSid = username;
            }
            restClient = new TwilioRestClient.Builder(username, password)
                    .accountSid(accountSid)
                    .build();
        }
    }

    @Override
    public void doShutdown() throws Exception {
        restClient = null;
        super.doShutdown();
    }

    @Override
    public TwilioConfiguration getConfiguration() {
        return super.getConfiguration();
    }

    @Override
    public void setConfiguration(TwilioConfiguration configuration) {
        super.setConfiguration(configuration);
    }

    public TwilioRestClient getRestClient() {
        return restClient;
    }

    /**
     * The TwilioRestClient to use for all calls. When set, username, password and accountSid are not used. When not
     * set, the component builds a client from them when it starts.
     */
    public void setRestClient(TwilioRestClient restClient) {
        this.restClient = restClient;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name of the HTTP basic authentication with Twilio: the Account SID, or the SID of an API key (SK...).
     * Used with password to build the REST client when restClient is not set.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the HTTP basic authentication with Twilio: the Auth Token of the account, or the secret of the
     * API key set in username.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getAccountSid() {
        return accountSid;
    }

    /**
     * The SID of the account the requests act on, used when a method is called without pathAccountSid. Set it when
     * username is an API key SID, or to act on a subaccount. When not set, username is used.
     */
    public void setAccountSid(String accountSid) {
        this.accountSid = accountSid;
    }
}
