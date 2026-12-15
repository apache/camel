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
package org.apache.camel.component.google.drive;

import java.util.Collection;
import java.util.List;

import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.component.google.drive.internal.GoogleDriveApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Component configuration for GoogleDrive component.
 */
@UriParams
@Configurer(extended = true)
public class GoogleDriveConfiguration implements GoogleCommonConfiguration {
    @UriPath(description = "The Google Drive API to use, such as drive-files or drive-permissions. Each API is a resource"
                           + " collection of the Drive client, for example drive-files calls the methods of Drive.Files.")
    @Metadata(required = true)
    private GoogleDriveApiName apiName;
    @UriPath(enums = "copy,create,delete,download,emptyTrash,export,generateIds,get,getStartPageToken,hide,list,listLabels,modifyLabels,stop,unhide,update,watch",
             description = "The method of the selected API to call, such as list or get for drive-files.")
    @Metadata(required = true)
    private String methodName;
    @UriParam(description = "The OAuth 2.0 scopes, which set the level of access to Google Drive, such as"
                            + " https://www.googleapis.com/auth/drive (see the constants of DriveScopes). Separate several"
                            + " scopes with a comma.")
    private String scopes;
    @UriParam(description = "The OAuth 2.0 client ID of the application, used together with clientSecret.")
    private String clientId;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 client secret of the application, used together with clientId.")
    private String clientSecret;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 access token, used together with clientId and clientSecret. An access token"
                            + " typically expires after an hour, so set refreshToken for long-running applications.")
    private String accessToken;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 refresh token, used together with clientId and clientSecret. With it the client"
                            + " gets a new access token whenever the current one expires, which a long-running"
                            + " application needs.")
    private String refreshToken;
    @UriParam(description = "The name of the application, which the client sends in the User-Agent header of each request,"
                            + " such as camel-google-drive/1.0.")
    private String applicationName;
    /* Service account */
    @UriParam(label = "security",
              description = "The key of a service account in JSON format, to authenticate the application as that service"
                            + " account. The value is the location of the key file, loaded from the classpath by default"
                            + " (use the file: prefix for a file), or the key itself encoded in base64 with the base64:"
                            + " prefix.")
    private String serviceAccountKey;
    @UriParam(description = "The email address of the user that the service account impersonates with domain-wide"
                            + " delegation. Used together with serviceAccountKey.")
    private String delegate;

    public GoogleDriveApiName getApiName() {
        return apiName;
    }

    /**
     * The Google Drive API to use, such as drive-files or drive-permissions. Each API is a resource collection of the
     * Drive client, for example drive-files calls the methods of Drive.Files.
     */
    public void setApiName(GoogleDriveApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The method of the selected API to call, such as list or get for drive-files.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    @Override
    public String getClientId() {
        return clientId;
    }

    /**
     * The OAuth 2.0 client ID of the application, used together with clientSecret.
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
     * The OAuth 2.0 access token, used together with clientId and clientSecret. An access token typically expires after
     * an hour, so set refreshToken for long-running applications.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    @Override
    public String getRefreshToken() {
        return refreshToken;
    }

    /**
     * The OAuth 2.0 refresh token, used together with clientId and clientSecret. With it the client gets a new access
     * token whenever the current one expires, which a long-running application needs.
     */
    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public String getApplicationName() {
        return applicationName;
    }

    /**
     * The name of the application, which the client sends in the User-Agent header of each request, such as
     * camel-google-drive/1.0.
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
     * The OAuth 2.0 scopes, which set the level of access to Google Drive, such as
     * https://www.googleapis.com/auth/drive (see the constants of DriveScopes). Separate several scopes with a comma.
     */
    public void setScopes(String scopes) {
        this.scopes = scopes;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The key of a service account in JSON format, to authenticate the application as that service account. The value
     * is the location of the key file, loaded from the classpath by default (use the file: prefix for a file), or the
     * key itself encoded in base64 with the base64: prefix.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    @Override
    public String getDelegate() {
        return delegate;
    }

    /**
     * The email address of the user that the service account impersonates with domain-wide delegation. Used together
     * with serviceAccountKey.
     */
    public void setDelegate(String delegate) {
        this.delegate = delegate;
    }

}
