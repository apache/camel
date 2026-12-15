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
package org.apache.camel.component.google.calendar;

import java.util.Collection;
import java.util.List;

import com.google.api.services.calendar.CalendarScopes;
import org.apache.camel.component.google.calendar.internal.GoogleCalendarApiName;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Component configuration for GoogleCalendar component.
 */
@UriParams
@Configurer(extended = true)
public class GoogleCalendarConfiguration implements GoogleCommonConfiguration {

    @UriPath(description = "The API to use, such as events or calendars. The list API is the calendar list of the user.")
    @Metadata(required = true)
    private GoogleCalendarApiName apiName;
    @UriPath(enums = "calendarImport,clear,delete,get,insert,instances,list,move,patch,query,quickAdd,stop,update,watch",
             description = "The method of the API to call, such as insert or list.")
    @Metadata(required = true)
    private String methodName;
    @UriParam(defaultValue = CalendarScopes.CALENDAR,
              description = "The OAuth 2.0 scopes, which set the permissions of the application on the user account,"
                            + " separated by comma. See https://developers.google.com/identity/protocols/googlescopes.")
    private String scopes;
    @UriParam(description = "The client ID of the OAuth 2.0 application.")
    private String clientId;
    @UriParam(description = "The name of the application, sent in the User-Agent header of the requests, for example"
                            + " camel-google-calendar/1.0.")
    private String applicationName;
    @UriParam(label = "security", security = "secret", description = "The email address of the Google service account.")
    private String emailAddress;
    @UriParam(label = "security", security = "secret", description = "The client secret of the OAuth 2.0 application.")
    private String clientSecret;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 access token. It typically expires after an hour, so set refreshToken for"
                            + " long-term use.")
    private String accessToken;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 refresh token, with which the component obtains a new access token whenever the"
                            + " current one expires. A long-lived application needs it.")
    private String refreshToken;
    @UriParam(label = "security", security = "secret",
              description = "The path of the P12 file with the private key of the Google service account.")
    private String p12FileName;
    @UriParam(label = "security", security = "secret",
              description = "The email address of the user to impersonate in the service account flow.")
    private String user;
    /* Service account */
    @UriParam(label = "security",
              description = "The service account key in JSON format, to authenticate the application as a service account."
                            + " Accepts base64 with the prefix base64:.")
    private String serviceAccountKey;
    @UriParam(description = "The email address of the user to impersonate with the domain-wide delegation of the service"
                            + " account.")
    private String delegate;

    public GoogleCalendarApiName getApiName() {
        return apiName;
    }

    /**
     * The API to use, such as events or calendars. The list API is the calendar list of the user.
     */
    public void setApiName(GoogleCalendarApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The method of the API to call, such as insert or list.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    @Override
    public String getClientId() {
        return clientId;
    }

    /**
     * The client ID of the OAuth 2.0 application.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getEmailAddress() {
        return emailAddress;
    }

    /**
     * The email address of the Google service account.
     */
    public void setEmailAddress(String emailAddress) {
        this.emailAddress = emailAddress;
    }

    @Override
    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The client secret of the OAuth 2.0 application.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    @Override
    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The OAuth 2.0 access token. It typically expires after an hour, so set refreshToken for long-term use.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    @Override
    public String getRefreshToken() {
        return refreshToken;
    }

    /**
     * The OAuth 2.0 refresh token, with which the component obtains a new access token whenever the current one
     * expires. A long-lived application needs it.
     */
    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public String getApplicationName() {
        return applicationName;
    }

    /**
     * The name of the application, sent in the User-Agent header of the requests, for example
     * camel-google-calendar/1.0.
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
            return List.of(scopes.trim().split("\\s*,\\s*"));
        } else {
            return null;
        }
    }

    /**
     * The OAuth 2.0 scopes, which set the permissions of the application on the user account, separated by comma. See
     * https://developers.google.com/identity/protocols/googlescopes.
     */
    public void setScopes(String scopes) {
        this.scopes = scopes;
    }

    public String getP12FileName() {
        return p12FileName;
    }

    /**
     * The path of the P12 file with the private key of the Google service account.
     */
    public void setP12FileName(String p12FileName) {
        this.p12FileName = p12FileName;
    }

    public String getUser() {
        return user;
    }

    /**
     * The email address of the user to impersonate in the service account flow.
     */
    public void setUser(String user) {
        this.user = user;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The service account key in JSON format, to authenticate the application as a service account. Accepts base64 with
     * the prefix base64:.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    @Override
    public String getDelegate() {
        return delegate;
    }

    /**
     * The email address of the user to impersonate with the domain-wide delegation of the service account.
     */
    public void setDelegate(String delegate) {
        this.delegate = delegate;
    }
}
