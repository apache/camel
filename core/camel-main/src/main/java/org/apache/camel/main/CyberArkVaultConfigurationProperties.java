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
package org.apache.camel.main;

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.vault.CyberArkVaultConfiguration;

/**
 * Configuration for access to Cyberark Conjur Vault Secret.
 */
@Configurer(extended = true)
public class CyberArkVaultConfigurationProperties extends CyberArkVaultConfiguration implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    public CyberArkVaultConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    // getter and setters
    // --------------------------------------------------------------

    // these are inherited from the parent class

    // fluent builders
    // --------------------------------------------------------------

    /**
     * A Conjur access token to use as it is, instead of authenticating with apiKey or password. Camel cannot renew it
     * when it expires.
     */
    public CyberArkVaultConfigurationProperties withAuthToken(String authToken) {
        setAuthToken(authToken);
        return this;
    }

    /**
     * The Cyberark Conjur Vault instance url
     */
    public CyberArkVaultConfigurationProperties withUrl(String url) {
        setUrl(url);
        return this;
    }

    /**
     * The Cyberark Conjur Vault account
     */
    public CyberArkVaultConfigurationProperties withAccount(String account) {
        setAccount(account);
        return this;
    }

    /**
     * The Conjur login (user or host ID) to authenticate as, with apiKey or password.
     */
    public CyberArkVaultConfigurationProperties withUsername(String username) {
        setUsername(username);
        return this;
    }

    /**
     * The password of the login in username, used when neither authToken nor apiKey is set.
     */
    public CyberArkVaultConfigurationProperties withPassword(String password) {
        setPassword(password);
        return this;
    }

    /**
     * The API key of the login in username, used when authToken is not set. Camel authenticates again when its access
     * token expires.
     */
    public CyberArkVaultConfigurationProperties withApiKey(String apiKey) {
        setApiKey(apiKey);
        return this;
    }

    /**
     * The Cyberark Conjur Vault Verify SSL setting
     */
    public CyberArkVaultConfigurationProperties withVerifySSL(boolean verifySSL) {
        setVerifySsl(verifySSL);
        return this;
    }

    /**
     * The Cyberark Conjur Vault Certificate Path
     */
    public CyberArkVaultConfigurationProperties withCertificatePath(String certificatePath) {
        setCertificatePath(certificatePath);
        return this;
    }

    public CyberArkVaultConfigurationProperties withRefreshEnabled(boolean refreshEnabled) {
        setRefreshEnabled(refreshEnabled);
        return this;
    }

    public CyberArkVaultConfigurationProperties withRefreshPeriod(long refreshPeriod) {
        setRefreshPeriod(refreshPeriod);
        return this;
    }

    /**
     * Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.
     */
    public CyberArkVaultConfigurationProperties withRefreshMaxReloadAttempts(int refreshMaxReloadAttempts) {
        setRefreshMaxReloadAttempts(refreshMaxReloadAttempts);
        return this;
    }

    public CyberArkVaultConfigurationProperties withSecrets(String secrets) {
        setSecrets(secrets);
        return this;
    }

}
