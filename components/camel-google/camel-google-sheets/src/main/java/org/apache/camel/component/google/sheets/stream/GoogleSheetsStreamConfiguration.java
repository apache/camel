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
package org.apache.camel.component.google.sheets.stream;

import java.util.Collection;
import java.util.List;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Component configuration for GoogleSheets stream component.
 */
@UriParams
public class GoogleSheetsStreamConfiguration implements Cloneable, GoogleCommonConfiguration {

    @UriPath(description = "The ID of the spreadsheet to poll, as found in the URL of the spreadsheet.")
    @Metadata(required = true)
    private String spreadsheetId;
    @UriParam(description = "The OAuth 2.0 scopes to request, separated by commas, such as"
                            + " https://www.googleapis.com/auth/spreadsheets.readonly (see SheetsScopes). They apply to"
                            + " serviceAccountKey and to the Application Default Credentials; with clientId and"
                            + " clientSecret the scopes are those granted with the refresh token, and this option is"
                            + " not used. No scopes are requested by default.")
    private String scopes;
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
    @UriParam(description = "The maximum number of rows (or columns, by majorDimension) kept of each range: the"
                            + " values after it are dropped from the ValueRange, or with splitResults, no message is"
                            + " sent for them. Only used when range is set. The default 0 means no limit.")
    private int maxResults;
    @UriParam(description = "The ranges whose values each poll gets, in A1 notation and separated by commas, such as"
                            + " Sheet1!A1:C10. When not set, each poll gets the whole spreadsheet instead.")
    private String range;
    @UriParam(description = "Whether the spreadsheet that a poll gets includes the grid data: the cells of each sheet"
                            + " with their values and formats. Only used when range is not set.")
    private boolean includeGridData;
    @UriParam(description = "Whether to send one message per row (or column, by majorDimension) of each range, with the"
                            + " List of its values as body, instead of one message per range with its ValueRange. Only"
                            + " used when range is set.")
    private boolean splitResults;
    @UriParam(enums = "ROWS,COLUMNS,DIMENSION_UNSPECIFIED", defaultValue = "ROWS",
              description = "Whether the values of a range are grouped by rows (ROWS) or by columns (COLUMNS). Only used"
                            + " when range is set.")
    private String majorDimension = "ROWS";
    @UriParam(enums = "FORMATTED_VALUE,UNFORMATTED_VALUE,FORMULA", defaultValue = "FORMATTED_VALUE",
              description = "How the values of a range are rendered: FORMATTED_VALUE as calculated and formatted by the"
                            + " format of the cell, UNFORMATTED_VALUE as calculated but not formatted, FORMULA as the"
                            + " formula of the cell (not calculated). Only used when range is set.")
    private String valueRenderOption = "FORMATTED_VALUE";
    /* Service account */
    @UriParam(label = "security",
              description = "The JSON key file of a service account, used when clientId and clientSecret are not set."
                            + " It is loaded from the classpath by default; use a prefix such as file: for another"
                            + " location.")
    private String serviceAccountKey;
    @UriParam(description = "The email address of the user that the service account impersonates, with domain-wide"
                            + " delegation. Used only with serviceAccountKey.")
    private String delegate;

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
     * The OAuth 2.0 scopes to request, separated by commas, such as
     * https://www.googleapis.com/auth/spreadsheets.readonly (see SheetsScopes). They apply to serviceAccountKey and to
     * the Application Default Credentials; with clientId and clientSecret the scopes are those granted with the refresh
     * token, and this option is not used. No scopes are requested by default.
     */
    public void setScopes(String scopes) {
        this.scopes = scopes;
    }

    public String getSpreadsheetId() {
        return spreadsheetId;
    }

    /**
     * The ID of the spreadsheet to poll, as found in the URL of the spreadsheet.
     */
    public void setSpreadsheetId(String spreadsheetId) {
        this.spreadsheetId = spreadsheetId;
    }

    public int getMaxResults() {
        return maxResults;
    }

    /**
     * The maximum number of rows (or columns, by majorDimension) kept of each range: the values after it are dropped
     * from the ValueRange, or with splitResults, no message is sent for them. Only used when range is set. The default
     * 0 means no limit.
     */
    public void setMaxResults(int maxResults) {
        this.maxResults = maxResults;
    }

    public String getRange() {
        return range;
    }

    /**
     * The ranges whose values each poll gets, in A1 notation and separated by commas, such as Sheet1!A1:C10. When not
     * set, each poll gets the whole spreadsheet instead.
     */
    public void setRange(String range) {
        this.range = range;
    }

    public String getMajorDimension() {
        return majorDimension;
    }

    /**
     * Whether the values of a range are grouped by rows (ROWS) or by columns (COLUMNS). Only used when range is set.
     */
    public void setMajorDimension(String majorDimension) {
        this.majorDimension = majorDimension;
    }

    public String getValueRenderOption() {
        return valueRenderOption;
    }

    /**
     * How the values of a range are rendered: FORMATTED_VALUE as calculated and formatted by the format of the cell,
     * UNFORMATTED_VALUE as calculated but not formatted, FORMULA as the formula of the cell (not calculated). Only used
     * when range is set.
     */
    public void setValueRenderOption(String valueRenderOption) {
        this.valueRenderOption = valueRenderOption;
    }

    public boolean isIncludeGridData() {
        return includeGridData;
    }

    /**
     * Whether the spreadsheet that a poll gets includes the grid data: the cells of each sheet with their values and
     * formats. Only used when range is not set.
     */
    public void setIncludeGridData(boolean includeGridData) {
        this.includeGridData = includeGridData;
    }

    public boolean isSplitResults() {
        return splitResults;
    }

    /**
     * Whether to send one message per row (or column, by majorDimension) of each range, with the List of its values as
     * body, instead of one message per range with its ValueRange. Only used when range is set.
     */
    public void setSplitResults(boolean splitResults) {
        this.splitResults = splitResults;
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

    // *************************************************
    //
    // *************************************************

    public GoogleSheetsStreamConfiguration copy() {
        try {
            return (GoogleSheetsStreamConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

}
