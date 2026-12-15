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
package org.apache.camel.component.google.sheets;

import java.util.Collection;
import java.util.List;

import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.component.google.sheets.internal.GoogleSheetsApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.component.AbstractApiConfiguration;

/**
 * Component configuration for GoogleSheets component.
 */
@UriParams
@Configurer(extended = true)
public class GoogleSheetsConfiguration extends AbstractApiConfiguration implements GoogleCommonConfiguration {

    @UriPath(description = "The API to use: spreadsheets works on the spreadsheet itself (such as create, get and"
                           + " batchUpdate), data reads and writes the cell values of a spreadsheet.")
    @Metadata(required = true)
    private GoogleSheetsApiName apiName;
    @UriPath(enums = "append,batchClear,batchClearByDataFilter,batchGet,batchGetByDataFilter,batchUpdate,batchUpdateByDataFilter,clear,create,get,getByDataFilter,update",
             description = "The method of the API to call, such as get, update or append. Each API has its own methods.")
    @Metadata(required = true)
    private String methodName;
    @UriParam(description = "The OAuth 2.0 client ID of the application. When clientId and clientSecret are both set,"
                            + " the client uses OAuth 2.0 with accessToken and refreshToken; otherwise it uses"
                            + " serviceAccountKey, or the Application Default Credentials when that is not set either.")
    private String clientId;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 client secret of the application, used together with clientId.")
    private String clientSecret;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 access token, used with clientId and clientSecret. An access token typically"
                            + " expires after an hour, so set refreshToken for long-running use.")
    private String accessToken;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 refresh token, used with clientId and clientSecret to obtain a new access token"
                            + " whenever the current one expires. Needed when the application runs for a long time.")
    private String refreshToken;
    @UriParam(description = "The application name that the client sends in the User-Agent header of each request, such"
                            + " as camel-google-sheets/1.0.")
    private String applicationName;
    @UriParam(description = "The OAuth 2.0 scopes to request, separated by commas, such as"
                            + " https://www.googleapis.com/auth/spreadsheets (see SheetsScopes). They apply to"
                            + " serviceAccountKey and to the Application Default Credentials; with clientId and"
                            + " clientSecret the scopes are those granted with the refresh token, and this option is"
                            + " not used. No scopes are requested by default.")
    private String scopes;
    /* Service account */
    @UriParam(label = "security",
              description = "The JSON key file of a service account, used when clientId and clientSecret are not set."
                            + " It is loaded from the classpath by default; use a prefix such as file: for another"
                            + " location.")
    private String serviceAccountKey;
    @UriParam(description = "The email address of the user that the service account impersonates, with domain-wide"
                            + " delegation. Used only with serviceAccountKey.")
    private String delegate;

    public GoogleSheetsApiName getApiName() {
        return apiName;
    }

    /**
     * The API to use: spreadsheets works on the spreadsheet itself (such as create, get and batchUpdate), data reads
     * and writes the cell values of a spreadsheet.
     */
    public void setApiName(GoogleSheetsApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The method of the API to call, such as get, update or append. Each API has its own methods.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    @Override
    public String getClientId() {
        return clientId;
    }

    /**
     * The OAuth 2.0 client ID of the application. When clientId and clientSecret are both set, the client uses OAuth
     * 2.0 with accessToken and refreshToken; otherwise it uses serviceAccountKey, or the Application Default
     * Credentials when that is not set either.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    @Override
    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The OAuth 2.0 client secret of the application, used together with clientId.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    @Override
    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The OAuth 2.0 access token, used with clientId and clientSecret. An access token typically expires after an hour,
     * so set refreshToken for long-running use.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    @Override
    public String getRefreshToken() {
        return refreshToken;
    }

    /**
     * The OAuth 2.0 refresh token, used with clientId and clientSecret to obtain a new access token whenever the
     * current one expires. Needed when the application runs for a long time.
     */
    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public String getApplicationName() {
        return applicationName;
    }

    /**
     * The application name that the client sends in the User-Agent header of each request, such as
     * camel-google-sheets/1.0.
     */
    public void setApplicationName(String applicationName) {
        this.applicationName = applicationName;
    }

    public String getScopes() {
        return scopes;
    }

    @Override
    public Collection<String> getScopesAsList() {
        if (scopes != null) {
            return List.of(scopes.split(","));
        } else {
            return null;
        }
    }

    /**
     * The OAuth 2.0 scopes to request, separated by commas, such as https://www.googleapis.com/auth/spreadsheets (see
     * SheetsScopes). They apply to serviceAccountKey and to the Application Default Credentials; with clientId and
     * clientSecret the scopes are those granted with the refresh token, and this option is not used. No scopes are
     * requested by default.
     */
    public void setScopes(String scopes) {
        this.scopes = scopes;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The JSON key file of a service account, used when clientId and clientSecret are not set. It is loaded from the
     * classpath by default; use a prefix such as file: for another location.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    @Override
    public String getDelegate() {
        return delegate;
    }

    /**
     * The email address of the user that the service account impersonates, with domain-wide delegation. Used only with
     * serviceAccountKey.
     */
    public void setDelegate(String delegate) {
        this.delegate = delegate;
    }
}
