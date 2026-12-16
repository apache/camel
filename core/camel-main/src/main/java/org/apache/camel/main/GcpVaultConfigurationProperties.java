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
import org.apache.camel.vault.GcpVaultConfiguration;

/**
 * Configuration for access to GCP Secret.
 */
@Configurer(extended = true)
public class GcpVaultConfigurationProperties extends GcpVaultConfiguration implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    public GcpVaultConfigurationProperties(MainConfigurationProperties parent) {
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
     * The JSON key file of the service account to authenticate with, loaded as a resource: from the classpath by
     * default, or from the file system with the file: prefix.
     */
    public GcpVaultConfigurationProperties withServiceAccountKey(String serviceAccountKey) {
        setServiceAccountKey(serviceAccountKey);
        return this;
    }

    /**
     * The GCP Project ID
     */
    public GcpVaultConfigurationProperties withProjectId(String projectId) {
        setProjectId(projectId);
        return this;
    }

    /**
     * Whether to authenticate with the Application Default Credentials of the Google Cloud client libraries, when
     * serviceAccountKey is not set. Requires projectId.
     */
    public GcpVaultConfigurationProperties withUseDefaultInstance(boolean useDefaultInstance) {
        setUseDefaultInstance(useDefaultInstance);
        return this;
    }

    /**
     * The name of the Google Cloud Pub/Sub subscription, in the project in projectId, that receives the Secret Manager
     * events, for the secret refresh.
     */
    public GcpVaultConfigurationProperties withSubscriptionName(String subscriptionName) {
        setSubscriptionName(subscriptionName);
        return this;
    }

    /**
     * Whether to reload the CamelContext when a secret is updated in Google Secret Manager (a SECRET_UPDATE or
     * SECRET_VERSION_ADD event). Camel receives the events from the Google Cloud Pub/Sub subscription in
     * subscriptionName.
     */
    public GcpVaultConfigurationProperties withRefreshEnabled(boolean refreshEnabled) {
        setRefreshEnabled(refreshEnabled);
        return this;
    }

    /**
     * The period (millis) between the checks that the Google Cloud Pub/Sub subscriber of the secret refresh is running;
     * Camel starts a new subscriber when it has failed. The events trigger the reload when they arrive.
     */
    public GcpVaultConfigurationProperties withRefreshPeriod(long refreshPeriod) {
        setRefreshPeriod(refreshPeriod);
        return this;
    }

    /**
     * Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.
     */
    public GcpVaultConfigurationProperties withRefreshMaxReloadAttempts(int refreshMaxReloadAttempts) {
        setRefreshMaxReloadAttempts(refreshMaxReloadAttempts);
        return this;
    }

    /**
     * The secrets whose updates trigger the reload, separated by comma: a secret matches when its name contains the
     * value, or matches it as a wildcard or regular expression pattern. The secrets that the gcp: property placeholders
     * have read are checked as well.
     */
    public GcpVaultConfigurationProperties withSecrets(String secrets) {
        setSecrets(secrets);
        return this;
    }

}
