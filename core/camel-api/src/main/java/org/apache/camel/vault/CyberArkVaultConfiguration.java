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
package org.apache.camel.vault;

import org.apache.camel.spi.Metadata;
import org.jspecify.annotations.Nullable;

/**
 * Configuration for access to CyberArk Conjur Vault.
 *
 * @since 4.17
 */
public class CyberArkVaultConfiguration extends VaultConfiguration {

    @Metadata(required = true, description = "The CyberArk Conjur instance URL")
    private @Nullable String url;

    @Metadata(required = true, description = "The CyberArk Conjur account name")
    private @Nullable String account;

    @Metadata(security = "secret",
              description = "The Conjur login (user or host ID) to authenticate as, with apiKey or password.")
    private @Nullable String username;

    @Metadata(security = "secret",
              description = "The password of the login in username, used when neither authToken nor apiKey is set.")
    private @Nullable String password;

    @Metadata(security = "secret",
              description = "The API key of the login in username, used when authToken is not set. Camel authenticates again"
                            + " when its access token expires.")
    private @Nullable String apiKey;

    @Metadata(security = "secret",
              description = "A Conjur access token to use as it is, instead of authenticating with apiKey or password. Camel"
                            + " cannot renew it when it expires.")
    private @Nullable String authToken;

    @Metadata(defaultValue = "true", security = "insecure:ssl", insecureValue = "false",
              description = "Whether to verify SSL certificates")
    private boolean verifySsl = true;

    @Metadata(description = "Path of a file with the SSL certificate to trust when connecting to CyberArk Conjur, in PEM or"
                            + " DER format: a path of the file system, or a resource with the file: or classpath: prefix."
                            + " Other prefixes, such as http:, are not supported.")
    private @Nullable String certificatePath;

    @Metadata(description = "Whether to poll CyberArk Conjur for changes to the latest versions of secrets used by"
                            + " cyberark: placeholders.")
    private boolean refreshEnabled;

    @Metadata(defaultValue = "60000",
              description = "Poll period in milliseconds for checking the fingerprints of tracked"
                            + " CyberArk Conjur secrets.")
    private long refreshPeriod = 60000;

    @Metadata(defaultValue = "10",
              description = "Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.")
    private int refreshMaxReloadAttempts = 10;

    @Metadata(description = "Optional comma-separated secret-name filters. Only the latest (unversioned) values"
                            + " resolved through cyberark: placeholders are polled; this option filters which"
                            + " resolved names can trigger a reload.")
    private @Nullable String secrets;

    public @Nullable String getUrl() {
        return url;
    }

    /**
     * The CyberArk Conjur instance URL
     */
    public void setUrl(@Nullable String url) {
        this.url = url;
    }

    public @Nullable String getAccount() {
        return account;
    }

    /**
     * The CyberArk Conjur account name
     */
    public void setAccount(@Nullable String account) {
        this.account = account;
    }

    public @Nullable String getUsername() {
        return username;
    }

    /**
     * The Conjur login (user or host ID) to authenticate as, with apiKey or password.
     */
    public void setUsername(@Nullable String username) {
        this.username = username;
    }

    public @Nullable String getPassword() {
        return password;
    }

    /**
     * The password of the login in username, used when neither authToken nor apiKey is set.
     */
    public void setPassword(@Nullable String password) {
        this.password = password;
    }

    public @Nullable String getApiKey() {
        return apiKey;
    }

    /**
     * The API key of the login in username, used when authToken is not set. Camel authenticates again when its access
     * token expires.
     */
    public void setApiKey(@Nullable String apiKey) {
        this.apiKey = apiKey;
    }

    public @Nullable String getAuthToken() {
        return authToken;
    }

    /**
     * A Conjur access token to use as it is, instead of authenticating with apiKey or password. Camel cannot renew it
     * when it expires.
     */
    public void setAuthToken(@Nullable String authToken) {
        this.authToken = authToken;
    }

    public boolean isVerifySsl() {
        return verifySsl;
    }

    /**
     * Whether to verify SSL certificates
     */
    public void setVerifySsl(boolean verifySsl) {
        this.verifySsl = verifySsl;
    }

    public @Nullable String getCertificatePath() {
        return certificatePath;
    }

    /**
     * Path of a file with the SSL certificate to trust when connecting to CyberArk Conjur, in PEM or DER format: a path
     * of the file system, or a resource with the file: or classpath: prefix. Other prefixes, such as http:, are not
     * supported.
     */
    public void setCertificatePath(@Nullable String certificatePath) {
        this.certificatePath = certificatePath;
    }

    /**
     * @since 4.25
     */
    public boolean isRefreshEnabled() {
        return refreshEnabled;
    }

    /**
     * Whether to poll CyberArk Conjur for changes to the latest versions of secrets used by cyberark: placeholders.
     *
     * @since 4.25
     */
    public void setRefreshEnabled(boolean refreshEnabled) {
        this.refreshEnabled = refreshEnabled;
    }

    /**
     * @since 4.25
     */
    public long getRefreshPeriod() {
        return refreshPeriod;
    }

    /**
     * Poll period in milliseconds for checking the fingerprints of tracked CyberArk Conjur secrets.
     *
     * @since 4.25
     */
    public void setRefreshPeriod(long refreshPeriod) {
        if (refreshPeriod <= 0) {
            throw new IllegalArgumentException("refreshPeriod must be greater than zero");
        }
        this.refreshPeriod = refreshPeriod;
    }

    /**
     * @since 4.25
     */
    public int getRefreshMaxReloadAttempts() {
        return refreshMaxReloadAttempts;
    }

    /**
     * Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.
     *
     * @since 4.25
     */
    public void setRefreshMaxReloadAttempts(int refreshMaxReloadAttempts) {
        if (refreshMaxReloadAttempts < 1) {
            throw new IllegalArgumentException("refreshMaxReloadAttempts must be greater than zero");
        }
        this.refreshMaxReloadAttempts = refreshMaxReloadAttempts;
    }

    public @Nullable String getSecrets() {
        return secrets;
    }

    /**
     * Optional comma-separated secret-name filters. Only the latest (unversioned) values resolved through cyberark:
     * placeholders are polled; this option filters which resolved names can trigger a reload.
     */
    public void setSecrets(@Nullable String secrets) {
        this.secrets = secrets;
    }
}
