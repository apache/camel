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
 * Configuration for access to IBM Secrets Manager Vault Secrets.
 *
 * @since 4.11
 */
public class IBMSecretsManagerVaultConfiguration extends VaultConfiguration {

    @Metadata(required = true, security = "secret",
              description = "The IBM Cloud API key that Camel authenticates to IBM Secrets Manager with, through IBM Cloud"
                            + " IAM.")
    private @Nullable String token;

    @Metadata(required = true, description = "Service URL to access IBM Secrets Manager vault")
    private @Nullable String serviceUrl;

    @Metadata(description = "Whether to reload the CamelContext when a secret is rotated in IBM Secrets Manager (a"
                            + " secret_rotated event). Camel receives the events from the IBM Event Streams topic in"
                            + " eventStreamTopic.")
    private boolean refreshEnabled;

    @Metadata(defaultValue = "30000",
              description = "The minimum period (millis) between retries of a failed IBM Event Streams secret refresh.")
    private long refreshPeriod = 30000;

    @Metadata(defaultValue = "10",
              description = "Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.")
    private int refreshMaxReloadAttempts = 10;

    @Metadata(description = "The secrets whose updates trigger the reload, separated by comma: a secret matches when its"
                            + " name contains the value, or matches it as a wildcard or regular expression pattern. The"
                            + " secrets that the ibm: property placeholders have read are checked as well.")
    private @Nullable String secrets;

    @Metadata(description = "The IBM Event Streams topic to consume the IBM Secrets Manager events from, for the secret"
                            + " refresh.")
    private @Nullable String eventStreamTopic;

    @Metadata(description = "The bootstrap servers of IBM Event Streams, separated by comma.")
    private @Nullable String eventStreamBootstrapServers;

    @Metadata(security = "secret",
              description = "The user name for the SASL PLAIN login to IBM Event Streams. When not set: token.")
    private @Nullable String eventStreamUsername;

    @Metadata(security = "secret",
              description = "The password for the SASL PLAIN login to IBM Event Streams, such as the API key of its service"
                            + " credentials.")
    private @Nullable String eventStreamPassword;

    @Metadata(description = "The consumer group ID of the IBM Event Streams consumer of the secret refresh.")
    private @Nullable String eventStreamGroupId;

    @Metadata(defaultValue = "3000",
              description = "The longest time (millis) that one poll of the IBM Event Streams consumer waits for events.")
    private long eventStreamConsumerPollTimeout = 3000;

    public @Nullable String getToken() {
        return token;
    }

    /**
     * The IBM Cloud API key that Camel authenticates to IBM Secrets Manager with, through IBM Cloud IAM.
     */
    public void setToken(@Nullable String token) {
        this.token = token;
    }

    public @Nullable String getServiceUrl() {
        return serviceUrl;
    }

    /**
     * Service URL to access IBM Secrets Manager vault
     */
    public void setServiceUrl(@Nullable String serviceUrl) {
        this.serviceUrl = serviceUrl;
    }

    public boolean isRefreshEnabled() {
        return refreshEnabled;
    }

    /**
     * Whether to reload the CamelContext when a secret is rotated in IBM Secrets Manager (a secret_rotated event).
     * Camel receives the events from the IBM Event Streams topic in eventStreamTopic.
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
     * The minimum period (millis) between retries of a failed IBM Event Streams secret refresh.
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
     * The secrets whose updates trigger the reload, separated by comma: a secret matches when its name contains the
     * value, or matches it as a wildcard or regular expression pattern. The secrets that the ibm: property placeholders
     * have read are checked as well.
     */
    public void setSecrets(@Nullable String secrets) {
        this.secrets = secrets;
    }

    public @Nullable String getEventStreamTopic() {
        return eventStreamTopic;
    }

    /**
     * The IBM Event Streams topic to consume the IBM Secrets Manager events from, for the secret refresh.
     */
    public void setEventStreamTopic(@Nullable String eventStreamTopic) {
        this.eventStreamTopic = eventStreamTopic;
    }

    public @Nullable String getEventStreamBootstrapServers() {
        return eventStreamBootstrapServers;
    }

    /**
     * The bootstrap servers of IBM Event Streams, separated by comma.
     */
    public void setEventStreamBootstrapServers(@Nullable String eventStreamBootstrapServers) {
        this.eventStreamBootstrapServers = eventStreamBootstrapServers;
    }

    public @Nullable String getEventStreamUsername() {
        return eventStreamUsername;
    }

    /**
     * The user name for the SASL PLAIN login to IBM Event Streams. When not set: token.
     */
    public void setEventStreamUsername(@Nullable String eventStreamUsername) {
        this.eventStreamUsername = eventStreamUsername;
    }

    public @Nullable String getEventStreamPassword() {
        return eventStreamPassword;
    }

    /**
     * The password for the SASL PLAIN login to IBM Event Streams, such as the API key of its service credentials.
     */
    public void setEventStreamPassword(@Nullable String eventStreamPassword) {
        this.eventStreamPassword = eventStreamPassword;
    }

    public @Nullable String getEventStreamGroupId() {
        return eventStreamGroupId;
    }

    /**
     * The consumer group ID of the IBM Event Streams consumer of the secret refresh.
     */
    public void setEventStreamGroupId(@Nullable String eventStreamGroupId) {
        this.eventStreamGroupId = eventStreamGroupId;
    }

    public long getEventStreamConsumerPollTimeout() {
        return eventStreamConsumerPollTimeout;
    }

    /**
     * The longest time (millis) that one poll of the IBM Event Streams consumer waits for events.
     */
    public void setEventStreamConsumerPollTimeout(long eventStreamConsumerPollTimeout) {
        this.eventStreamConsumerPollTimeout = eventStreamConsumerPollTimeout;
    }
}
