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
import org.apache.camel.vault.AwsVaultConfiguration;

/**
 * Configuration for access to AWS Secret.
 */
@Configurer(extended = true)
public class AwsVaultConfigurationProperties extends AwsVaultConfiguration implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    public AwsVaultConfigurationProperties(MainConfigurationProperties parent) {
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
     * The AWS access key
     */
    public AwsVaultConfigurationProperties withAccessKey(String accessKey) {
        setAccessKey(accessKey);
        return this;
    }

    /**
     * The AWS secret key
     */
    public AwsVaultConfigurationProperties withSecretKey(String secretKey) {
        setSecretKey(secretKey);
        return this;
    }

    /**
     * The AWS region
     */
    public AwsVaultConfigurationProperties withRegion(String region) {
        setRegion(region);
        return this;
    }

    /**
     * Whether to authenticate with the default credentials provider chain of the AWS SDK (such as environment
     * variables, Java system properties, the shared credentials and config files, or container and instance
     * credentials), when accessKey and secretKey are not set. Requires region.
     */
    public AwsVaultConfigurationProperties withDefaultCredentialsProvider(boolean defaultCredentialsProvider) {
        setDefaultCredentialsProvider(defaultCredentialsProvider);
        return this;
    }

    /**
     * Whether to authenticate with the credentials of the profile in profileName, from the AWS shared credentials and
     * config files, when accessKey and secretKey are not set and defaultCredentialsProvider is not enabled.
     */
    public AwsVaultConfigurationProperties withProfileCredentialsProvider(boolean profileCredentialsProvider) {
        setProfileCredentialsProvider(profileCredentialsProvider);
        return this;
    }

    /**
     * The name of the profile in the AWS shared credentials and config files, for profileCredentialsProvider.
     */
    public AwsVaultConfigurationProperties withProfileName(String profileName) {
        setProfileName(profileName);
        return this;
    }

    /**
     * Whether to reload the CamelContext when a secret is updated in AWS Secrets Manager (a PutSecretValue or
     * UpdateSecret event). Camel looks the events up in AWS CloudTrail every refreshPeriod, or reads them from the
     * Amazon SQS queue when useSqsNotification is enabled.
     */
    public AwsVaultConfigurationProperties withRefreshEnabled(boolean refreshEnabled) {
        setRefreshEnabled(refreshEnabled);
        return this;
    }

    /**
     * The period (millis) between the checks of AWS CloudTrail, or of the Amazon SQS queue, for updated secrets.
     */
    public AwsVaultConfigurationProperties withRefreshPeriod(long refreshPeriod) {
        setRefreshPeriod(refreshPeriod);
        return this;
    }

    /**
     * Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.
     */
    public AwsVaultConfigurationProperties withRefreshMaxReloadAttempts(int refreshMaxReloadAttempts) {
        setRefreshMaxReloadAttempts(refreshMaxReloadAttempts);
        return this;
    }

    /**
     * The secrets whose updates trigger the reload, separated by comma: a secret matches when its name contains the
     * value, or matches it as a wildcard or regular expression pattern. The secrets that the aws: property placeholders
     * have read are checked as well.
     */
    public AwsVaultConfigurationProperties withSecrets(String secrets) {
        setSecrets(secrets);
        return this;
    }

    /**
     * Whether to read the secret update events from the Amazon SQS queue in sqsQueueUrl, instead of looking them up in
     * AWS CloudTrail. This needs an Amazon EventBridge rule that sends the CloudTrail events of AWS Secrets Manager to
     * the queue.
     */
    public AwsVaultConfigurationProperties withUseSqsNotification(boolean useSqsNotification) {
        setUseSqsNotification(useSqsNotification);
        return this;
    }

    /**
     * The URL of the Amazon SQS queue to read the secret update events from, when useSqsNotification is enabled.
     */
    public AwsVaultConfigurationProperties withSqsQueueName(String sqsQueueUrl) {
        setSqsQueueUrl(sqsQueueUrl);
        return this;
    }

    /**
     * Whether to send the requests to uriEndpointOverride instead of the default endpoints of AWS: the requests to AWS
     * Secrets Manager, and to AWS CloudTrail or Amazon SQS for the secret refresh.
     */
    public AwsVaultConfigurationProperties isOverrideEndpoint(boolean overrideEndpoint) {
        setOverrideEndpoint(overrideEndpoint);
        return this;
    }

    /**
     * The URI of the endpoint to send the requests to when overrideEndpoint is enabled, such as a local emulator of
     * AWS.
     */
    public AwsVaultConfigurationProperties withUriEndpointOverride(String uriEndpointOverride) {
        setUriEndpointOverride(uriEndpointOverride);
        return this;
    }

}
