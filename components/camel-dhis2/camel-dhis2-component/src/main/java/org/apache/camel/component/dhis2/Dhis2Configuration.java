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
package org.apache.camel.component.dhis2;

import java.util.Objects;

import org.apache.camel.component.dhis2.internal.Dhis2ApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.hisp.dhis.integration.sdk.api.Dhis2Client;

@UriParams
@Configurer
public class Dhis2Configuration {
    @UriParam(description = "The base URL of the DHIS2 Web API, such as https://play.dhis2.org/2.39.1.1/api. The path of"
                            + " each call is resolved against it. Required unless the client option is set.")
    private String baseApiUrl;

    @UriParam(description = "The username of the DHIS2 user to call the API as, with HTTP Basic authentication together with"
                            + " the password option. Cannot be combined with personalAccessToken.",
              security = "secret", label = "security")
    private String username;

    @UriParam(description = "The password of the DHIS2 user given by the username option, for HTTP Basic authentication.",
              security = "secret", label = "security")
    private String password;

    @UriParam(description = "The personal access token to authenticate with DHIS2, sent as an ApiToken in the Authorization"
                            + " header. Cannot be combined with username and password.",
              security = "secret", label = "security")
    private String personalAccessToken;

    @UriPath(description = "The API to call: get, post, put, delete or resourceTables.")
    @Metadata(required = true)
    private Dhis2ApiName apiName;

    @UriPath(description = "The method of the API to call: resource or collection for get, resource for post, put and delete,"
                           + " and analytics for resourceTables.")
    @Metadata(required = true)
    private String methodName;

    @UriParam(label = "advanced",
              description = "A custom org.hisp.dhis.integration.sdk.api.Dhis2Client of the DHIS2 Java SDK to use, instead of one"
                            + " built from baseApiUrl and the credentials. Cannot be combined with the baseApiUrl, username,"
                            + " password and personalAccessToken options.")
    private Dhis2Client client;

    public String getBaseApiUrl() {
        return baseApiUrl;
    }

    /**
     * The base URL of the DHIS2 Web API, such as https://play.dhis2.org/2.39.1.1/api. The path of each call is resolved
     * against it. Required unless the client option is set.
     */
    public void setBaseApiUrl(String baseApiUrl) {
        this.baseApiUrl = baseApiUrl;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The username of the DHIS2 user to call the API as, with HTTP Basic authentication together with the password
     * option. Cannot be combined with personalAccessToken.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the DHIS2 user given by the username option, for HTTP Basic authentication.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public Dhis2ApiName getApiName() {
        return apiName;
    }

    /**
     * The API to call: get, post, put, delete or resourceTables.
     */
    public void setApiName(Dhis2ApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    public String getPersonalAccessToken() {
        return personalAccessToken;
    }

    /**
     * The personal access token to authenticate with DHIS2, sent as an ApiToken in the Authorization header. Cannot be
     * combined with username and password.
     */
    public void setPersonalAccessToken(String personalAccessToken) {
        this.personalAccessToken = personalAccessToken;
    }

    /**
     * The method of the API to call: resource or collection for get, resource for post, put and delete, and analytics
     * for resourceTables.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public Dhis2Client getClient() {
        return client;
    }

    /**
     * A custom org.hisp.dhis.integration.sdk.api.Dhis2Client of the DHIS2 Java SDK to use, instead of one built from
     * baseApiUrl and the credentials. Cannot be combined with the baseApiUrl, username, password and
     * personalAccessToken options.
     */
    public void setClient(Dhis2Client dhis2Client) {
        this.client = dhis2Client;
    }

    /**
     * Returns true when this configuration connects to the same DHIS2 server as {@code other}: same baseApiUrl,
     * username, password, personalAccessToken, and client. This is used by {@link Dhis2Component#getClient} to decide
     * whether a shared client can be reused for a given endpoint configuration.
     */
    public boolean sameConnection(Dhis2Configuration other) {
        if (other == null) {
            return false;
        }
        return Objects.equals(baseApiUrl, other.baseApiUrl)
                && Objects.equals(username, other.username)
                && Objects.equals(password, other.password)
                && Objects.equals(personalAccessToken, other.personalAccessToken)
                && Objects.equals(client, other.client);
    }
}
