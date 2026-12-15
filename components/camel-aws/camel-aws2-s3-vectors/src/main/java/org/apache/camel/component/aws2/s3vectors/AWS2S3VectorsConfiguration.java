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
package org.apache.camel.component.aws2.s3vectors;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.s3vectors.S3VectorsClient;

@UriParams
public class AWS2S3VectorsConfiguration implements Cloneable, AwsCommonConfiguration {

    private String vectorBucketName;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.s3vectors.S3VectorsClient, which is autowired"
                            + " when the registry has a single one. When this option is set, the credentials, region, proxy,"
                            + " endpoint override and trustAllCertificates options are not used. The endpoint does not"
                            + " close a client that is set or autowired.")
    @Metadata(autowired = true)
    private S3VectorsClient s3VectorsClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless s3VectorsClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless s3VectorsClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The ID of the AWS region of the S3 Vectors service, in lower case, for example eu-west-1 (the"
                            + " value of Region.EU_WEST_1.id()). If not set, the AWS SDK resolves the region itself, for"
                            + " example from the AWS_REGION environment variable.")
    private String region;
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
    @UriParam(description = "Whether the S3 Vectors client sends the requests to the URI of the uriEndpointOverride option"
                            + " instead of the S3 Vectors endpoint of the region. It has no effect when uriEndpointOverride"
                            + " is not set.")
    private boolean overrideEndpoint;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the S3 Vectors client accepts any TLS certificate of the server without checking it."
                            + " It applies whether or not the endpoint is overridden. Use it only for tests, for example"
                            + " with a local emulator.")
    private boolean trustAllCertificates;
    @UriParam(description = "The URI that the S3 Vectors client sends the requests to, for example http://localhost:4566"
                            + " for a local emulator. It is used only when overrideEndpoint is true.")
    private String uriEndpointOverride;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol of the proxy that the S3 Vectors client uses. It is used only when the proxyHost"
                            + " and proxyPort options are both set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the S3 Vectors client uses. The client uses a proxy only when"
                            + " the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the S3 Vectors client uses. The client uses a proxy only when the"
                            + " proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(label = "producer",
              description = "The operation that the producer performs. The CamelAwsS3VectorsOperation header replaces this"
                            + " option. If neither is set, the producer fails.")
    private AWS2S3VectorsOperations operation;

    // Vector-specific configuration
    @UriParam(description = "The name of the vector index that the consumer and the producer operations on vectors"
                            + " (putVectors, queryVectors, getVectors, deleteVectors) and on an index (createVectorIndex,"
                            + " deleteVectorIndex, describeVectorIndex) use. The CamelAwsS3VectorsVectorIndexName header"
                            + " replaces it for one message of the producer. The consumer requires it.")
    private String vectorIndexName;
    @UriParam(defaultValue = "1536",
              description = "The dimension of the index that createVectorIndex creates: the number of values of each vector,"
                            + " which must match the embedding model, for example 1536 for OpenAI text-embedding-3-small."
                            + " The CamelAwsS3VectorsVectorDimensions header replaces it. Only createVectorIndex uses it.")
    private Integer vectorDimensions = 1536;
    @UriParam(enums = "float32", defaultValue = "float32",
              description = "The data type of the vectors of the index to create. S3 Vectors supports float32 only.")
    private String dataType = "float32";
    @UriParam(enums = "cosine,euclidean", defaultValue = "cosine",
              description = "The distance metric of the index to create, which the similarity search uses. Options: "
                            + "cosine, euclidean")
    private String distanceMetric = "cosine";
    @UriParam(defaultValue = "10",
              description = "The number of nearest vectors that a similarity search returns. It is used by queryVectors,"
                            + " where the CamelAwsS3VectorsTopK header replaces it, and by each poll of the consumer, where"
                            + " a positive maxMessagesPerPoll caps it.")
    private Integer topK = 10;
    @UriParam(description = "(deprecated) Never used: S3 Vectors has no similarity threshold. The consumer sets the "
                            + "CamelAwsS3VectorsDistance header to the distance of each vector from the query vector.")
    @Metadata(deprecationNote = "S3 Vectors has no similarity threshold, the component never used this option."
                                + " Filter the results on their CamelAwsS3VectorsDistance header instead.")
    @Deprecated
    private Float similarityThreshold;

    // Consumer configuration
    @UriParam(label = "consumer", defaultValue = "500",
              description = "The time between two polls of the consumer, in milliseconds unless the timeUnit option sets"
                            + " another unit.")
    private long delay = 500;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "The maximum number of vectors that one poll of the consumer asks for: the similarity search"
                            + " returns at most the lower of topK and this value. A poll consumes fewer when some of them"
                            + " were consumed before. Set 0 or a negative value to use topK alone.")
    private int maxMessagesPerPoll = 10;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer deletes each consumed vector from the index after its exchange completes"
                            + " successfully. A vector whose exchange fails is not deleted, and a later poll consumes it"
                            + " again. If false, the consumer keeps the keys of the consumed vectors in memory and does not"
                            + " consume these vectors again until it is restarted.")
    private boolean deleteAfterRead;
    @UriParam(label = "consumer",
              description = "The query vector of the similarity search that the consumer runs at each poll, as numbers"
                            + " separated by commas, such as 0.1,0.2,0.3, as many as the dimension of the index. The"
                            + " consumer skips a value that is not a number, with a warning. If not set, the polls consume"
                            + " nothing.")
    private String consumerQueryVector;
    @UriParam(label = "consumer",
              description = "The metadata filter of the similarity search of the consumer, as a JSON object with "
                            + "the filter operators of S3 Vectors, such as {genre: {$eq: drama}}. Only the vectors "
                            + "whose metadata match the filter are consumed.")
    private String consumerMetadataFilter;

    public String getVectorBucketName() {
        return vectorBucketName;
    }

    /**
     * The name of the vector bucket
     */
    public void setVectorBucketName(String vectorBucketName) {
        this.vectorBucketName = vectorBucketName;
    }

    public S3VectorsClient getS3VectorsClient() {
        return s3VectorsClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.s3vectors.S3VectorsClient, which is autowired when the registry
     * has a single one. When this option is set, the credentials, region, proxy, endpoint override and
     * trustAllCertificates options are not used. The endpoint does not close a client that is set or autowired.
     */
    public void setS3VectorsClient(S3VectorsClient s3VectorsClient) {
        this.s3VectorsClient = s3VectorsClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless s3VectorsClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * unless s3VectorsClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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

    public String getRegion() {
        return region;
    }

    /**
     * The ID of the AWS region of the S3 Vectors service, in lower case, for example eu-west-1 (the value of
     * Region.EU_WEST_1.id()). If not set, the AWS SDK resolves the region itself, for example from the AWS_REGION
     * environment variable.
     */
    public void setRegion(String region) {
        this.region = region;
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

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol of the proxy that the S3 Vectors client uses. It is used only when the proxyHost and proxyPort
     * options are both set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the S3 Vectors client uses. The client uses a proxy only when the proxyPort
     * option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the S3 Vectors client uses. The client uses a proxy only when the proxyHost option is
     * set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public AWS2S3VectorsOperations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsS3VectorsOperation header replaces this option. If neither
     * is set, the producer fails.
     */
    public void setOperation(AWS2S3VectorsOperations operation) {
        this.operation = operation;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether the S3 Vectors client sends the requests to the URI of the uriEndpointOverride option instead of the S3
     * Vectors endpoint of the region. It has no effect when uriEndpointOverride is not set.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI that the S3 Vectors client sends the requests to, for example http://localhost:4566 for a local emulator.
     * It is used only when overrideEndpoint is true.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the S3 Vectors client accepts any TLS certificate of the server without checking it. It applies whether
     * or not the endpoint is overridden. Use it only for tests, for example with a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public String getVectorIndexName() {
        return vectorIndexName;
    }

    /**
     * The name of the vector index that the consumer and the producer operations on vectors (putVectors, queryVectors,
     * getVectors, deleteVectors) and on an index (createVectorIndex, deleteVectorIndex, describeVectorIndex) use. The
     * CamelAwsS3VectorsVectorIndexName header replaces it for one message of the producer. The consumer requires it.
     */
    public void setVectorIndexName(String vectorIndexName) {
        this.vectorIndexName = vectorIndexName;
    }

    public Integer getVectorDimensions() {
        return vectorDimensions;
    }

    /**
     * The dimension of the index that createVectorIndex creates: the number of values of each vector, which must match
     * the embedding model, for example 1536 for OpenAI text-embedding-3-small. The CamelAwsS3VectorsVectorDimensions
     * header replaces it. Only createVectorIndex uses it.
     */
    public void setVectorDimensions(Integer vectorDimensions) {
        this.vectorDimensions = vectorDimensions;
    }

    public String getDataType() {
        return dataType;
    }

    /**
     * The data type of the vectors of the index to create. S3 Vectors supports float32 only.
     */
    public void setDataType(String dataType) {
        this.dataType = dataType;
    }

    public String getDistanceMetric() {
        return distanceMetric;
    }

    /**
     * The distance metric of the index to create, which the similarity search uses. Options: cosine, euclidean
     */
    public void setDistanceMetric(String distanceMetric) {
        this.distanceMetric = distanceMetric;
    }

    public Integer getTopK() {
        return topK;
    }

    /**
     * The number of nearest vectors that a similarity search returns. It is used by queryVectors, where the
     * CamelAwsS3VectorsTopK header replaces it, and by each poll of the consumer, where a positive maxMessagesPerPoll
     * caps it.
     */
    public void setTopK(Integer topK) {
        this.topK = topK;
    }

    /**
     * @deprecated S3 Vectors has no similarity threshold, the component never used this option.
     */
    @Deprecated
    public Float getSimilarityThreshold() {
        return similarityThreshold;
    }

    /**
     * (deprecated) Never used: S3 Vectors has no similarity threshold. The consumer sets the CamelAwsS3VectorsDistance
     * header to the distance of each vector from the query vector.
     *
     * @deprecated S3 Vectors has no similarity threshold, the component never used this option.
     */
    @Deprecated
    public void setSimilarityThreshold(Float similarityThreshold) {
        this.similarityThreshold = similarityThreshold;
    }

    public long getDelay() {
        return delay;
    }

    /**
     * The time between two polls of the consumer, in milliseconds unless the timeUnit option sets another unit.
     */
    public void setDelay(long delay) {
        this.delay = delay;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of vectors that one poll of the consumer asks for: the similarity search returns at most the
     * lower of topK and this value. A poll consumes fewer when some of them were consumed before. Set 0 or a negative
     * value to use topK alone.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Whether the consumer deletes each consumed vector from the index after its exchange completes successfully. A
     * vector whose exchange fails is not deleted, and a later poll consumes it again. If false, the consumer keeps the
     * keys of the consumed vectors in memory and does not consume these vectors again until it is restarted.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    public String getConsumerQueryVector() {
        return consumerQueryVector;
    }

    /**
     * The query vector of the similarity search that the consumer runs at each poll, as numbers separated by commas,
     * such as 0.1,0.2,0.3, as many as the dimension of the index. The consumer skips a value that is not a number, with
     * a warning. If not set, the polls consume nothing.
     */
    public void setConsumerQueryVector(String consumerQueryVector) {
        this.consumerQueryVector = consumerQueryVector;
    }

    public String getConsumerMetadataFilter() {
        return consumerMetadataFilter;
    }

    /**
     * The metadata filter of the similarity search of the consumer, as a JSON object with the filter operators of S3
     * Vectors, such as {genre: {$eq: drama}}. Only the vectors whose metadata match the filter are consumed.
     */
    public void setConsumerMetadataFilter(String consumerMetadataFilter) {
        this.consumerMetadataFilter = consumerMetadataFilter;
    }

    public AWS2S3VectorsConfiguration copy() {
        try {
            return (AWS2S3VectorsConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
