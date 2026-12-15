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
package org.apache.camel.component.google.calendar.stream;

import java.util.Collection;
import java.util.List;

import com.google.api.services.calendar.CalendarScopes;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Component configuration for GoogleCalendar stream component.
 */
@UriParams
public class GoogleCalendarStreamConfiguration implements Cloneable, GoogleCommonConfiguration {
    private static final String DEFAULT_SCOPES = CalendarScopes.CALENDAR;

    @UriPath(description = "A name of your choice for the endpoint, to tell endpoints apart. The consumer does not use it.")
    @Metadata(required = true)
    private String index;
    @UriParam(defaultValue = CalendarScopes.CALENDAR,
              description = "The OAuth 2.0 scopes, which set the permissions of the application on the user account,"
                            + " separated by comma. See https://developers.google.com/identity/protocols/googlescopes.")
    private String scopes = DEFAULT_SCOPES;
    @UriParam(description = "The client ID of the OAuth 2.0 application.")
    private String clientId;
    @UriParam(description = "The name of the application, sent in the User-Agent header of the requests, for example"
                            + " camel-google-calendar/1.0.")
    private String applicationName;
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
    @UriParam(label = "security", security = "secret", description = "The email address of the Google service account.")
    private String emailAddress;
    @UriParam(label = "security", security = "secret",
              description = "The email address of the user to impersonate in the service account flow.")
    private String user;
    @UriParam(description = "Free text search terms: only the events that match them are read (the q parameter of"
                            + " events.list). Cannot be used with syncFlow.")
    private String query;
    @UriParam(defaultValue = "10",
              description = "Maximum number of events returned per Google Calendar API page. With syncFlow=false,"
                            + " all pages are read per poll; otherwise each poll reads one page.")
    private int maxResults = 10;
    @UriParam(defaultValue = "primary",
              description = "The id of the calendar to read the events from. The keyword primary selects the primary"
                            + " calendar of the user.")
    private String calendarId = "primary";
    @UriParam(defaultValue = "true",
              description = "Whether to only read the events that end after the current time: each poll sets the timeMin"
                            + " filter to the time of the poll. With syncFlow it is set only on the full sync.")
    private boolean consumeFromNow = true;
    @UriParam(description = "Whether each poll applies the updatedMin filter to only return events modified since the newest"
                            + " last-modification time of the events delivered so far, and also returns events deleted since"
                            + " then. With the default considerLastUpdate=false, every poll scans all events matching the"
                            + " other filters and relies on the in-memory cursor to deduplicate already-delivered events."
                            + " Cannot be used with syncFlow.")
    private boolean considerLastUpdate;
    @UriParam(description = "Whether to use the incremental synchronization of the Calendar API with sync tokens: the first"
                            + " poll starts a full sync, and later polls read only the events changed since the previous sync,"
                            + " one page per poll. Cannot be used with query or considerLastUpdate. See"
                            + " https://developers.google.com/calendar/v3/sync.")
    private boolean syncFlow;
    /* Service account */
    @UriParam(label = "security",
              description = "The service account key in JSON format, to authenticate the application as a service account."
                            + " Accepts base64 with the prefix base64:.")
    private String serviceAccountKey;
    @UriParam(description = "The email address of the user to impersonate with the domain-wide delegation of the service"
                            + " account.")
    private String delegate;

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

    /**
     * The OAuth 2.0 scopes, which set the permissions of the application on the user account, separated by comma. See
     * https://developers.google.com/identity/protocols/googlescopes.
     */
    public void setScopes(String scopes) {
        this.scopes = scopes;
    }

    @Override
    public Collection<String> getScopesAsList() {
        if (scopes != null) {
            return List.of(scopes.trim().split("\\s*,\\s*"));
        } else {
            return null;
        }
    }

    public String getIndex() {
        return index;
    }

    /**
     * A name of your choice for the endpoint, to tell endpoints apart. The consumer does not use it.
     */
    public void setIndex(String index) {
        this.index = index;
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

    public String getQuery() {
        return query;
    }

    /**
     * Free text search terms: only the events that match them are read (the q parameter of events.list). Cannot be used
     * with syncFlow.
     */
    public void setQuery(String query) {
        this.query = query;
    }

    public int getMaxResults() {
        return maxResults;
    }

    /**
     * Maximum number of events returned per Google Calendar API page. With syncFlow=false, all pages are read per poll;
     * otherwise each poll reads one page.
     */
    public void setMaxResults(int maxResults) {
        this.maxResults = maxResults;
    }

    public String getCalendarId() {
        return calendarId;
    }

    /**
     * The id of the calendar to read the events from. The keyword primary selects the primary calendar of the user.
     */
    public void setCalendarId(String calendarId) {
        this.calendarId = calendarId;
    }

    public boolean isConsumeFromNow() {
        return consumeFromNow;
    }

    /**
     * Whether to only read the events that end after the current time: each poll sets the timeMin filter to the time of
     * the poll. With syncFlow it is set only on the full sync.
     */
    public void setConsumeFromNow(boolean consumeFromNow) {
        this.consumeFromNow = consumeFromNow;
    }

    public boolean isConsiderLastUpdate() {
        return considerLastUpdate;
    }

    /**
     * Whether to use the incremental synchronization of the Calendar API with sync tokens: the first poll starts a full
     * sync, and later polls read only the events changed since the previous sync, one page per poll. Cannot be used
     * with query or considerLastUpdate. See https://developers.google.com/calendar/v3/sync.
     */
    public void setSyncFlow(boolean syncFlow) {
        this.syncFlow = syncFlow;
    }

    public boolean isSyncFlow() {
        return syncFlow;
    }

    /**
     * Whether each poll applies the updatedMin filter to only return events modified since the newest last-modification
     * time of the events delivered so far, and also returns events deleted since then. With the default
     * considerLastUpdate=false, every poll scans all events matching the other filters and relies on the in-memory
     * cursor to deduplicate already-delivered events. Cannot be used with syncFlow.
     */
    public void setConsiderLastUpdate(boolean considerLastUpdate) {
        this.considerLastUpdate = considerLastUpdate;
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

    // *************************************************
    //
    // *************************************************
    public GoogleCalendarStreamConfiguration copy() {
        try {
            return (GoogleCalendarStreamConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
