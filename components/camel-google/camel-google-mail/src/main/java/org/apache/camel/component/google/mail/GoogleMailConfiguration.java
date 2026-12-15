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
package org.apache.camel.component.google.mail;

import java.util.Collection;
import java.util.List;

import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.component.google.mail.internal.GoogleMailApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Component configuration for GoogleMail component.
 */
@UriParams
@Configurer(extended = true)
public class GoogleMailConfiguration implements GoogleCommonConfiguration {
    @UriPath(description = "The Gmail API resource to call: attachments, drafts, history, labels, messages, threads or "
                           + "users.")
    @Metadata(required = true)
    private GoogleMailApiName apiName;
    @UriPath(description = "The method to call on the resource selected by apiName, such as send, get or list for "
                           + "messages.",
             enums = "batchDelete,batchModify,create,delete,get,getProfile,gmailImport,insert,list,modify,patch,send,stop,trash,untrash,update,watch")
    @Metadata(required = true)
    private String methodName;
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
    @UriParam(description = "The name of the application, sent to Google in the User-Agent header of each request, for "
                            + "example camel-google-mail/1.0.")
    private String applicationName;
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

    public GoogleMailApiName getApiName() {
        return apiName;
    }

    /**
     * The Gmail API resource to call: attachments, drafts, history, labels, messages, threads or users.
     */
    public void setApiName(GoogleMailApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The method to call on the resource selected by apiName, such as send, get or list for messages.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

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
}
