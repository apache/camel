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
package org.apache.camel.component.aws2.sqs;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.sqs.SqsClient;

@UriParams
public class Sqs2Configuration implements Cloneable, AwsCommonConfiguration {

    // common properties
    private String queueName;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.sqs.SqsClient, which is autowired when the"
                            + " registry has a single one. When this option is set, the credentials, region, proxy, endpoint"
                            + " override, amazonAWSHost and trustAllCertificates options are not used to create a client. The"
                            + " endpoint does not close a client that is set or autowired.")
    @Metadata(autowired = true)
    private SqsClient amazonSQSClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless amazonSQSClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless amazonSQSClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(defaultValue = "amazonaws.com",
              description = "The domain of Amazon SQS, to which the endpoint adds sqs and the region,"
                            + " as in sqs.eu-west-1.amazonaws.com, to build the queue URL when"
                            + " the region and queueOwnerAWSAccountId options are set. Any other value is a complete host"
                            + " name, for example of an SQS compatible server: the client then sends its requests to it, with"
                            + " the protocol of the protocol option, unless overrideEndpoint is true, and the queue URL is"
                            + " built with it.")
    private String amazonAWSHost = "amazonaws.com";
    @UriParam(security = "secret",
              description = "The ID of the AWS account that owns the queue, to use a queue of another account. When the"
                            + " region option is set too, the endpoint builds the queue URL from both without calling Amazon"
                            + " SQS; otherwise it looks the URL up with GetQueueUrl for this account. A queue ARN in the path"
                            + " sets this option.")
    private String queueOwnerAWSAccountId;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The AWS region of Amazon SQS, as a region ID such as eu-west-1, which is the value of"
                            + " Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is used."
                            + " When the queue is given as an ARN, its region replaces the region of the component, and this"
                            + " option on the endpoint replaces both.")
    private String region;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the HTTP client of Amazon SQS uses to connect to the proxy. It is used only"
                            + " when the proxyHost and proxyPort options are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the HTTP client of Amazon SQS connects through. The proxy is"
                            + " used only when the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the HTTP client of Amazon SQS connects through. The proxy is used"
                            + " only when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(description = "Whether the endpoint creates the queue when it starts and finds no queue with this name, with"
                            + " the queue attributes of the options of the queue group; a name that ends with .fifo creates a"
                            + " FIFO queue. The consumer also creates it when a receive request finds that it does not exist,"
                            + " and tries again 30 seconds later if it was deleted recently. The endpoint does not look for"
                            + " the queue at start when queueUrl is set, or when region and queueOwnerAWSAccountId are set,"
                            + " so it does not create it then.")
    private boolean autoCreateQueue;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the HTTP client of Amazon SQS trusts every TLS certificate without checking it. It"
                            + " applies to any endpoint, not only to an overridden one, so use it only for testing, for"
                            + " example against a local emulator.")
    private boolean trustAllCertificates;
    @UriParam(description = "Whether to send the requests to the URI of the uriEndpointOverride option instead of the"
                            + " endpoint of the region. It has no effect when uriEndpointOverride is not set.")
    private boolean overrideEndpoint;
    @UriParam(description = "The URI of the endpoint to use instead of the endpoint of the region, for example"
                            + " http://localhost:4566 for a local emulator. It is used only when overrideEndpoint is true.")
    private String uriEndpointOverride;
    @UriParam(label = "producer",
              description = "The delay in seconds, 0 to 900, before a sent message becomes visible to consumers. The"
                            + " producer sets it as the DelaySeconds of each message, and the CamelAwsSqsDelaySeconds header"
                            + " replaces it; it is not set for a FIFO queue, which supports only a delay of the queue. When"
                            + " delayQueue is true, the endpoint sets it as the DelaySeconds attribute of the queue instead.")
    private Integer delaySeconds;
    @UriParam(label = "advanced",
              description = "Whether the delaySeconds option sets the DelaySeconds attribute of the queue when the endpoint"
                            + " starts, which delays every message of the queue, instead of the delay of each sent message."
                            + " The CamelAwsSqsDelaySeconds header is not used then.")
    private boolean delayQueue;

    // consumer properties
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer deletes the message from the queue when its exchange completes"
                            + " successfully. A message whose exchange fails is not deleted, and Amazon SQS delivers it again"
                            + " when its visibility timeout runs out. When false, see deleteIfFiltered.")
    private boolean deleteAfterRead = true;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer deletes the message when its exchange completes successfully with the"
                            + " exchange property CamelAwsSqsDeleteFiltered set to true, for example by a Filter EIP that"
                            + " lets the message through. It applies only when deleteAfterRead is false, as the consumer"
                            + " otherwise deletes every message that completes successfully.")
    private boolean deleteIfFiltered = true;
    @UriParam(label = "consumer",
              description = "The visibility timeout in seconds, 0 to 43,200 (12 hours), that each receive request sets on"
                            + " the messages it returns, so that they are hidden from other receive requests. If not set, the"
                            + " VisibilityTimeout attribute of the queue applies, see defaultVisibilityTimeout. It is required"
                            + " by extendMessageVisibility, which extends the visibility of a message by this duration.")
    private Integer visibilityTimeout;
    @UriParam(label = "consumer",
              description = "The comma separated names of the message system attributes that each receive request asks"
                            + " for, as Amazon SQS spells them, such as SentTimestamp, ApproximateReceiveCount, MessageGroupId"
                            + " or All. The consumer logs and skips an unknown name. Each received attribute is set as a"
                            + " header of its own name and in the CamelAwsSqsAttributes header.")
    private String attributeNames;
    @UriParam(label = "consumer",
              description = "The comma separated names of the message attributes that each receive request asks for; All"
                            + " or .* asks for all of them, and a name that ends with .* for those with that prefix. Amazon SQS"
                            + " returns no message attributes when this option is not set. Each received message attribute is"
                            + " set as a header of its own name, unless the headerFilterStrategy filters it, and in the"
                            + " CamelAwsSqsMessageAttributes header.")
    private String messageAttributeNames;
    @UriParam(label = "consumer",
              description = "The WaitTimeSeconds of each receive request: how long in seconds, 0 to 20, the request waits"
                            + " for a message to arrive when the queue is empty (long polling). If not set, the"
                            + " ReceiveMessageWaitTimeSeconds attribute of the queue applies, which is 0 by default.")
    private Integer waitTimeSeconds;
    @UriParam(label = "consumer",
              description = "The VisibilityTimeout attribute of the queue in seconds, 0 to 43,200 (12 hours), which applies"
                            + " to every receive request that does not set its own, see visibilityTimeout. The endpoint sets"
                            + " it when it starts, on a queue it creates and on an existing queue, also for a producer.")
    private Integer defaultVisibilityTimeout;
    @UriParam(label = "consumer",
              description = "Whether a background task keeps the messages of a poll hidden until their exchange completes"
                            + " or fails, for a route that takes longer than the visibility timeout. Every half of"
                            + " visibilityTimeout, in whole seconds, the task calls ChangeMessageVisibilityBatch for the"
                            + " messages that have used 80% of their visibility timeout, and sets it to visibilityTimeout"
                            + " again. It requires a visibilityTimeout of at least 2 seconds; 10 seconds or more is"
                            + " recommended.")
    private boolean extendMessageVisibility;
    @UriParam(label = "consumer",
              description = "The ID, alias or ARN of the AWS KMS key that encrypts the messages of the queue, for example"
                            + " alias/aws/sqs for the AWS managed key of Amazon SQS. The endpoint sets it as the KmsMasterKeyId"
                            + " attribute of the queue when it starts, also on an existing queue, and only when"
                            + " serverSideEncryptionEnabled is true.")
    private String kmsMasterKeyId;
    @UriParam(label = "consumer",
              description = "How long in seconds, 60 to 86,400 (24 hours), Amazon SQS reuses a data key to encrypt or"
                            + " decrypt messages before it calls AWS KMS again; Amazon SQS uses 300 when it is not set. The"
                            + " endpoint sets it as the KmsDataKeyReusePeriodSeconds attribute of the queue when it starts,"
                            + " also on an existing queue, and only when serverSideEncryptionEnabled is true.")
    private Integer kmsDataKeyReusePeriodSeconds;
    @UriParam(label = "consumer",
              description = "Whether the endpoint sets the kmsMasterKeyId and kmsDataKeyReusePeriodSeconds options as"
                            + " attributes of the queue when it starts, on a queue it creates and on an existing queue, to"
                            + " encrypt the queue with AWS KMS. False does not turn off the encryption of an existing queue.")
    private boolean serverSideEncryptionEnabled;
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of threads that poll the queue at the same time, each one with its own receive"
                            + " requests, to increase the throughput. It applies only to the default scheduler of the"
                            + " consumer.")
    private int concurrentConsumers = 1;
    @UriParam(label = "consumer", defaultValue = "50",
              description = "The maximum number of receive requests that the consumer runs at the same time, when"
                            + " maxMessagesPerPoll is above 10 and a poll is split into requests of at most 10 messages. The"
                            + " other requests of the poll wait for one of them to finish. A value below 1 is used as 1.")
    private int concurrentRequestLimit = 50;
    @UriParam(label = "consumer",
              description = "The name of a message system attribute, such as SentTimestamp, by which the consumer sorts"
                            + " the messages of a poll, comparing whole numbers (such as ApproximateReceiveCount) by their value and"
                            + " other values as text; a message without the attribute comes first. It applies only when maxMessagesPerPoll"
                            + " is above 10, as the receive requests of a poll then run at the same time and return the"
                            + " messages in no particular order. The consumer asks for the attribute in each receive request."
                            + " All and unknown names are logged and not used.")
    private String sortAttributeName;

    // producer properties
    @UriParam(label = "producer", javaType = "java.lang.String", enums = "useConstant,useExchangeId,usePropertyValue",
              description = "How the producer sets the MessageGroupId of a message to a FIFO queue: useConstant puts all"
                            + " messages in the group CamelSingleMessageGroup, useExchangeId uses the ID of the exchange, so"
                            + " each message is a group of its own, and usePropertyValue uses the exchange property"
                            + " CamelAwsMessageGroupId. A FIFO queue requires it: without it the producer fails. It is not"
                            + " used for a standard queue.")
    private MessageGroupIdStrategy messageGroupIdStrategy;
    @UriParam(label = "producer", javaType = "java.lang.String", defaultValue = "useExchangeId",
              enums = "useExchangeId,useContentBasedDeduplication",
              description = "How the producer sets the MessageDeduplicationId of a message to a FIFO queue: useExchangeId"
                            + " uses the ID of the exchange, followed by - and the position of the message for"
                            + " sendBatchMessage, and useContentBasedDeduplication sets none, so that Amazon SQS deduplicates"
                            + " by a hash of the body, which the queue must enable. A FIFO queue that the endpoint creates"
                            + " with useContentBasedDeduplication has content-based deduplication enabled. It is not used for a"
                            + " standard queue.")
    private MessageDeduplicationIdStrategy messageDeduplicationIdStrategy = new ExchangeIdMessageDeduplicationIdStrategy();
    @UriParam(label = "producer",
              description = "The operation of the producer. If not set, the producer sends the body as one message. The"
                            + " CamelAwsSqsOperation header replaces this option.")
    private Sqs2Operations operation;
    @UriParam(label = "producer", defaultValue = ",",
              description = "The separator that splits a String body, or a body of bytes or a stream read as text, into the"
                            + " messages of the sendBatchMessage operation."
                            + " It is a plain string, not a regular expression.")
    private String batchSeparator = ",";
    @UriParam(label = "producer", defaultValue = "WARN", enums = "WARN,WARN_ONCE,IGNORE,FAIL",
              description = "What the producer does when the message has more headers to send as message attributes than"
                            + " the 10 that Amazon SQS accepts: WARN logs a warning for each extra header and drops it,"
                            + " WARN_ONCE logs one warning and drops the extra headers, IGNORE drops them without a warning,"
                            + " and FAIL fails the exchange without sending the message. Only the headers that the"
                            + " headerFilterStrategy does not filter, and whose value can be sent as a message attribute (a non-empty"
                            + " String, a number, a boolean, a date or bytes), count.")
    private String messageHeaderExceededLimit = "WARN";

    // queue properties
    @UriParam(label = "queue",
              description = "The MaximumMessageSize attribute of the queue: how many bytes, 1,024 to 1,048,576 (1 MiB), a"
                            + " message can contain before Amazon SQS rejects it. The endpoint sets it when it starts, on a"
                            + " queue it creates and on an existing queue.")
    private Integer maximumMessageSize;
    @UriParam(label = "queue",
              description = "The MessageRetentionPeriod attribute of the queue: how long in seconds, 60 to 1,209,600 (14"
                            + " days), Amazon SQS keeps a message; 345,600 (4 days) by default. The endpoint sets it when it"
                            + " starts, on a queue it creates and on an existing queue.")
    private Integer messageRetentionPeriod;
    @UriParam(label = "queue",
              description = "The ReceiveMessageWaitTimeSeconds attribute of the queue: how long in seconds, 0 to 20, a"
                            + " receive request that does not set its own wait time waits for a message, see"
                            + " waitTimeSeconds. The endpoint sets it when it starts, on a queue it creates and on an existing"
                            + " queue.")
    private Integer receiveMessageWaitTimeSeconds;
    @UriParam(label = "queue",
              description = "The access policy of the queue, a JSON document that the endpoint sets as the Policy attribute"
                            + " of the queue when it starts, on a queue it creates and on an existing queue. It is loaded from"
                            + " the classpath by default; use the prefix file: or http: to load it from another location.")
    @Metadata(supportFileReference = true)
    private String policy;
    @UriParam(label = "queue",
              description = "The URL of the queue, to use instead of the URL that the endpoint looks up or builds from the"
                            + " queue name, region, queueOwnerAWSAccountId and amazonAWSHost options, for example for an SQS"
                            + " compatible server. The endpoint then does not look for the queue or create it when it starts.")
    private String queueUrl;

    // dead letter queue properties
    @UriParam(label = "queue",
              description = "The RedrivePolicy attribute of the queue, a JSON object with the deadLetterTargetArn of the"
                            + " dead-letter queue and the maxReceiveCount after which Amazon SQS moves a message to it, for"
                            + " example {\"deadLetterTargetArn\":\"arn:aws:sqs:us-east-1:123456789012:dlq\","
                            + "\"maxReceiveCount\":\"5\"}. The endpoint sets it when it starts, on a queue it creates and on"
                            + " an existing queue.")
    private String redrivePolicy;

    // Likely used only for testing
    @UriParam(defaultValue = "https",
              description = "The protocol, http or https, of the URLs that the endpoint builds from the amazonAWSHost"
                            + " option: the queue URL when region and queueOwnerAWSAccountId are set, and the endpoint of the"
                            + " client when amazonAWSHost is not amazonaws.com and overrideEndpoint is false.")
    private String protocol = "https";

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

    /**
     * Whether the queue is a FIFO queue
     */
    boolean isFifoQueue() {
        return isFifoQueue(queueName);
    }

    static boolean isFifoQueue(String queueName) {
        // AWS docs suggest this is valid derivation.
        // FIFO queue names must end with .fifo, and standard queues cannot
        return queueName.endsWith(".fifo");
    }

    public String getAmazonAWSHost() {
        return amazonAWSHost;
    }

    /**
     * The domain of Amazon SQS, to which the endpoint adds sqs and the region, as in sqs.eu-west-1.amazonaws.com, to
     * build the queue URL when the region and queueOwnerAWSAccountId options are set. Any other value is a complete
     * host name, for example of an SQS compatible server: the client then sends its requests to it, with the protocol
     * of the protocol option, unless overrideEndpoint is true, and the queue URL is built with it.
     */
    public void setAmazonAWSHost(String amazonAWSHost) {
        this.amazonAWSHost = amazonAWSHost;
    }

    public String getQueueName() {
        return queueName;
    }

    public void setQueueName(String queueName) {
        this.queueName = queueName;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless amazonSQSClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * unless amazonSQSClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Whether the consumer deletes the message from the queue when its exchange completes successfully. A message whose
     * exchange fails is not deleted, and Amazon SQS delivers it again when its visibility timeout runs out. When false,
     * see deleteIfFiltered.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    public SqsClient getAmazonSQSClient() {
        return amazonSQSClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.sqs.SqsClient, which is autowired when the registry has a single
     * one. When this option is set, the credentials, region, proxy, endpoint override, amazonAWSHost and
     * trustAllCertificates options are not used to create a client. The endpoint does not close a client that is set or
     * autowired.
     */
    public void setAmazonSQSClient(SqsClient amazonSQSClient) {
        this.amazonSQSClient = amazonSQSClient;
    }

    public Integer getVisibilityTimeout() {
        return visibilityTimeout;
    }

    /**
     * The visibility timeout in seconds, 0 to 43,200 (12 hours), that each receive request sets on the messages it
     * returns, so that they are hidden from other receive requests. If not set, the VisibilityTimeout attribute of the
     * queue applies, see defaultVisibilityTimeout. It is required by extendMessageVisibility, which extends the
     * visibility of a message by this duration.
     */
    public void setVisibilityTimeout(Integer visibilityTimeout) {
        this.visibilityTimeout = visibilityTimeout;
    }

    public String getAttributeNames() {
        return attributeNames;
    }

    /**
     * The comma separated names of the message system attributes that each receive request asks for, as Amazon SQS
     * spells them, such as SentTimestamp, ApproximateReceiveCount, MessageGroupId or All. The consumer logs and skips
     * an unknown name. Each received attribute is set as a header of its own name and in the CamelAwsSqsAttributes
     * header.
     */
    public void setAttributeNames(String attributeNames) {
        this.attributeNames = attributeNames;
    }

    public String getMessageAttributeNames() {
        return messageAttributeNames;
    }

    /**
     * The comma separated names of the message attributes that each receive request asks for; All or .* asks for all of
     * them, and a name that ends with .* for those with that prefix. Amazon SQS returns no message attributes when this
     * option is not set. Each received message attribute is set as a header of its own name, unless the
     * headerFilterStrategy filters it, and in the CamelAwsSqsMessageAttributes header.
     */
    public void setMessageAttributeNames(String messageAttributeNames) {
        this.messageAttributeNames = messageAttributeNames;
    }

    public Integer getDefaultVisibilityTimeout() {
        return defaultVisibilityTimeout;
    }

    /**
     * The VisibilityTimeout attribute of the queue in seconds, 0 to 43,200 (12 hours), which applies to every receive
     * request that does not set its own, see visibilityTimeout. The endpoint sets it when it starts, on a queue it
     * creates and on an existing queue, also for a producer.
     */
    public void setDefaultVisibilityTimeout(Integer defaultVisibilityTimeout) {
        this.defaultVisibilityTimeout = defaultVisibilityTimeout;
    }

    public Integer getDelaySeconds() {
        return delaySeconds;
    }

    /**
     * The delay in seconds, 0 to 900, before a sent message becomes visible to consumers. The producer sets it as the
     * DelaySeconds of each message, and the CamelAwsSqsDelaySeconds header replaces it; it is not set for a FIFO queue,
     * which supports only a delay of the queue. When delayQueue is true, the endpoint sets it as the DelaySeconds
     * attribute of the queue instead.
     */
    public void setDelaySeconds(Integer delaySeconds) {
        this.delaySeconds = delaySeconds;
    }

    public boolean isDelayQueue() {
        return delayQueue;
    }

    /**
     * Whether the delaySeconds option sets the DelaySeconds attribute of the queue when the endpoint starts, which
     * delays every message of the queue, instead of the delay of each sent message. The CamelAwsSqsDelaySeconds header
     * is not used then.
     */
    public void setDelayQueue(boolean delayQueue) {
        this.delayQueue = delayQueue;
    }

    public Integer getMaximumMessageSize() {
        return maximumMessageSize;
    }

    /**
     * The MaximumMessageSize attribute of the queue: how many bytes, 1,024 to 1,048,576 (1 MiB), a message can contain
     * before Amazon SQS rejects it. The endpoint sets it when it starts, on a queue it creates and on an existing
     * queue.
     */
    public void setMaximumMessageSize(Integer maximumMessageSize) {
        this.maximumMessageSize = maximumMessageSize;
    }

    public Integer getMessageRetentionPeriod() {
        return messageRetentionPeriod;
    }

    /**
     * The MessageRetentionPeriod attribute of the queue: how long in seconds, 60 to 1,209,600 (14 days), Amazon SQS
     * keeps a message; 345,600 (4 days) by default. The endpoint sets it when it starts, on a queue it creates and on
     * an existing queue.
     */
    public void setMessageRetentionPeriod(Integer messageRetentionPeriod) {
        this.messageRetentionPeriod = messageRetentionPeriod;
    }

    public String getPolicy() {
        return policy;
    }

    /**
     * The access policy of the queue, a JSON document that the endpoint sets as the Policy attribute of the queue when
     * it starts, on a queue it creates and on an existing queue. It is loaded from the classpath by default; use the
     * prefix file: or http: to load it from another location.
     */
    public void setPolicy(String policy) {
        this.policy = policy;
    }

    public String getRedrivePolicy() {
        return redrivePolicy;
    }

    /**
     * The RedrivePolicy attribute of the queue, a JSON object with the deadLetterTargetArn of the dead-letter queue and
     * the maxReceiveCount after which Amazon SQS moves a message to it, for example
     * {"deadLetterTargetArn":"arn:aws:sqs:us-east-1:123456789012:dlq","maxReceiveCount":"5"}. The endpoint sets it when
     * it starts, on a queue it creates and on an existing queue.
     */
    public void setRedrivePolicy(String redrivePolicy) {
        this.redrivePolicy = redrivePolicy;
    }

    public boolean isExtendMessageVisibility() {
        return this.extendMessageVisibility;
    }

    /**
     * Whether a background task keeps the messages of a poll hidden until their exchange completes or fails, for a
     * route that takes longer than the visibility timeout. Every half of visibilityTimeout, in whole seconds, the task
     * calls ChangeMessageVisibilityBatch for the messages that have used 80% of their visibility timeout, and sets it
     * to visibilityTimeout again. It requires a visibilityTimeout of at least 2 seconds; 10 seconds or more is
     * recommended.
     */
    public void setExtendMessageVisibility(boolean extendMessageVisibility) {
        this.extendMessageVisibility = extendMessageVisibility;
    }

    public Integer getReceiveMessageWaitTimeSeconds() {
        return receiveMessageWaitTimeSeconds;
    }

    /**
     * The ReceiveMessageWaitTimeSeconds attribute of the queue: how long in seconds, 0 to 20, a receive request that
     * does not set its own wait time waits for a message, see waitTimeSeconds. The endpoint sets it when it starts, on
     * a queue it creates and on an existing queue.
     */
    public void setReceiveMessageWaitTimeSeconds(Integer receiveMessageWaitTimeSeconds) {
        this.receiveMessageWaitTimeSeconds = receiveMessageWaitTimeSeconds;
    }

    public Integer getWaitTimeSeconds() {
        return waitTimeSeconds;
    }

    /**
     * The WaitTimeSeconds of each receive request: how long in seconds, 0 to 20, the request waits for a message to
     * arrive when the queue is empty (long polling). If not set, the ReceiveMessageWaitTimeSeconds attribute of the
     * queue applies, which is 0 by default.
     */
    public void setWaitTimeSeconds(Integer waitTimeSeconds) {
        this.waitTimeSeconds = waitTimeSeconds;
    }

    public String getQueueOwnerAWSAccountId() {
        return queueOwnerAWSAccountId;
    }

    /**
     * The ID of the AWS account that owns the queue, to use a queue of another account. When the region option is set
     * too, the endpoint builds the queue URL from both without calling Amazon SQS; otherwise it looks the URL up with
     * GetQueueUrl for this account. A queue ARN in the path sets this option.
     */
    public void setQueueOwnerAWSAccountId(String queueOwnerAWSAccountId) {
        this.queueOwnerAWSAccountId = queueOwnerAWSAccountId;
    }

    public boolean isDeleteIfFiltered() {
        return deleteIfFiltered;
    }

    /**
     * Whether the consumer deletes the message when its exchange completes successfully with the exchange property
     * CamelAwsSqsDeleteFiltered set to true, for example by a Filter EIP that lets the message through. It applies only
     * when deleteAfterRead is false, as the consumer otherwise deletes every message that completes successfully.
     */
    public void setDeleteIfFiltered(boolean deleteIfFiltered) {
        this.deleteIfFiltered = deleteIfFiltered;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Amazon SQS, as a region ID such as eu-west-1, which is the value of Region.EU_WEST_1.id(). If
     * not set, the default region provider chain of the AWS SDK is used. When the queue is given as an ARN, its region
     * replaces the region of the component, and this option on the endpoint replaces both.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    /**
     * The number of threads that poll the queue at the same time, each one with its own receive requests, to increase
     * the throughput. It applies only to the default scheduler of the consumer.
     */
    public void setConcurrentConsumers(int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    public int getConcurrentRequestLimit() {
        return concurrentRequestLimit;
    }

    /**
     * The maximum number of receive requests that the consumer runs at the same time, when maxMessagesPerPoll is above
     * 10 and a poll is split into requests of at most 10 messages. The other requests of the poll wait for one of them
     * to finish. A value below 1 is used as 1.
     */
    public void setConcurrentRequestLimit(int concurrentRequestLimit) {
        this.concurrentRequestLimit = concurrentRequestLimit;
    }

    public String getSortAttributeName() {
        return sortAttributeName;
    }

    /**
     * The name of a message system attribute, such as SentTimestamp, by which the consumer sorts the messages of a
     * poll, comparing whole numbers (such as ApproximateReceiveCount) by their value and other values as text; a
     * message without the attribute comes first. It applies only when maxMessagesPerPoll is above 10, as the receive
     * requests of a poll then run at the same time and return the messages in no particular order. The consumer asks
     * for the attribute in each receive request. All and unknown names are logged and not used.
     */
    public void setSortAttributeName(String sortAttributeName) {
        this.sortAttributeName = sortAttributeName;
    }

    public String getQueueUrl() {
        return queueUrl;
    }

    /**
     * The URL of the queue, to use instead of the URL that the endpoint looks up or builds from the queue name, region,
     * queueOwnerAWSAccountId and amazonAWSHost options, for example for an SQS compatible server. The endpoint then
     * does not look for the queue or create it when it starts.
     */
    public void setQueueUrl(String queueUrl) {
        this.queueUrl = queueUrl;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the HTTP client of Amazon SQS uses to connect to the proxy. It is used only when the proxyHost
     * and proxyPort options are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the HTTP client of Amazon SQS connects through. The proxy is used only when the
     * proxyPort option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the HTTP client of Amazon SQS connects through. The proxy is used only when the
     * proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getKmsMasterKeyId() {
        return kmsMasterKeyId;
    }

    /**
     * The ID, alias or ARN of the AWS KMS key that encrypts the messages of the queue, for example alias/aws/sqs for
     * the AWS managed key of Amazon SQS. The endpoint sets it as the KmsMasterKeyId attribute of the queue when it
     * starts, also on an existing queue, and only when serverSideEncryptionEnabled is true.
     */
    public void setKmsMasterKeyId(String kmsMasterKeyId) {
        this.kmsMasterKeyId = kmsMasterKeyId;
    }

    public Integer getKmsDataKeyReusePeriodSeconds() {
        return kmsDataKeyReusePeriodSeconds;
    }

    /**
     * How long in seconds, 60 to 86,400 (24 hours), Amazon SQS reuses a data key to encrypt or decrypt messages before
     * it calls AWS KMS again; Amazon SQS uses 300 when it is not set. The endpoint sets it as the
     * KmsDataKeyReusePeriodSeconds attribute of the queue when it starts, also on an existing queue, and only when
     * serverSideEncryptionEnabled is true.
     */
    public void setKmsDataKeyReusePeriodSeconds(Integer kmsDataKeyReusePeriodSeconds) {
        this.kmsDataKeyReusePeriodSeconds = kmsDataKeyReusePeriodSeconds;
    }

    public boolean isServerSideEncryptionEnabled() {
        return serverSideEncryptionEnabled;
    }

    /**
     * Whether the endpoint sets the kmsMasterKeyId and kmsDataKeyReusePeriodSeconds options as attributes of the queue
     * when it starts, on a queue it creates and on an existing queue, to encrypt the queue with AWS KMS. False does not
     * turn off the encryption of an existing queue.
     */
    public void setServerSideEncryptionEnabled(boolean serverSideEncryptionEnabled) {
        this.serverSideEncryptionEnabled = serverSideEncryptionEnabled;
    }

    /**
     * How the producer sets the MessageGroupId of a message to a FIFO queue: useConstant puts all messages in the group
     * CamelSingleMessageGroup, useExchangeId uses the ID of the exchange, so each message is a group of its own, and
     * usePropertyValue uses the exchange property CamelAwsMessageGroupId. A FIFO queue requires it: without it the
     * producer fails. It is not used for a standard queue.
     */
    public void setMessageGroupIdStrategy(String strategy) {
        if ("useConstant".equalsIgnoreCase(strategy)) {
            messageGroupIdStrategy = new ConstantMessageGroupIdStrategy();
        } else if ("useExchangeId".equalsIgnoreCase(strategy)) {
            messageGroupIdStrategy = new ExchangeIdMessageGroupIdStrategy();
        } else if ("usePropertyValue".equalsIgnoreCase(strategy)) {
            messageGroupIdStrategy = new PropertyValueMessageGroupIdStrategy();
        } else {
            throw new IllegalArgumentException("Unrecognised MessageGroupIdStrategy: " + strategy);
        }
    }

    /**
     * How the producer sets the MessageGroupId of a message to a FIFO queue: useConstant puts all messages in the group
     * CamelSingleMessageGroup, useExchangeId uses the ID of the exchange, so each message is a group of its own, and
     * usePropertyValue uses the exchange property CamelAwsMessageGroupId. A FIFO queue requires it: without it the
     * producer fails. It is not used for a standard queue.
     */
    public void setMessageGroupIdStrategy(MessageGroupIdStrategy messageGroupIdStrategy) {
        this.messageGroupIdStrategy = messageGroupIdStrategy;
    }

    public MessageGroupIdStrategy getMessageGroupIdStrategy() {
        return messageGroupIdStrategy;
    }

    public MessageDeduplicationIdStrategy getMessageDeduplicationIdStrategy() {
        return messageDeduplicationIdStrategy;
    }

    /**
     * How the producer sets the MessageDeduplicationId of a message to a FIFO queue: useExchangeId uses the ID of the
     * exchange, followed by - and the position of the message for sendBatchMessage, and useContentBasedDeduplication
     * sets none, so that Amazon SQS deduplicates by a hash of the body, which the queue must enable. A FIFO queue that
     * the endpoint creates with useContentBasedDeduplication has content-based deduplication enabled. It is not used
     * for a standard queue.
     */
    public void setMessageDeduplicationIdStrategy(String strategy) {
        if ("useExchangeId".equalsIgnoreCase(strategy)) {
            messageDeduplicationIdStrategy = new ExchangeIdMessageDeduplicationIdStrategy();
        } else if ("useContentBasedDeduplication".equalsIgnoreCase(strategy)) {
            messageDeduplicationIdStrategy = new NullMessageDeduplicationIdStrategy();
        } else {
            throw new IllegalArgumentException("Unrecognised MessageDeduplicationIdStrategy: " + strategy);
        }
    }

    /**
     * How the producer sets the MessageDeduplicationId of a message to a FIFO queue: useExchangeId uses the ID of the
     * exchange, followed by - and the position of the message for sendBatchMessage, and useContentBasedDeduplication
     * sets none, so that Amazon SQS deduplicates by a hash of the body, which the queue must enable. A FIFO queue that
     * the endpoint creates with useContentBasedDeduplication has content-based deduplication enabled. It is not used
     * for a standard queue.
     */
    public void setMessageDeduplicationIdStrategy(MessageDeduplicationIdStrategy messageDeduplicationIdStrategy) {
        this.messageDeduplicationIdStrategy = messageDeduplicationIdStrategy;
    }

    public Sqs2Operations getOperation() {
        return operation;
    }

    /**
     * The operation of the producer. If not set, the producer sends the body as one message. The CamelAwsSqsOperation
     * header replaces this option.
     */
    public void setOperation(Sqs2Operations operation) {
        this.operation = operation;
    }

    public boolean isAutoCreateQueue() {
        return autoCreateQueue;
    }

    /**
     * Whether the endpoint creates the queue when it starts and finds no queue with this name, with the queue
     * attributes of the options of the queue group; a name that ends with .fifo creates a FIFO queue. The consumer also
     * creates it when a receive request finds that it does not exist, and tries again 30 seconds later if it was
     * deleted recently. The endpoint does not look for the queue at start when queueUrl is set, or when region and
     * queueOwnerAWSAccountId are set, so it does not create it then.
     */
    public void setAutoCreateQueue(boolean autoCreateQueue) {
        this.autoCreateQueue = autoCreateQueue;
    }

    public String getProtocol() {
        return protocol;
    }

    /**
     * The protocol, http or https, of the URLs that the endpoint builds from the amazonAWSHost option: the queue URL
     * when region and queueOwnerAWSAccountId are set, and the endpoint of the client when amazonAWSHost is not
     * amazonaws.com and overrideEndpoint is false.
     */
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the HTTP client of Amazon SQS trusts every TLS certificate without checking it. It applies to any
     * endpoint, not only to an overridden one, so use it only for testing, for example against a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isUseDefaultCredentialsProvider() {
        return useDefaultCredentialsProvider;
    }

    /**
     * Whether to load the credentials with the default credentials provider chain of the AWS SDK, which looks in system
     * properties, environment variables, the shared credentials and config files, and the container or instance role.
     * It takes precedence over the other credentials options.
     */
    public void setUseDefaultCredentialsProvider(boolean useDefaultCredentialsProvider) {
        this.useDefaultCredentialsProvider = useDefaultCredentialsProvider;
    }

    /**
     * Whether to load the credentials from a profile of the AWS shared credentials and config files, the one of the
     * profileCredentialsName option. It is not used when useDefaultCredentialsProvider is true, and it takes precedence
     * over the session and static credentials.
     */
    public void setUseProfileCredentialsProvider(boolean useProfileCredentialsProvider) {
        this.useProfileCredentialsProvider = useProfileCredentialsProvider;
    }

    public boolean isUseProfileCredentialsProvider() {
        return useProfileCredentialsProvider;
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

    public String getBatchSeparator() {
        return batchSeparator;
    }

    /**
     * The separator that splits a String body, or a body of bytes or a stream read as text, into the messages of the
     * sendBatchMessage operation. It is a plain string, not a regular expression.
     */
    public void setBatchSeparator(String batchSeparator) {
        this.batchSeparator = batchSeparator;
    }

    public String getMessageHeaderExceededLimit() {
        return messageHeaderExceededLimit;
    }

    /**
     * What the producer does when the message has more headers to send as message attributes than the 10 that Amazon
     * SQS accepts: WARN logs a warning for each extra header and drops it, WARN_ONCE logs one warning and drops the
     * extra headers, IGNORE drops them without a warning, and FAIL fails the exchange without sending the message. Only
     * the headers that the headerFilterStrategy does not filter, and whose value can be sent as a message attribute (a
     * non-empty String, a number, a boolean, a date or bytes), count.
     */
    public void setMessageHeaderExceededLimit(String messageHeaderExceededLimit) {
        this.messageHeaderExceededLimit = messageHeaderExceededLimit;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether to send the requests to the URI of the uriEndpointOverride option instead of the endpoint of the region.
     * It has no effect when uriEndpointOverride is not set.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI of the endpoint to use instead of the endpoint of the region, for example http://localhost:4566 for a
     * local emulator. It is used only when overrideEndpoint is true.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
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

    // *************************************************
    //
    // *************************************************

    public Sqs2Configuration copy() {
        try {
            return (Sqs2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
