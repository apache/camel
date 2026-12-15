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
package org.apache.camel.component.aws2.firehose;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.firehose.FirehoseClient;

@UriParams
public class KinesisFirehose2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "The name of the Firehose delivery stream that the producer sends the records to: one record"
                           + " with PutRecord, or, for the sendBatchRecord operation with a List body, the records of the"
                           + " List with PutRecordBatch. The other operations take the delivery stream from the request in"
                           + " the body, or from the CamelAwsKinesisFirehoseDeliveryStreamName header.")
    @Metadata(required = true)
    private String streamName;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless amazonKinesisFirehoseClient is set or"
                            + " useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is also required"
                            + " when useSessionCredentials is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless amazonKinesisFirehoseClient is set or"
                            + " useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is also required"
                            + " when useSessionCredentials is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The AWS region of Amazon Data Firehose, as a region ID such as eu-west-1, which is the value"
                            + " of Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is"
                            + " used.")
    private String region;
    @UriParam(description = "To use a custom software.amazon.awssdk.services.firehose.FirehoseClient for all the requests"
                            + " of this endpoint, which is autowired when the registry has a single one. When this option is"
                            + " set, the credentials, region, proxy, endpoint override and trustAllCertificates options are"
                            + " not used.")
    @Metadata(label = "advanced", autowired = true)
    private FirehoseClient amazonKinesisFirehoseClient;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the HTTP client of Firehose uses to connect to the proxy. It is used only"
                            + " when the proxyHost and proxyPort options are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the HTTP client of Firehose connects through. The proxy is"
                            + " used only when the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the HTTP client of Firehose connects through. The proxy is used"
                            + " only when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(label = "producer",
              description = "The operation to perform. If not set, the producer sends the message body as one record, with"
                            + " PutRecord. sendBatchRecord sends several records with PutRecordBatch, and"
                            + " createDeliveryStream, deleteDeliveryStream, describeDeliveryStream and updateDestination"
                            + " call the Firehose API of the same name. The CamelAwsKinesisFirehoseOperation header"
                            + " overrides it.")
    private KinesisFirehose2Operations operation;
    @UriParam(security = "insecure:ssl", label = "security",
              description = "Whether the HTTP client of Firehose trusts every TLS certificate without checking it, with or"
                            + " without an endpoint override. Use it only for testing, for example against a local"
                            + " emulator.")
    private boolean trustAllCertificates;
    @UriParam(label = "common", defaultValue = "true",
              description = "The Firehose client does not use the CBOR format of the AWS SDK: it always uses JSON. When"
                            + " false, the endpoint only sets the JVM system property aws.cborEnabled to false when it"
                            + " starts, and clears it when it stops. The property applies to the AWS SDK clients that use"
                            + " CBOR, such as those of Kinesis, created in the JVM while it is set.")
    private boolean cborEnabled = true;
    @UriParam(label = "common",
              description = "Whether to send the requests to the URI of the uriEndpointOverride option instead of the"
                            + " endpoint of the region. It has no effect when uriEndpointOverride is not set.")
    private boolean overrideEndpoint;
    @UriParam(label = "common",
              description = "The URI of the endpoint to use instead of the endpoint of the region, for example"
                            + " http://localhost:4566 for a local emulator. It is used only when overrideEndpoint is true.")
    private String uriEndpointOverride;
    @UriParam(label = "common",
              description = "Whether the Firehose client loads the credentials with the default credentials provider chain"
                            + " of the AWS SDK, which looks in system properties, environment variables, the shared"
                            + " credentials and config files, and the container or instance role. It takes precedence over"
                            + " the other credentials options.")
    private boolean useDefaultCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether the Firehose client loads the credentials from a profile of the AWS shared credentials"
                            + " and config files, the one of the profileCredentialsName option. It is not used when"
                            + " useDefaultCredentialsProvider is true, and it takes precedence over the session and static"
                            + " credentials.")
    private boolean useProfileCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether the Firehose client uses temporary credentials made of the accessKey, secretKey and"
                            + " sessionToken options, for example those of an assumed IAM role. It is not used when"
                            + " useDefaultCredentialsProvider or useProfileCredentialsProvider is true.")
    private boolean useSessionCredentials;
    @UriParam(label = "security",
              description = "The name of the profile in the AWS shared credentials and config files, used when"
                            + " useProfileCredentialsProvider is true. If not set, the AWS SDK uses its default profile,"
                            + " which the AWS_PROFILE environment variable can change.")
    private String profileCredentialsName;

    /**
     * To use a custom software.amazon.awssdk.services.firehose.FirehoseClient for all the requests of this endpoint,
     * which is autowired when the registry has a single one. When this option is set, the credentials, region, proxy,
     * endpoint override and trustAllCertificates options are not used.
     */
    public void setAmazonKinesisFirehoseClient(FirehoseClient client) {
        this.amazonKinesisFirehoseClient = client;
    }

    public FirehoseClient getAmazonKinesisFirehoseClient() {
        return amazonKinesisFirehoseClient;
    }

    /**
     * The name of the Firehose delivery stream that the producer sends the records to: one record with PutRecord, or,
     * for the sendBatchRecord operation with a List body, the records of the List with PutRecordBatch. The other
     * operations take the delivery stream from the request in the body, or from the
     * CamelAwsKinesisFirehoseDeliveryStreamName header.
     */
    public void setStreamName(String streamName) {
        this.streamName = streamName;
    }

    public String getStreamName() {
        return streamName;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless amazonKinesisFirehoseClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is
     * true. It is also required when useSessionCredentials is true.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key of the AWS credentials, used together with the accessKey option. The endpoint requires it,
     * unless amazonKinesisFirehoseClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is
     * true. It is also required when useSessionCredentials is true.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Amazon Data Firehose, as a region ID such as eu-west-1, which is the value of
     * Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is used.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the HTTP client of Firehose uses to connect to the proxy. It is used only when the proxyHost
     * and proxyPort options are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the HTTP client of Firehose connects through. The proxy is used only when the
     * proxyPort option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the HTTP client of Firehose connects through. The proxy is used only when the
     * proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public KinesisFirehose2Operations getOperation() {
        return operation;
    }

    /**
     * The operation to perform. If not set, the producer sends the message body as one record, with PutRecord.
     * sendBatchRecord sends several records with PutRecordBatch, and createDeliveryStream, deleteDeliveryStream,
     * describeDeliveryStream and updateDestination call the Firehose API of the same name. The
     * CamelAwsKinesisFirehoseOperation header overrides it.
     */
    public void setOperation(KinesisFirehose2Operations operation) {
        this.operation = operation;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the HTTP client of Firehose trusts every TLS certificate without checking it, with or without an endpoint
     * override. Use it only for testing, for example against a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isCborEnabled() {
        return cborEnabled;
    }

    /**
     * The Firehose client does not use the CBOR format of the AWS SDK: it always uses JSON. When false, the endpoint
     * only sets the JVM system property aws.cborEnabled to false when it starts, and clears it when it stops. The
     * property applies to the AWS SDK clients that use CBOR, such as those of Kinesis, created in the JVM while it is
     * set.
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
     * local emulator. It is used only when overrideEndpoint is true.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
    }

    public boolean isUseDefaultCredentialsProvider() {
        return useDefaultCredentialsProvider;
    }

    /**
     * Whether the Firehose client loads the credentials with the default credentials provider chain of the AWS SDK,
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
     * Whether the Firehose client loads the credentials from a profile of the AWS shared credentials and config files,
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
     */
    public void setProfileCredentialsName(String profileCredentialsName) {
        this.profileCredentialsName = profileCredentialsName;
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

    public boolean isUseSessionCredentials() {
        return useSessionCredentials;
    }

    /**
     * Whether the Firehose client uses temporary credentials made of the accessKey, secretKey and sessionToken options,
     * for example those of an assumed IAM role. It is not used when useDefaultCredentialsProvider or
     * useProfileCredentialsProvider is true.
     */
    public void setUseSessionCredentials(boolean useSessionCredentials) {
        this.useSessionCredentials = useSessionCredentials;
    }

    // *************************************************
    //
    // *************************************************

    public KinesisFirehose2Configuration copy() {
        try {
            return (KinesisFirehose2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
