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
 * Configuration for access to AWS Secret.
 *
 * @since 3.16
 */
public class AwsVaultConfiguration extends VaultConfiguration {

    @Metadata(security = "secret", description = "The AWS access key")
    private @Nullable String accessKey;

    @Metadata(security = "secret", description = "The AWS secret key")
    private @Nullable String secretKey;

    @Metadata(required = true, description = "The AWS region")
    private @Nullable String region;

    @Metadata(description = "Whether to authenticate with the default credentials provider chain of the AWS SDK (such as"
                            + " environment variables, Java system properties, the shared credentials and config files, or"
                            + " container and instance credentials), when accessKey and secretKey are not set. Requires"
                            + " region.")
    private boolean defaultCredentialsProvider;

    @Metadata(description = "Whether to authenticate with the credentials of the profile in profileName, from the AWS shared"
                            + " credentials and config files, when accessKey and secretKey are not set and"
                            + " defaultCredentialsProvider is not enabled.")
    private boolean profileCredentialsProvider;

    @Metadata(description = "The name of the profile in the AWS shared credentials and config files, for"
                            + " profileCredentialsProvider.")
    private @Nullable String profileName;

    @Metadata(description = "Whether to reload the CamelContext when a secret is updated in AWS Secrets Manager (a"
                            + " PutSecretValue or UpdateSecret event). Camel looks the events up in AWS CloudTrail every"
                            + " refreshPeriod, or reads them from the Amazon SQS queue when useSqsNotification is enabled.")
    private boolean refreshEnabled;

    @Metadata(defaultValue = "30000",
              description = "The period (millis) between the checks of AWS CloudTrail, or of the Amazon SQS queue, for"
                            + " updated secrets.")
    private long refreshPeriod = 30000;

    @Metadata(defaultValue = "10",
              description = "Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.")
    private int refreshMaxReloadAttempts = 10;

    @Metadata(description = "The secrets whose updates trigger the reload, separated by comma: a secret matches when its"
                            + " name contains the value, or matches it as a wildcard or regular expression pattern. The"
                            + " secrets that the aws: property placeholders have read are checked as well.")
    private @Nullable String secrets;

    @Metadata(description = "Whether to read the secret update events from the Amazon SQS queue in sqsQueueUrl, instead of"
                            + " looking them up in AWS CloudTrail. This needs an Amazon EventBridge rule that sends the"
                            + " CloudTrail events of AWS Secrets Manager to the queue.")
    private boolean useSqsNotification;

    @Metadata(description = "The URL of the Amazon SQS queue to read the secret update events from, when useSqsNotification"
                            + " is enabled.")
    private @Nullable String sqsQueueUrl;

    @Metadata(description = "Whether to send the requests to uriEndpointOverride instead of the default endpoints of AWS:"
                            + " the requests to AWS Secrets Manager, and to AWS CloudTrail or Amazon SQS for the secret"
                            + " refresh.")
    private boolean overrideEndpoint;

    @Metadata(description = "The URI of the endpoint to send the requests to when overrideEndpoint is enabled, such as a"
                            + " local emulator of AWS.")
    private @Nullable String uriEndpointOverride;

    public @Nullable String getAccessKey() {
        return accessKey;
    }

    /**
     * The AWS access key
     */
    public void setAccessKey(@Nullable String accessKey) {
        this.accessKey = accessKey;
    }

    public @Nullable String getSecretKey() {
        return secretKey;
    }

    /**
     * The AWS secret key
     */
    public void setSecretKey(@Nullable String secretKey) {
        this.secretKey = secretKey;
    }

    public @Nullable String getRegion() {
        return region;
    }

    /**
     * The AWS region
     */
    public void setRegion(@Nullable String region) {
        this.region = region;
    }

    public boolean isDefaultCredentialsProvider() {
        return defaultCredentialsProvider;
    }

    /**
     * Whether to authenticate with the default credentials provider chain of the AWS SDK (such as environment
     * variables, Java system properties, the shared credentials and config files, or container and instance
     * credentials), when accessKey and secretKey are not set. Requires region.
     */
    public void setDefaultCredentialsProvider(boolean defaultCredentialsProvider) {
        this.defaultCredentialsProvider = defaultCredentialsProvider;
    }

    public boolean isProfileCredentialsProvider() {
        return profileCredentialsProvider;
    }

    /**
     * Whether to authenticate with the credentials of the profile in profileName, from the AWS shared credentials and
     * config files, when accessKey and secretKey are not set and defaultCredentialsProvider is not enabled.
     */
    public void setProfileCredentialsProvider(boolean profileCredentialsProvider) {
        this.profileCredentialsProvider = profileCredentialsProvider;
    }

    public @Nullable String getProfileName() {
        return profileName;
    }

    /**
     * The name of the profile in the AWS shared credentials and config files, for profileCredentialsProvider.
     */
    public void setProfileName(@Nullable String profileName) {
        this.profileName = profileName;
    }

    public boolean isRefreshEnabled() {
        return refreshEnabled;
    }

    /**
     * Whether to reload the CamelContext when a secret is updated in AWS Secrets Manager (a PutSecretValue or
     * UpdateSecret event). Camel looks the events up in AWS CloudTrail every refreshPeriod, or reads them from the
     * Amazon SQS queue when useSqsNotification is enabled.
     */
    public void setRefreshEnabled(boolean refreshEnabled) {
        this.refreshEnabled = refreshEnabled;
    }

    public long getRefreshPeriod() {
        return refreshPeriod;
    }

    /**
     * The period (millis) between the checks of AWS CloudTrail, or of the Amazon SQS queue, for updated secrets.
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
     * value, or matches it as a wildcard or regular expression pattern. The secrets that the aws: property placeholders
     * have read are checked as well.
     */
    public void setSecrets(@Nullable String secrets) {
        this.secrets = secrets;
    }

    public boolean isUseSqsNotification() {
        return useSqsNotification;
    }

    /**
     * Whether to read the secret update events from the Amazon SQS queue in sqsQueueUrl, instead of looking them up in
     * AWS CloudTrail. This needs an Amazon EventBridge rule that sends the CloudTrail events of AWS Secrets Manager to
     * the queue.
     */
    public void setUseSqsNotification(boolean useSqsNotification) {
        this.useSqsNotification = useSqsNotification;
    }

    public @Nullable String getSqsQueueUrl() {
        return sqsQueueUrl;
    }

    /**
     * The URL of the Amazon SQS queue to read the secret update events from, when useSqsNotification is enabled.
     */
    public void setSqsQueueUrl(@Nullable String sqsQueueUrl) {
        this.sqsQueueUrl = sqsQueueUrl;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether to send the requests to uriEndpointOverride instead of the default endpoints of AWS: the requests to AWS
     * Secrets Manager, and to AWS CloudTrail or Amazon SQS for the secret refresh.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public @Nullable String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI of the endpoint to send the requests to when overrideEndpoint is enabled, such as a local emulator of
     * AWS.
     */
    public void setUriEndpointOverride(@Nullable String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
    }
}
