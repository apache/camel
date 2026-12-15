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
package org.apache.camel.component.google.mail.stream;

import java.util.Collection;
import java.util.List;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Component configuration for GoogleMail stream component.
 */
@UriParams
public class GoogleMailStreamConfiguration implements Cloneable, GoogleCommonConfiguration {
    @UriPath(description = "A name of the endpoint, which only tells endpoints apart. The consumer does not use it: it "
                           + "always reads the mailbox of the authenticated user.")
    @Metadata(required = true)
    private String index;
    @UriParam(description = "The OAuth 2.0 client ID of the application.")
    private String clientId;
    @UriParam(description = "The OAuth 2.0 client secret of the application.", label = "security", security = "secret")
    private String clientSecret;
    @UriParam(description = "The OAuth 2.0 access token. An access token typically expires after an hour, so set "
                            + "refreshToken for long-running use.",
              label = "security", security = "secret")
    private String accessToken;
    @UriParam(description = "The OAuth 2.0 refresh token. With it, the component obtains a new access token whenever "
                            + "the current one expires, which a long-running application needs.",
              label = "security", security = "secret")
    private String refreshToken;
    @UriParam(description = "Whether to put the entire mail in the message body as an RFC 2822 formatted and base64url "
                            + "encoded String (the raw field of the Gmail message). When false, the body is the decoded "
                            + "text of the first part of the mail that has data. In raw mode, the subject, from, to, cc, "
                            + "bcc and Message-ID headers are not set.")
    private boolean raw;
    @UriParam(description = "The name of the application, sent to Google in the User-Agent header of each request, for "
                            + "example camel-google-mail/1.0.")
    private String applicationName;
    @UriParam(description = "The Gmail search query that selects the mails to consume, in the format of the Gmail "
                            + "search box, for example is:unread from:example.com.",
              defaultValue = "is:unread")
    private String query = "is:unread";
    @UriParam(description = "The maximum number of mails to consume per poll. Gmail accepts at most 500.", defaultValue = "10")
    private long maxResults = 10L;
    @UriParam(description = "Comma-separated names of the labels a mail must have to be consumed (all of them), such as "
                            + "INBOX or the name of a user label. The names are matched ignoring case; a name that "
                            + "matches no label of the mailbox is ignored.")
    private String labels;
    @UriParam(description = "Whether to mark the mail as read (remove the UNREAD label) when its exchange completes. "
                            + "When the exchange fails, the mail is marked as unread.",
              defaultValue = "true")
    private boolean markAsRead = true;
    /* Service account */
    @UriParam(description = "The key of a service account, in JSON format, to authenticate as that service account. A "
                            + "key encoded in Base64 is accepted with the prefix base64:.",
              label = "security")
    private String serviceAccountKey;
    @UriParam(description = "The email address of the user to impersonate with domain-wide delegation of the service "
                            + "account (serviceAccountKey).")
    private String delegate;
    @UriParam(description = "The OAuth 2.0 scopes, separated by comma, that set the access the application has to the "
                            + "mailbox, such as https://www.googleapis.com/auth/gmail.readonly. See "
                            + "https://developers.google.com/identity/protocols/oauth2/scopes for the scopes of the Gmail "
                            + "API.")
    private String scopes;

    @Override
    public String getClientId() {
        return clientId;
    }

    /**
     * The OAuth 2.0 client ID of the application.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    @Override
    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The OAuth 2.0 client secret of the application.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    @Override
    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The OAuth 2.0 access token. An access token typically expires after an hour, so set refreshToken for long-running
     * use.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    @Override
    public String getRefreshToken() {
        return refreshToken;
    }

    /**
     * The OAuth 2.0 refresh token. With it, the component obtains a new access token whenever the current one expires,
     * which a long-running application needs.
     */
    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public boolean isRaw() {
        return raw;
    }

    /**
     * Whether to put the entire mail in the message body as an RFC 2822 formatted and base64url encoded String (the raw
     * field of the Gmail message). When false, the body is the decoded text of the first part of the mail that has
     * data. In raw mode, the subject, from, to, cc, bcc and Message-ID headers are not set.
     */
    public void setRaw(boolean raw) {
        this.raw = raw;
    }

    public String getApplicationName() {
        return applicationName;
    }

    /**
     * The name of the application, sent to Google in the User-Agent header of each request, for example
     * camel-google-mail/1.0.
     */
    public void setApplicationName(String applicationName) {
        this.applicationName = applicationName;
    }

    public String getIndex() {
        return index;
    }

    /**
     * A name of the endpoint, which only tells endpoints apart. The consumer does not use it: it always reads the
     * mailbox of the authenticated user.
     */
    public void setIndex(String index) {
        this.index = index;
    }

    public String getQuery() {
        return query;
    }

    /**
     * The Gmail search query that selects the mails to consume, in the format of the Gmail search box, for example
     * is:unread from:example.com.
     */
    public void setQuery(String query) {
        this.query = query;
    }

    public long getMaxResults() {
        return maxResults;
    }

    /**
     * The maximum number of mails to consume per poll. Gmail accepts at most 500.
     */
    public void setMaxResults(long maxResults) {
        this.maxResults = maxResults;
    }

    public String getLabels() {
        return labels;
    }

    /**
     * Comma-separated names of the labels a mail must have to be consumed (all of them), such as INBOX or the name of a
     * user label. The names are matched ignoring case; a name that matches no label of the mailbox is ignored.
     */
    public void setLabels(String labels) {
        this.labels = labels;
    }

    public boolean isMarkAsRead() {
        return markAsRead;
    }

    /**
     * Whether to mark the mail as read (remove the UNREAD label) when its exchange completes. When the exchange fails,
     * the mail is marked as unread.
     */
    public void setMarkAsRead(boolean markAsRead) {
        this.markAsRead = markAsRead;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The key of a service account, in JSON format, to authenticate as that service account. A key encoded in Base64 is
     * accepted with the prefix base64:.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    @Override
    public String getDelegate() {
        return delegate;
    }

    /**
     * The email address of the user to impersonate with domain-wide delegation of the service account
     * (serviceAccountKey).
     */
    public void setDelegate(String delegate) {
        this.delegate = delegate;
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
     * The OAuth 2.0 scopes, separated by comma, that set the access the application has to the mailbox, such as
     * https://www.googleapis.com/auth/gmail.readonly. See
     * https://developers.google.com/identity/protocols/oauth2/scopes for the scopes of the Gmail API.
     */
    public void setScopes(String scopes) {
        this.scopes = scopes;
    }

    // *************************************************
    //
    // *************************************************

    public GoogleMailStreamConfiguration copy() {
        try {
            return (GoogleMailStreamConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

}
