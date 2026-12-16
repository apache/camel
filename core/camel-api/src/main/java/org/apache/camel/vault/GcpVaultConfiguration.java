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
 * Configuration for access to GCP Secret Manager.
 *
 * @since 3.16
 */
public class GcpVaultConfiguration extends VaultConfiguration {

    @Metadata(security = "secret",
              description = "The JSON key file of the service account to authenticate with, loaded as a resource: from the"
                            + " classpath by default, or from the file system with the file: prefix.")
    private @Nullable String serviceAccountKey;

    @Metadata(required = true, description = "The GCP Project ID")
    private @Nullable String projectId;

    @Metadata(description = "Whether to authenticate with the Application Default Credentials of the Google Cloud client"
                            + " libraries, when serviceAccountKey is not set. Requires projectId.")
    private boolean useDefaultInstance;

    @Metadata(description = "The name of the Google Cloud Pub/Sub subscription, in the project in projectId, that receives"
                            + " the Secret Manager events, for the secret refresh.")
    private @Nullable String subscriptionName;

    @Metadata(description = "Whether to reload the CamelContext when a secret is updated in Google Secret Manager (a"
                            + " SECRET_UPDATE or SECRET_VERSION_ADD event). Camel receives the events from the Google Cloud"
                            + " Pub/Sub subscription in subscriptionName.")
    private boolean refreshEnabled;

    @Metadata(defaultValue = "30000",
              description = "The period (millis) between the checks that the Google Cloud Pub/Sub subscriber of the secret"
                            + " refresh is running; Camel starts a new subscriber when it has failed. The events trigger the"
                            + " reload when they arrive.")
    private long refreshPeriod = 30000;

    @Metadata(defaultValue = "10",
              description = "Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.")
    private int refreshMaxReloadAttempts = 10;

    @Metadata(description = "The secrets whose updates trigger the reload, separated by comma: a secret matches when its"
                            + " name contains the value, or matches it as a wildcard or regular expression pattern. The"
                            + " secrets that the gcp: property placeholders have read are checked as well.")
    private @Nullable String secrets;

    public @Nullable String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The JSON key file of the service account to authenticate with, loaded as a resource: from the classpath by
     * default, or from the file system with the file: prefix.
     */
    public void setServiceAccountKey(@Nullable String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    public @Nullable String getProjectId() {
        return projectId;
    }

    /**
     * The GCP Project ID
     */
    public void setProjectId(@Nullable String projectId) {
        this.projectId = projectId;
    }

    public boolean isUseDefaultInstance() {
        return useDefaultInstance;
    }

    /**
     * Whether to authenticate with the Application Default Credentials of the Google Cloud client libraries, when
     * serviceAccountKey is not set. Requires projectId.
     */
    public void setUseDefaultInstance(boolean useDefaultInstance) {
        this.useDefaultInstance = useDefaultInstance;
    }

    public @Nullable String getSubscriptionName() {
        return subscriptionName;
    }

    /**
     * The name of the Google Cloud Pub/Sub subscription, in the project in projectId, that receives the Secret Manager
     * events, for the secret refresh.
     */
    public void setSubscriptionName(@Nullable String subscriptionName) {
        this.subscriptionName = subscriptionName;
    }

    public boolean isRefreshEnabled() {
        return refreshEnabled;
    }

    /**
     * Whether to reload the CamelContext when a secret is updated in Google Secret Manager (a SECRET_UPDATE or
     * SECRET_VERSION_ADD event). Camel receives the events from the Google Cloud Pub/Sub subscription in
     * subscriptionName.
     */
    public void setRefreshEnabled(boolean refreshEnabled) {
        this.refreshEnabled = refreshEnabled;
    }

    public long getRefreshPeriod() {
        return refreshPeriod;
    }

    /**
     * The period (millis) between the checks that the Google Cloud Pub/Sub subscriber of the secret refresh is running;
     * Camel starts a new subscriber when it has failed. The events trigger the reload when they arrive.
     */
    public void setRefreshPeriod(long refreshPeriod) {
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
     * The secrets whose updates trigger the reload, separated by comma: a secret matches when its name contains the
     * value, or matches it as a wildcard or regular expression pattern. The secrets that the gcp: property placeholders
     * have read are checked as well.
     */
    public void setSecrets(@Nullable String secrets) {
        this.secrets = secrets;
    }
}
