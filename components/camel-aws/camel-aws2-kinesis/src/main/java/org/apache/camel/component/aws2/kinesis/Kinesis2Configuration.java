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
package org.apache.camel.component.aws2.kinesis;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.cloudwatch.CloudWatchAsyncClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.kinesis.KinesisAsyncClient;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.ShardIteratorType;

@UriParams
public class Kinesis2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "The name of the Kinesis data stream that the producer writes the records to, or that the"
                           + " consumer reads the records from.")
    @Metadata(required = true)
    private String streamName;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless amazonKinesisClient or amazonKinesisAsyncClient is set or"
                            + " useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is also required"
                            + " when useSessionCredentials is true. The KCL consumer also uses it for the DynamoDB and"
                            + " CloudWatch clients that it creates.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless amazonKinesisClient or amazonKinesisAsyncClient is set or"
                            + " useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is also required"
                            + " when useSessionCredentials is true. The KCL consumer also uses it for the DynamoDB and"
                            + " CloudWatch clients that it creates.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. The"
                            + " Kinesis client uses it only when useSessionCredentials is true, together with the accessKey"
                            + " and secretKey options. All three are then required: if one of the three is missing,"
                            + " creating the client fails. The DynamoDB and CloudWatch clients that the KCL consumer"
                            + " creates also use it, with accessKey and secretKey, when useSessionCredentials is true.")
    private String sessionToken;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The AWS region of Amazon Kinesis Data Streams, as a region ID such as eu-west-1, which is the"
                            + " value of Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK"
                            + " is used. The KCL consumer also uses it for the DynamoDB and CloudWatch clients that it"
                            + " creates.")
    private String region;
    @UriParam(description = "To use a custom software.amazon.awssdk.services.kinesis.KinesisClient for all the requests of"
                            + " this endpoint that use the synchronous client, which is autowired when the registry has a"
                            + " single one. When this option is set, the credentials, region, proxy, endpoint override and"
                            + " trustAllCertificates options are not used for that client.")
    @Metadata(label = "advanced", autowired = true)
    private KinesisClient amazonKinesisClient;
    @UriParam(label = "consumer",
              description = "Maximum number of records fetched from each shard in each poll: the Limit of the GetRecords request,"
                            + " from 1 to 10000. Not used by the KCL consumer (useKclConsumers).",
              defaultValue = "1000")
    private int maxResultsPerRequest = 1000;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "Maximum number of shards that the consumer reads at the same time in a poll, each on a thread of a"
                            + " thread pool of the consumer, which also routes the records of the shard. With 1 (or less), or a"
                            + " stream of one shard, the consumer reads the shards one after the other on its own thread. Not used with"
                            + " shardId, or by the KCL consumer (useKclConsumers).")
    private int maxConcurrentShards = 10;
    @UriParam(label = "consumer", defaultValue = "TRIM_HORIZON",
              description = "Where the consumer starts to read each shard of the stream (the type of the shard iterator):"
                            + " TRIM_HORIZON at the oldest record that the stream keeps, LATEST after the most recent record,"
                            + " AT_SEQUENCE_NUMBER or AFTER_SEQUENCE_NUMBER at or after the record of the sequenceNumber"
                            + " option, and AT_TIMESTAMP at the time of the messageTimestamp option. A resume strategy can"
                            + " change where a shard starts. A shard created by a split or a merge while the consumer"
                            + " runs is read from its first record. Not used by the KCL consumer (useKclConsumers), which"
                            + " starts a shard that has no checkpoint at LATEST.")
    private ShardIteratorType iteratorType = ShardIteratorType.TRIM_HORIZON;
    @UriParam(label = "consumer",
              description = "The ID of the one shard that the consumer reads, for example shardId-000000000000. If not"
                            + " set, the consumer reads all the shards of the stream. When the stream has no shard with this"
                            + " ID, each poll logs a WARN and reads nothing. Not used by the KCL consumer"
                            + " (useKclConsumers).")
    private String shardId = "";
    @UriParam(label = "consumer",
              description = "The sequence number of the record where the consumer starts to read, used only with"
                            + " iteratorType AT_SEQUENCE_NUMBER (at that record) or AFTER_SEQUENCE_NUMBER (after it), which"
                            + " require it: without it the endpoint fails to start. A sequence number belongs to one shard,"
                            + " and the consumer uses it for each shard that it reads, so set shardId too when the stream has"
                            + " several shards. Not used by the KCL consumer (useKclConsumers).")
    private String sequenceNumber = "";
    @UriParam(label = "consumer",
              description = "The time where the consumer starts to read, used only with iteratorType AT_TIMESTAMP, which"
                            + " requires it: the consumer reads the records whose approximate arrival time is at that time"
                            + " or later. A whole number of up to 13 digits is read as milliseconds since the epoch, any"
                            + " other number (such as 1732882967.573) as seconds since the epoch, and other text as an"
                            + " ISO-8601 instant (such as 2024-11-29T12:22:47Z). Not used by the KCL consumer"
                            + " (useKclConsumers).")
    private String messageTimestamp = "";
    @UriParam(label = "consumer", defaultValue = "ignore",
              description = "Define what the consumer does when a shard it reads is closed, after it read all the records of"
                            + " the shard. A split or a merge of shards closes the parent shards, which stay listed for the"
                            + " retention period of the stream. Possible values are ignore, silent and fail."
                            + " With ignore a WARN message is logged once and the shard is skipped,"
                            + " with silent the shard is skipped without logging,"
                            + " with fail a ReachedClosedStatusException is reported once to the exception handler of the"
                            + " consumer (logged as a WARN, or routed to the error handler of the route with"
                            + " bridgeErrorHandler=true) and the shard is then skipped."
                            + " Without shardId the consumer goes on with the other shards of the stream, which include the"
                            + " child shards of the closed shard. With shardId the consumer reads only that shard, so it"
                            + " has no more messages to read once the shard is closed.")
    private Kinesis2ShardClosedStrategyEnum shardClosed = Kinesis2ShardClosedStrategyEnum.ignore;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the HTTP client of Kinesis uses to connect to the proxy. It is used only when"
                            + " the proxyHost and proxyPort options are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the HTTP client of Kinesis connects through. The proxy is used"
                            + " only when the proxyPort option is set too. The DynamoDB and CloudWatch clients that the KCL"
                            + " consumer creates also use it.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the HTTP client of Kinesis connects through. The proxy is used only"
                            + " when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(security = "insecure:ssl", label = "security",
              description = "Whether the HTTP client of Kinesis trusts every TLS certificate without checking it, with or"
                            + " without an endpoint override. Use it only for testing, for example against a local"
                            + " emulator.")
    private boolean trustAllCertificates;
    @UriParam(label = "advanced",
              description = "Whether the endpoint creates a KinesisAsyncClient instead of a KinesisClient from its options,"
                            + " when amazonKinesisAsyncClient is not set. The polling consumer then sends its requests with"
                            + " the asynchronous client, and waits for each response. With useKclConsumers=true the"
                            + " endpoint creates an async client regardless of this option (unless amazonKinesisAsyncClient"
                            + " is set). The producer does not use it: it always sends with a KinesisClient.")
    private boolean asyncClient;
    @UriParam(label = "common", defaultValue = "true",
              description = "Whether the Kinesis client uses the CBOR format of the AWS SDK for the requests and responses."
                            + " When false, the endpoint sets the JVM system property aws.cborEnabled to false before it"
                            + " creates its clients, so that they use JSON, and clears the property when it stops. The"
                            + " property applies to every AWS SDK client created in the JVM while it is set. A client set"
                            + " with amazonKinesisClient or amazonKinesisAsyncClient keeps the format it was created with.")
    private boolean cborEnabled = true;
    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to send the requests to the URI of the uriEndpointOverride option instead of the"
                            + " endpoint of the region. It has no effect when uriEndpointOverride is not set.")
    private boolean overrideEndpoint;
    @UriParam(label = "common",
              description = "The URI of the endpoint to use instead of the endpoint of the region, for example"
                            + " http://localhost:4566 for a local emulator. It is used only when overrideEndpoint is true."
                            + " The DynamoDB and CloudWatch clients that the KCL consumer creates also use it.")
    private String uriEndpointOverride;
    @UriParam(label = "security",
              description = "Whether the Kinesis client loads the credentials with the default credentials provider chain"
                            + " of the AWS SDK, which looks in system properties, environment variables, the shared"
                            + " credentials and config files, and the container or instance role. It takes precedence over"
                            + " the other credentials options.")
    private boolean useDefaultCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether the Kinesis client loads the credentials from a profile of the AWS shared credentials"
                            + " and config files, the one of the profileCredentialsName option. It is not used when"
                            + " useDefaultCredentialsProvider is true, and it takes precedence over the session and static"
                            + " credentials.")
    private boolean useProfileCredentialsProvider;

    @UriParam(label = "security",
              description = "Whether the Kinesis client uses temporary credentials made of the accessKey, secretKey and"
                            + " sessionToken options, for example those of an assumed IAM role. It is not used when"
                            + " useDefaultCredentialsProvider or useProfileCredentialsProvider is true.")
    private boolean useSessionCredentials;
    @UriParam(label = "security",
              description = "The name of the profile in the AWS shared credentials and config files, used when"
                            + " useProfileCredentialsProvider is true. If not set, the AWS SDK uses its default profile,"
                            + " which the AWS_PROFILE environment variable can change. The KCL consumer also uses it for"
                            + " the DynamoDB and CloudWatch clients that it creates, when useProfileCredentialsProvider is"
                            + " true.")
    private String profileCredentialsName;
    @UriParam(label = "consumer,advanced", defaultValue = "10000",
              description = "The interval in milliseconds between two listings of the shards of the stream (ListShards"
                            + " requests), which find the shards created by a split or a merge. The first listing runs when"
                            + " the consumer starts, and the polls read nothing until a listing has succeeded. A value of 0"
                            + " or less fails the start of the consumer. Not used by the KCL consumer (useKclConsumers).")
    private long shardMonitorInterval = 10000;

    // KCL specific parameters
    @UriParam(label = "advanced",
              description = "Whether to consume with the Kinesis Client Library (KCL) instead of polling the shards. KCL"
                            + " reads the shards with leases and checkpoints that it keeps in a DynamoDB table, and publishes"
                            + " metrics to CloudWatch. The endpoint creates an async Kinesis client for the KCL consumer"
                            + " (unless amazonKinesisAsyncClient is set). The scheduler options do not apply to the KCL"
                            + " consumer.")
    private boolean useKclConsumers;
    @UriParam(label = "advanced",
              description = "The DynamoDB client that the KCL consumer (useKclConsumers) uses for its lease table, which"
                            + " holds the leases and the checkpoints of the shards. If not set, the consumer creates one"
                            + " from the same credentials, region, proxy, endpoint override and trustAllCertificates"
                            + " options as the Kinesis client.")
    private DynamoDbAsyncClient dynamoDbAsyncClient;
    @UriParam(label = "advanced",
              description = "The CloudWatch client that the KCL consumer (useKclConsumers) publishes its metrics with. If"
                            + " not set, the consumer creates one from the same credentials, region, proxy, endpoint"
                            + " override and trustAllCertificates options as the Kinesis client.")
    private CloudWatchAsyncClient cloudWatchAsyncClient;
    @UriParam(label = "advanced",
              description = "Whether the KCL consumer (useKclConsumers) does not publish metrics to CloudWatch: it then"
                            + " uses the metrics level NONE.")
    private boolean kclDisableCloudwatchMetricsExport;
    @UriParam(label = "consumer,advanced",
              description = "Whether the KCL consumer (useKclConsumers) keeps the checkpoint of a shard before the first"
                            + " record whose exchange fails, so the next holder of the lease of the shard (the route started"
                            + " again, or another worker) consumes the records from that one on again. The consumer goes on"
                            + " routing the shard, so these records can be routed twice and out of order. By default a"
                            + " failed record is reported to the exception handler and checkpointed with its batch. See the"
                            + " KCL consumer section of the docs.")
    private boolean kclStopCheckpointOnFailure;
    @UriParam(description = "To use a custom software.amazon.awssdk.services.kinesis.KinesisAsyncClient, which is"
                            + " autowired when the registry has a single one. The KCL consumer (useKclConsumers) uses it,"
                            + " and the polling consumer uses it when asyncClient is true. When this option is set, the"
                            + " credentials, region, proxy, endpoint override and trustAllCertificates options are not used"
                            + " for that client.")
    @Metadata(label = "advanced", autowired = true)
    private KinesisAsyncClient amazonKinesisAsyncClient;
    @UriParam(description = "The name of the KCL application, used only by the KCL consumer (useKclConsumers). KCL also"
                            + " uses it as the name of its DynamoDB lease table and as the CloudWatch namespace of its"
                            + " metrics. Defaults to the stream name.")
    @Metadata(label = "advanced")
    private String applicationName;

    public KinesisAsyncClient getAmazonKinesisAsyncClient() {
        return amazonKinesisAsyncClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.kinesis.KinesisAsyncClient, which is autowired when the registry
     * has a single one. The KCL consumer (useKclConsumers) uses it, and the polling consumer uses it when asyncClient
     * is true. When this option is set, the credentials, region, proxy, endpoint override and trustAllCertificates
     * options are not used for that client.
     */
    public void setAmazonKinesisAsyncClient(KinesisAsyncClient amazonKinesisAsyncClient) {
        this.amazonKinesisAsyncClient = amazonKinesisAsyncClient;
    }

    public KinesisClient getAmazonKinesisClient() {
        return amazonKinesisClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.kinesis.KinesisClient for all the requests of this endpoint that
     * use the synchronous client, which is autowired when the registry has a single one. When this option is set, the
     * credentials, region, proxy, endpoint override and trustAllCertificates options are not used for that client.
     */
    public void setAmazonKinesisClient(KinesisClient amazonKinesisClient) {
        this.amazonKinesisClient = amazonKinesisClient;
    }

    public int getMaxResultsPerRequest() {
        return maxResultsPerRequest;
    }

    /**
     * Maximum number of records fetched from each shard in each poll: the Limit of the GetRecords request, from 1 to
     * 10000. Not used by the KCL consumer (useKclConsumers).
     */
    public void setMaxResultsPerRequest(int maxResultsPerRequest) {
        this.maxResultsPerRequest = maxResultsPerRequest;
    }

    public int getMaxConcurrentShards() {
        return maxConcurrentShards;
    }

    /**
     * Maximum number of shards that the consumer reads at the same time in a poll, each on a thread of a thread pool of
     * the consumer, which also routes the records of the shard. With 1 (or less), or a stream of one shard, the
     * consumer reads the shards one after the other on its own thread. Not used with shardId, or by the KCL consumer
     * (useKclConsumers).
     */
    public void setMaxConcurrentShards(int maxConcurrentShards) {
        this.maxConcurrentShards = maxConcurrentShards;
    }

    public String getStreamName() {
        return streamName;
    }

    /**
     * The name of the Kinesis data stream that the producer writes the records to, or that the consumer reads the
     * records from.
     */
    public void setStreamName(String streamName) {
        this.streamName = streamName;
    }

    public String getApplicationName() {
        return applicationName;
    }

    /**
     * The name of the KCL application, used only by the KCL consumer (useKclConsumers). KCL also uses it as the name of
     * its DynamoDB lease table and as the CloudWatch namespace of its metrics. Defaults to the stream name.
     */
    public void setApplicationName(String applicationName) {
        this.applicationName = applicationName;
    }

    public ShardIteratorType getIteratorType() {
        return iteratorType;
    }

    /**
     * Where the consumer starts to read each shard of the stream (the type of the shard iterator): TRIM_HORIZON at the
     * oldest record that the stream keeps, LATEST after the most recent record, AT_SEQUENCE_NUMBER or
     * AFTER_SEQUENCE_NUMBER at or after the record of the sequenceNumber option, and AT_TIMESTAMP at the time of the
     * messageTimestamp option. A resume strategy can change where a shard starts. A shard created by a split or a merge
     * while the consumer runs is read from its first record. Not used by the KCL consumer (useKclConsumers), which
     * starts a shard that has no checkpoint at LATEST.
     */
    public void setIteratorType(ShardIteratorType iteratorType) {
        this.iteratorType = iteratorType;
    }

    public String getShardId() {
        return shardId;
    }

    /**
     * The ID of the one shard that the consumer reads, for example shardId-000000000000. If not set, the consumer reads
     * all the shards of the stream. When the stream has no shard with this ID, each poll logs a WARN and reads nothing.
     * Not used by the KCL consumer (useKclConsumers).
     */
    public void setShardId(String shardId) {
        this.shardId = shardId;
    }

    public String getSequenceNumber() {
        return sequenceNumber;
    }

    /**
     * The sequence number of the record where the consumer starts to read, used only with iteratorType
     * AT_SEQUENCE_NUMBER (at that record) or AFTER_SEQUENCE_NUMBER (after it), which require it: without it the
     * endpoint fails to start. A sequence number belongs to one shard, and the consumer uses it for each shard that it
     * reads, so set shardId too when the stream has several shards. Not used by the KCL consumer (useKclConsumers).
     */
    public void setSequenceNumber(String sequenceNumber) {
        this.sequenceNumber = sequenceNumber;
    }

    public String getMessageTimestamp() {
        return messageTimestamp;
    }

    /**
     * The time where the consumer starts to read, used only with iteratorType AT_TIMESTAMP, which requires it: the
     * consumer reads the records whose approximate arrival time is at that time or later. A whole number of up to 13
     * digits is read as milliseconds since the epoch, any other number (such as 1732882967.573) as seconds since the
     * epoch, and other text as an ISO-8601 instant (such as 2024-11-29T12:22:47Z). Not used by the KCL consumer
     * (useKclConsumers).
     */
    public void setMessageTimestamp(String messageTimestamp) {
        this.messageTimestamp = messageTimestamp;
    }

    public Kinesis2ShardClosedStrategyEnum getShardClosed() {
        return shardClosed;
    }

    /**
     * Define what the consumer does when a shard it reads is closed, after it read all the records of the shard. A
     * split or a merge of shards closes the parent shards, which stay listed for the retention period of the stream.
     * Possible values are ignore, silent and fail. With ignore a WARN message is logged once and the shard is skipped,
     * with silent the shard is skipped without logging, with fail a ReachedClosedStatusException is reported once to
     * the exception handler of the consumer (logged as a WARN, or routed to the error handler of the route with
     * bridgeErrorHandler=true) and the shard is then skipped. Without shardId the consumer goes on with the other
     * shards of the stream, which include the child shards of the closed shard. With shardId the consumer reads only
     * that shard, so it has no more messages to read once the shard is closed.
     */
    public void setShardClosed(Kinesis2ShardClosedStrategyEnum shardClosed) {
        this.shardClosed = shardClosed;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless amazonKinesisClient or amazonKinesisAsyncClient is set or useDefaultCredentialsProvider or
     * useProfileCredentialsProvider is true. It is also required when useSessionCredentials is true. The KCL consumer
     * also uses it for the DynamoDB and CloudWatch clients that it creates.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key of the AWS credentials, used together with the accessKey option. The endpoint requires it,
     * unless amazonKinesisClient or amazonKinesisAsyncClient is set or useDefaultCredentialsProvider or
     * useProfileCredentialsProvider is true. It is also required when useSessionCredentials is true. The KCL consumer
     * also uses it for the DynamoDB and CloudWatch clients that it creates.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Amazon Kinesis Data Streams, as a region ID such as eu-west-1, which is the value of
     * Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is used. The KCL consumer
     * also uses it for the DynamoDB and CloudWatch clients that it creates.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the HTTP client of Kinesis uses to connect to the proxy. It is used only when the proxyHost and
     * proxyPort options are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the HTTP client of Kinesis connects through. The proxy is used only when the
     * proxyPort option is set too. The DynamoDB and CloudWatch clients that the KCL consumer creates also use it.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the HTTP client of Kinesis connects through. The proxy is used only when the proxyHost
     * option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the HTTP client of Kinesis trusts every TLS certificate without checking it, with or without an endpoint
     * override. Use it only for testing, for example against a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isCborEnabled() {
        return cborEnabled;
    }

    /**
     * Whether the Kinesis client uses the CBOR format of the AWS SDK for the requests and responses. When false, the
     * endpoint sets the JVM system property aws.cborEnabled to false before it creates its clients, so that they use
     * JSON, and clears the property when it stops. The property applies to every AWS SDK client created in the JVM
     * while it is set. A client set with amazonKinesisClient or amazonKinesisAsyncClient keeps the format it was
     * created with.
     */
    public void setCborEnabled(boolean cborEnabled) {
        this.cborEnabled = cborEnabled;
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
     * local emulator. It is used only when overrideEndpoint is true. The DynamoDB and CloudWatch clients that the KCL
     * consumer creates also use it.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
    }

    public boolean isUseDefaultCredentialsProvider() {
        return useDefaultCredentialsProvider;
    }

    /**
     * Whether the Kinesis client loads the credentials with the default credentials provider chain of the AWS SDK,
     * which looks in system properties, environment variables, the shared credentials and config files, and the
     * container or instance role. It takes precedence over the other credentials options.
     */
    public void setUseDefaultCredentialsProvider(boolean useDefaultCredentialsProvider) {
        this.useDefaultCredentialsProvider = useDefaultCredentialsProvider;
    }

    public boolean isUseProfileCredentialsProvider() {
        return useProfileCredentialsProvider;
    }

    /**
     * Whether the Kinesis client loads the credentials from a profile of the AWS shared credentials and config files,
     * the one of the profileCredentialsName option. It is not used when useDefaultCredentialsProvider is true, and it
     * takes precedence over the session and static credentials.
     */
    public void setUseProfileCredentialsProvider(boolean useProfileCredentialsProvider) {
        this.useProfileCredentialsProvider = useProfileCredentialsProvider;
    }

    public String getProfileCredentialsName() {
        return profileCredentialsName;
    }

    /**
     * The name of the profile in the AWS shared credentials and config files, used when useProfileCredentialsProvider
     * is true. If not set, the AWS SDK uses its default profile, which the AWS_PROFILE environment variable can change.
     * The KCL consumer also uses it for the DynamoDB and CloudWatch clients that it creates, when
     * useProfileCredentialsProvider is true.
     */
    public void setProfileCredentialsName(String profileCredentialsName) {
        this.profileCredentialsName = profileCredentialsName;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    /**
     * The session token of temporary AWS credentials, for example of an assumed IAM role. The Kinesis client uses it
     * only when useSessionCredentials is true, together with the accessKey and secretKey options. All three are then
     * required: if one of the three is missing, creating the client fails. The DynamoDB and CloudWatch clients that the
     * KCL consumer creates also use it, with accessKey and secretKey, when useSessionCredentials is true.
     */
    public void setSessionToken(String sessionToken) {
        this.sessionToken = sessionToken;
    }

    public boolean isUseSessionCredentials() {
        return useSessionCredentials;
    }

    /**
     * Whether the Kinesis client uses temporary credentials made of the accessKey, secretKey and sessionToken options,
     * for example those of an assumed IAM role. It is not used when useDefaultCredentialsProvider or
     * useProfileCredentialsProvider is true.
     */
    public void setUseSessionCredentials(boolean useSessionCredentials) {
        this.useSessionCredentials = useSessionCredentials;
    }

    public boolean isAsyncClient() {
        return asyncClient;
    }

    /**
     * Whether the endpoint creates a KinesisAsyncClient instead of a KinesisClient from its options, when
     * amazonKinesisAsyncClient is not set. The polling consumer then sends its requests with the asynchronous client,
     * and waits for each response. With useKclConsumers=true the endpoint creates an async client regardless of this
     * option (unless amazonKinesisAsyncClient is set). The producer does not use it: it always sends with a
     * KinesisClient.
     */
    public void setAsyncClient(boolean asyncClient) {
        this.asyncClient = asyncClient;
    }

    public long getShardMonitorInterval() {
        return shardMonitorInterval;
    }

    /**
     * The interval in milliseconds between two listings of the shards of the stream (ListShards requests), which find
     * the shards created by a split or a merge. The first listing runs when the consumer starts, and the polls read
     * nothing until a listing has succeeded. A value of 0 or less fails the start of the consumer. Not used by the KCL
     * consumer (useKclConsumers).
     */
    public void setShardMonitorInterval(long shardMonitorInterval) {
        this.shardMonitorInterval = shardMonitorInterval;
    }

    public boolean isUseKclConsumers() {
        return useKclConsumers;
    }

    /**
     * Whether to consume with the Kinesis Client Library (KCL) instead of polling the shards. KCL reads the shards with
     * leases and checkpoints that it keeps in a DynamoDB table, and publishes metrics to CloudWatch. The endpoint
     * creates an async Kinesis client for the KCL consumer (unless amazonKinesisAsyncClient is set). The scheduler
     * options do not apply to the KCL consumer.
     */
    public void setUseKclConsumers(boolean useKclConsumers) {
        this.useKclConsumers = useKclConsumers;
    }

    public DynamoDbAsyncClient getDynamoDbAsyncClient() {
        return dynamoDbAsyncClient;
    }

    /**
     * The DynamoDB client that the KCL consumer (useKclConsumers) uses for its lease table, which holds the leases and
     * the checkpoints of the shards. If not set, the consumer creates one from the same credentials, region, proxy,
     * endpoint override and trustAllCertificates options as the Kinesis client.
     */
    public void setDynamoDbAsyncClient(DynamoDbAsyncClient dynamoDbAsyncClient) {
        this.dynamoDbAsyncClient = dynamoDbAsyncClient;
    }

    public CloudWatchAsyncClient getCloudWatchAsyncClient() {
        return cloudWatchAsyncClient;
    }

    /**
     * The CloudWatch client that the KCL consumer (useKclConsumers) publishes its metrics with. If not set, the
     * consumer creates one from the same credentials, region, proxy, endpoint override and trustAllCertificates options
     * as the Kinesis client.
     */
    public void setCloudWatchAsyncClient(CloudWatchAsyncClient cloudWatchAsyncClient) {
        this.cloudWatchAsyncClient = cloudWatchAsyncClient;
    }

    public boolean isKclDisableCloudwatchMetricsExport() {
        return kclDisableCloudwatchMetricsExport;
    }

    /**
     * Whether the KCL consumer (useKclConsumers) does not publish metrics to CloudWatch: it then uses the metrics level
     * NONE.
     */
    public void setKclDisableCloudwatchMetricsExport(boolean kclDisableCloudwatchMetricsExport) {
        this.kclDisableCloudwatchMetricsExport = kclDisableCloudwatchMetricsExport;
    }

    public boolean isKclStopCheckpointOnFailure() {
        return kclStopCheckpointOnFailure;
    }

    /**
     * Whether the KCL consumer (useKclConsumers) keeps the checkpoint of a shard before the first record whose exchange
     * fails, so the next holder of the lease of the shard (the route started again, or another worker) consumes the
     * records from that one on again. The consumer goes on routing the shard, so these records can be routed twice and
     * out of order. By default a failed record is reported to the exception handler and checkpointed with its batch.
     * See the KCL consumer section of the docs.
     */
    public void setKclStopCheckpointOnFailure(boolean kclStopCheckpointOnFailure) {
        this.kclStopCheckpointOnFailure = kclStopCheckpointOnFailure;
    }

    // *************************************************
    //
    // *************************************************
    public Kinesis2Configuration copy() {
        try {
            return (Kinesis2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
