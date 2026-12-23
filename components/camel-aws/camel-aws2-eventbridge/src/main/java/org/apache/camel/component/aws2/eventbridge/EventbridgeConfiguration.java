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
package org.apache.camel.component.aws2.eventbridge;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;

@UriParams
public class EventbridgeConfiguration implements Cloneable, AwsCommonConfiguration {

    private String eventbusName = "default";
    @UriParam(description = "To use a custom software.amazon.awssdk.services.eventbridge.EventBridgeClient, which is"
                            + " autowired when the registry has a single one. When this option is set, the EventBridge client"
                            + " does not use the credentials, region, proxy, endpoint override and trustAllCertificates"
                            + " options, but the consumer still uses them for its SQS client. The SQS client takes the region"
                            + " and the credentials of this client when the region option and the credentials options are not"
                            + " set. The endpoint does not close a client that is set or autowired.")
    @Metadata(label = "advanced", autowired = true)
    private EventBridgeClient eventbridgeClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless eventbridgeClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless eventbridgeClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(description = "The operation that the producer performs. The CamelAwsEventbridgeOperation header replaces this"
                            + " option.")
    @Metadata(required = true, defaultValue = "putRule")
    private EventbridgeOperations operation = EventbridgeOperations.putRule;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol of the proxy that the EventBridge client, and the SQS client of the consumer,"
                            + " use. It is used only when the proxyHost and proxyPort options are both set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the EventBridge client, and the SQS client of the consumer,"
                            + " use. The clients use a proxy only when the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the EventBridge client, and the SQS client of the consumer, use."
                            + " The clients use a proxy only when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The ID of the AWS region of EventBridge, in lower case, for example eu-west-1 (the value of"
                            + " Region.EU_WEST_1.id()). The SQS client of the consumer uses this region too. If not set, the"
                            + " AWS SDK resolves the region itself, for example from the AWS_REGION environment variable.")
    private String region;
    @UriParam(description = "Whether the body is the request of the AWS SDK for the operation, such as a PutRuleRequest for"
                            + " putRule or a PutEventsRequest for putEvent. If true, the producer sends that request as it"
                            + " is, without the event bus of the endpoint, the eventPatternFile option or the headers, and a"
                            + " body of another type fails. If false, the producer builds the request from the event bus of"
                            + " the endpoint, the options and the headers.")
    private boolean pojoRequest;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the EventBridge client, and the SQS client of the consumer, accept any TLS certificate"
                            + " of the server without checking it. It applies whether or not the endpoint is overridden. Use"
                            + " it only for tests, for example with a local emulator.")
    private boolean trustAllCertificates;
    @UriParam(description = "The location of a JSON file with the event pattern of the rule, for the putRule operation,"
                            + " which reads the file on every call. It is loaded from the classpath by default; use the"
                            + " prefix file: or http: to load it from another location. The CamelAwsEventbridgeEventPattern"
                            + " header replaces it, and putRule fails when neither is set.")
    @Metadata(supportFileReference = true)
    private String eventPatternFile;
    @UriParam(description = "Whether the EventBridge client sends the requests to the URI of the uriEndpointOverride option"
                            + " instead of the EventBridge endpoint of the region. The SQS client of the consumer then sends"
                            + " its requests to the URI of the sqsUriEndpointOverride option, or to the URI of"
                            + " uriEndpointOverride when sqsUriEndpointOverride is not set. It has no effect when neither"
                            + " URI is set.")
    private boolean overrideEndpoint;
    @UriParam(description = "The URI that the EventBridge client sends the requests to, for example http://localhost:4566"
                            + " for a local emulator. The SQS client of the consumer uses it too, so it must serve SQS as"
                            + " well, unless the sqsUriEndpointOverride option is set. It is used only when overrideEndpoint"
                            + " is true.")
    private String uriEndpointOverride;
    @UriParam(label = "consumer,advanced",
              description = "The URI that the SQS client of the consumer sends the requests to, instead of the URI of the"
                            + " uriEndpointOverride option. Set it when the EventBridge endpoint does not serve SQS, for"
                            + " example with a private endpoint (VPC endpoint) of EventBridge, which needs the private"
                            + " endpoint of SQS for the SQS client. It is used only when overrideEndpoint is true. If not"
                            + " set, the SQS client uses the URI of uriEndpointOverride.")
    private String sqsUriEndpointOverride;
    @UriParam(label = "security",
              description = "Whether to load the credentials with the default credentials provider chain of the AWS SDK,"
                            + " which looks in system properties, environment variables, the shared credentials and config"
                            + " files, and the container or instance role. It takes precedence over the other credentials"
                            + " options.")
    private boolean useDefaultCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether to load the credentials from a profile of the AWS shared credentials and config files,"
                            + " the one of the profileCredentialsName option. It is not used when useDefaultCredentialsProvider"
                            + " is true, and it takes precedence over the session and static credentials.")
    private boolean useProfileCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether to use temporary credentials made of the accessKey, secretKey and sessionToken options,"
                            + " for example those of an assumed IAM role. It is not used when useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true.")
    private boolean useSessionCredentials;
    @UriParam(label = "security",
              description = "The name of the profile in the AWS shared credentials and config files, used when"
                            + " useProfileCredentialsProvider is true. If not set, the AWS SDK uses its default profile, which"
                            + " the AWS_PROFILE environment variable can change.")
    private String profileCredentialsName;
    @UriParam(label = "consumer",
              description = "The name of the rule, on the event bus of the endpoint, whose events the consumer receives:"
                            + " the consumer adds its SQS queue as a target of the rule, so the event pattern of the rule"
                            + " selects the events. The rule must exist. Required for the consumer; the producer takes the"
                            + " rule name from the CamelAwsEventbridgeRuleName header instead.")
    private String ruleName;
    @UriParam(label = "consumer",
              description = "The URL of an existing SQS queue that the consumer adds as a target of the rule and receives"
                            + " the events from, instead of creating a queue. The consumer does not change the access policy"
                            + " of the queue, which must allow EventBridge (events.amazonaws.com) to send messages to it. The"
                            + " target stays on the rule on shutdown, so the queue keeps collecting the events. If set,"
                            + " autoCreateQueue is not used.")
    private String queueUrl;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer creates an SQS queue when it starts, if queueUrl is not set, with an"
                            + " access policy that lets only the rule send messages to it, and adds the queue as a target of"
                            + " the rule. If false, queueUrl is required.")
    private boolean autoCreateQueue = true;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to delete the auto-created SQS queue and remove the EventBridge target on shutdown. "
                            + "When false, the queue and its target are kept, so the queue collects the events while the "
                            + "consumer is stopped, and the queue name is derived from the event bus and the rule name, "
                            + "so the next start reuses the queue.")
    private boolean deleteQueueOnShutdown = true;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "The maximum number of messages that one poll receives from the SQS queue, from 1 to 10. SQS"
                            + " rejects a value out of this range, which fails every poll.")
    private int maxMessagesPerPoll = 10;
    @UriParam(label = "consumer", defaultValue = "20",
              description = "How long, in seconds, a poll waits for a message to arrive in an empty SQS queue (long"
                            + " polling), from 0 to 20. The poll returns as soon as a message is available, and 0 returns at"
                            + " once (short polling).")
    private int waitTimeSeconds = 20;
    @UriParam(label = "consumer", defaultValue = "30",
              description = "How long, in seconds, the messages that a poll receives stay hidden from other receive"
                            + " requests, from 0 to 43200 (12 hours). The consumer deletes a message when its exchange"
                            + " completes. A message whose exchange fails, or is not done within this time, becomes visible"
                            + " again and is received again.")
    private int visibilityTimeout = 30;

    public EventBridgeClient getEventbridgeClient() {
        return eventbridgeClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.eventbridge.EventBridgeClient, which is autowired when the
     * registry has a single one. When this option is set, the EventBridge client does not use the credentials, region,
     * proxy, endpoint override and trustAllCertificates options, but the consumer still uses them for its SQS client.
     * The SQS client takes the region and the credentials of this client when the region option and the credentials
     * options are not set. The endpoint does not close a client that is set or autowired.
     */
    public void setEventbridgeClient(EventBridgeClient eventbridgeClient) {
        this.eventbridgeClient = eventbridgeClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless eventbridgeClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
     * also required when useSessionCredentials is true.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key of the AWS credentials, used together with the accessKey option. The endpoint requires it,
     * unless eventbridgeClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
     * also required when useSessionCredentials is true.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    /**
     * The session token of temporary AWS credentials, for example of an assumed IAM role. It is used only when
     * useSessionCredentials is true, together with the accessKey and secretKey options. All three are then required: if
     * one of the three is missing, creating the client fails.
     */
    public void setSessionToken(String sessionToken) {
        this.sessionToken = sessionToken;
    }

    public EventbridgeOperations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsEventbridgeOperation header replaces this option.
     */
    public void setOperation(EventbridgeOperations operation) {
        this.operation = operation;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol of the proxy that the EventBridge client, and the SQS client of the consumer, use. It is used only
     * when the proxyHost and proxyPort options are both set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the EventBridge client, and the SQS client of the consumer, use. The clients use
     * a proxy only when the proxyPort option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the EventBridge client, and the SQS client of the consumer, use. The clients use a
     * proxy only when the proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The ID of the AWS region of EventBridge, in lower case, for example eu-west-1 (the value of
     * Region.EU_WEST_1.id()). The SQS client of the consumer uses this region too. If not set, the AWS SDK resolves the
     * region itself, for example from the AWS_REGION environment variable.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the body is the request of the AWS SDK for the operation, such as a PutRuleRequest for putRule or a
     * PutEventsRequest for putEvent. If true, the producer sends that request as it is, without the event bus of the
     * endpoint, the eventPatternFile option or the headers, and a body of another type fails. If false, the producer
     * builds the request from the event bus of the endpoint, the options and the headers.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the EventBridge client, and the SQS client of the consumer, accept any TLS certificate of the server
     * without checking it. It applies whether or not the endpoint is overridden. Use it only for tests, for example
     * with a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public String getEventPatternFile() {
        return eventPatternFile;
    }

    /**
     * The location of a JSON file with the event pattern of the rule, for the putRule operation, which reads the file
     * on every call. It is loaded from the classpath by default; use the prefix file: or http: to load it from another
     * location. The CamelAwsEventbridgeEventPattern header replaces it, and putRule fails when neither is set.
     */
    public void setEventPatternFile(String eventPatternFile) {
        this.eventPatternFile = eventPatternFile;
    }

    public String getEventbusName() {
        return eventbusName;
    }

    public void setEventbusName(String eventbusName) {
        this.eventbusName = eventbusName;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether the EventBridge client sends the requests to the URI of the uriEndpointOverride option instead of the
     * EventBridge endpoint of the region. The SQS client of the consumer then sends its requests to the URI of the
     * sqsUriEndpointOverride option, or to the URI of uriEndpointOverride when sqsUriEndpointOverride is not set. It
     * has no effect when neither URI is set.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI that the EventBridge client sends the requests to, for example http://localhost:4566 for a local
     * emulator. The SQS client of the consumer uses it too, so it must serve SQS as well, unless the
     * sqsUriEndpointOverride option is set. It is used only when overrideEndpoint is true.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
    }

    public String getSqsUriEndpointOverride() {
        return sqsUriEndpointOverride;
    }

    /**
     * The URI that the SQS client of the consumer sends the requests to, instead of the URI of the uriEndpointOverride
     * option. Set it when the EventBridge endpoint does not serve SQS, for example with a private endpoint (VPC
     * endpoint) of EventBridge, which needs the private endpoint of SQS for the SQS client. It is used only when
     * overrideEndpoint is true. If not set, the SQS client uses the URI of uriEndpointOverride.
     */
    public void setSqsUriEndpointOverride(String sqsUriEndpointOverride) {
        this.sqsUriEndpointOverride = sqsUriEndpointOverride;
    }

    /**
     * Whether to load the credentials with the default credentials provider chain of the AWS SDK, which looks in system
     * properties, environment variables, the shared credentials and config files, and the container or instance role.
     * It takes precedence over the other credentials options.
     */
    public void setUseDefaultCredentialsProvider(Boolean useDefaultCredentialsProvider) {
        this.useDefaultCredentialsProvider = useDefaultCredentialsProvider;
    }

    public boolean isUseDefaultCredentialsProvider() {
        return useDefaultCredentialsProvider;
    }

    public boolean isUseProfileCredentialsProvider() {
        return useProfileCredentialsProvider;
    }

    /**
     * Whether to load the credentials from a profile of the AWS shared credentials and config files, the one of the
     * profileCredentialsName option. It is not used when useDefaultCredentialsProvider is true, and it takes precedence
     * over the session and static credentials.
     */
    public void setUseProfileCredentialsProvider(boolean useProfileCredentialsProvider) {
        this.useProfileCredentialsProvider = useProfileCredentialsProvider;
    }

    public boolean isUseSessionCredentials() {
        return useSessionCredentials;
    }

    /**
     * Whether to use temporary credentials made of the accessKey, secretKey and sessionToken options, for example those
     * of an assumed IAM role. It is not used when useDefaultCredentialsProvider or useProfileCredentialsProvider is
     * true.
     */
    public void setUseSessionCredentials(boolean useSessionCredentials) {
        this.useSessionCredentials = useSessionCredentials;
    }

    public String getProfileCredentialsName() {
        return profileCredentialsName;
    }

    /**
     * The name of the profile in the AWS shared credentials and config files, used when useProfileCredentialsProvider
     * is true. If not set, the AWS SDK uses its default profile, which the AWS_PROFILE environment variable can change.
     */
    public void setProfileCredentialsName(String profileCredentialsName) {
        this.profileCredentialsName = profileCredentialsName;
    }

    public String getRuleName() {
        return ruleName;
    }

    /**
     * The name of the rule, on the event bus of the endpoint, whose events the consumer receives: the consumer adds its
     * SQS queue as a target of the rule, so the event pattern of the rule selects the events. The rule must exist.
     * Required for the consumer; the producer takes the rule name from the CamelAwsEventbridgeRuleName header instead.
     */
    public void setRuleName(String ruleName) {
        this.ruleName = ruleName;
    }

    public String getQueueUrl() {
        return queueUrl;
    }

    /**
     * The URL of an existing SQS queue that the consumer adds as a target of the rule and receives the events from,
     * instead of creating a queue. The consumer does not change the access policy of the queue, which must allow
     * EventBridge (events.amazonaws.com) to send messages to it. The target stays on the rule on shutdown, so the queue
     * keeps collecting the events. If set, autoCreateQueue is not used.
     */
    public void setQueueUrl(String queueUrl) {
        this.queueUrl = queueUrl;
    }

    public boolean isAutoCreateQueue() {
        return autoCreateQueue;
    }

    /**
     * Whether the consumer creates an SQS queue when it starts, if queueUrl is not set, with an access policy that lets
     * only the rule send messages to it, and adds the queue as a target of the rule. If false, queueUrl is required.
     */
    public void setAutoCreateQueue(boolean autoCreateQueue) {
        this.autoCreateQueue = autoCreateQueue;
    }

    public boolean isDeleteQueueOnShutdown() {
        return deleteQueueOnShutdown;
    }

    /**
     * Whether to delete the auto-created SQS queue and remove the EventBridge target on shutdown. When false, the queue
     * and its target are kept, so the queue collects the events while the consumer is stopped, and the queue name is
     * derived from the event bus and the rule name, so the next start reuses the queue.
     */
    public void setDeleteQueueOnShutdown(boolean deleteQueueOnShutdown) {
        this.deleteQueueOnShutdown = deleteQueueOnShutdown;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of messages that one poll receives from the SQS queue, from 1 to 10. SQS rejects a value out
     * of this range, which fails every poll.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public int getWaitTimeSeconds() {
        return waitTimeSeconds;
    }

    /**
     * How long, in seconds, a poll waits for a message to arrive in an empty SQS queue (long polling), from 0 to 20.
     * The poll returns as soon as a message is available, and 0 returns at once (short polling).
     */
    public void setWaitTimeSeconds(int waitTimeSeconds) {
        this.waitTimeSeconds = waitTimeSeconds;
    }

    public int getVisibilityTimeout() {
        return visibilityTimeout;
    }

    /**
     * How long, in seconds, the messages that a poll receives stay hidden from other receive requests, from 0 to 43200
     * (12 hours). The consumer deletes a message when its exchange completes. A message whose exchange fails, or is not
     * done within this time, becomes visible again and is received again.
     */
    public void setVisibilityTimeout(int visibilityTimeout) {
        this.visibilityTimeout = visibilityTimeout;
    }

    // *************************************************
    //
    // *************************************************

    public EventbridgeConfiguration copy() {
        try {
            return (EventbridgeConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
