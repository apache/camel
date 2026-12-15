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
package org.apache.camel.component.aws2.ddb;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

@UriParams
public class Ddb2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "The name of the DynamoDB table that the operations work on. The CamelAwsDdbTableName header"
                           + " replaces it for a message. The endpoint checks, and if needed creates, this table when it"
                           + " starts (see enabledInitialDescribeTable). The batch, transaction and PartiQL operations name"
                           + " their tables in their own headers and do not use it.")
    @Metadata(required = true)
    private String tableName;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless amazonDDBClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless amazonDDBClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(description = "To use a custom software.amazon.awssdk.services.dynamodb.DynamoDbClient, which is autowired"
                            + " when the registry has a single one. When this option is set, the credentials, region, proxy,"
                            + " endpoint override and trustAllCertificates options are not used. The endpoint does not close"
                            + " a client that is set or autowired.")
    @Metadata(label = "advanced", autowired = true)
    private DynamoDbClient amazonDDBClient;
    @UriParam(description = "Whether GetItem, Query, Scan and ExecuteStatement use strongly consistent reads"
                            + " (ConsistentRead) instead of the eventually consistent reads that DynamoDB uses by default. A"
                            + " strongly consistent read uses twice the read capacity, and DynamoDB rejects it on a global"
                            + " secondary index. The CamelAwsDdbConsistentRead header replaces this option.")
    private boolean consistentRead;
    @UriParam(defaultValue = "PutItem",
              description = "The operation to perform. The CamelAwsDdbOperation header replaces it for a message.")
    private Ddb2Operations operation = Ddb2Operations.PutItem;
    @UriParam(description = "The read capacity units (ReadCapacityUnits) of the provisioned throughput: of the table that"
                            + " the endpoint creates when it starts, and of the UpdateTable operation, where the"
                            + " CamelAwsDdbReadCapacity header replaces it. DynamoDB rejects both requests when the read or the write"
                            + " capacity is missing.")
    private Long readCapacity;
    @UriParam(description = "The write capacity units (WriteCapacityUnits) of the provisioned throughput: of the table that"
                            + " the endpoint creates when it starts, and of the UpdateTable operation, where the"
                            + " CamelAwsDdbWriteCapacity header replaces it. DynamoDB rejects both requests when the read or the write"
                            + " capacity is missing.")
    private Long writeCapacity;
    @UriParam(description = "The name of the key attribute of the table that the endpoint creates when it starts, if the"
                            + " table does not exist (see enabledInitialDescribeTable). It is not used for a table that"
                            + " exists.")
    private String keyAttributeName;
    @UriParam(description = "The key type (KeyType) of the key attribute of the table that the endpoint creates when it"
                            + " starts: HASH for a partition key. This attribute is the only key of the table, so it must"
                            + " be HASH. It is not used for a table that exists.")
    private String keyAttributeType;
    @UriParam(description = "The data type (ScalarAttributeType) of the key attribute of the table that the endpoint creates"
                            + " when it starts: S for String, N for Number or B for Binary. It is not used for a table that"
                            + " exists.")
    private String keyScalarType;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the HTTP client of Amazon DynamoDB uses to connect to the proxy. It is used"
                            + " only when the proxyHost and proxyPort options are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the HTTP client of Amazon DynamoDB connects through. The proxy"
                            + " is used only when the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the HTTP client of Amazon DynamoDB connects through. The proxy is"
                            + " used only when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The AWS region of Amazon DynamoDB, as a region ID such as eu-west-1, which is the value of"
                            + " Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is"
                            + " used.")
    private String region;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the HTTP client of Amazon DynamoDB trusts every TLS certificate without checking it."
                            + " It applies to any endpoint, not only to an overridden one, so use it only for testing, for"
                            + " example against a local emulator.")
    private boolean trustAllCertificates;
    @UriParam(description = "Whether to send the requests to the URI of the uriEndpointOverride option instead of the"
                            + " endpoint of the region. It has no effect when uriEndpointOverride is not set.")
    private boolean overrideEndpoint;
    @UriParam(description = "The URI of the endpoint to use instead of the endpoint of the region, for example"
                            + " http://localhost:4566 for a local emulator. It is used only when overrideEndpoint is true.")
    private String uriEndpointOverride;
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
    @UriParam(defaultValue = "true",
              description = "Whether the endpoint calls DescribeTable on its table when it starts, and waits until the table"
                            + " is ACTIVE, for at most 5 minutes. If the table does not exist, the endpoint creates it with"
                            + " the keyAttributeName, keyAttributeType, keyScalarType, readCapacity and writeCapacity"
                            + " options, and waits until it is ACTIVE. If false, the endpoint starts without calling"
                            + " DynamoDB.")
    private boolean enabledInitialDescribeTable = true;

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless amazonDDBClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * unless amazonDDBClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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

    public DynamoDbClient getAmazonDDBClient() {
        return amazonDDBClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.dynamodb.DynamoDbClient, which is autowired when the registry has
     * a single one. When this option is set, the credentials, region, proxy, endpoint override and trustAllCertificates
     * options are not used. The endpoint does not close a client that is set or autowired.
     */
    public void setAmazonDDBClient(DynamoDbClient amazonDDBClient) {
        this.amazonDDBClient = amazonDDBClient;
    }

    public String getTableName() {
        return tableName;
    }

    /**
     * The name of the DynamoDB table that the operations work on. The CamelAwsDdbTableName header replaces it for a
     * message. The endpoint checks, and if needed creates, this table when it starts (see enabledInitialDescribeTable).
     * The batch, transaction and PartiQL operations name their tables in their own headers and do not use it.
     */
    public void setTableName(String tableName) {
        this.tableName = tableName;
    }

    public Ddb2Operations getOperation() {
        return operation;
    }

    /**
     * The operation to perform. The CamelAwsDdbOperation header replaces it for a message.
     */
    public void setOperation(Ddb2Operations operation) {
        this.operation = operation;
    }

    public boolean isConsistentRead() {
        return consistentRead;
    }

    /**
     * Whether GetItem, Query, Scan and ExecuteStatement use strongly consistent reads (ConsistentRead) instead of the
     * eventually consistent reads that DynamoDB uses by default. A strongly consistent read uses twice the read
     * capacity, and DynamoDB rejects it on a global secondary index. The CamelAwsDdbConsistentRead header replaces this
     * option.
     */
    public void setConsistentRead(boolean consistentRead) {
        this.consistentRead = consistentRead;
    }

    public Long getReadCapacity() {
        return readCapacity;
    }

    /**
     * The read capacity units (ReadCapacityUnits) of the provisioned throughput: of the table that the endpoint creates
     * when it starts, and of the UpdateTable operation, where the CamelAwsDdbReadCapacity header replaces it. DynamoDB
     * rejects both requests when the read or the write capacity is missing.
     */
    public void setReadCapacity(Long readCapacity) {
        this.readCapacity = readCapacity;
    }

    public Long getWriteCapacity() {
        return writeCapacity;
    }

    /**
     * The write capacity units (WriteCapacityUnits) of the provisioned throughput: of the table that the endpoint
     * creates when it starts, and of the UpdateTable operation, where the CamelAwsDdbWriteCapacity header replaces it.
     * DynamoDB rejects both requests when the read or the write capacity is missing.
     */
    public void setWriteCapacity(Long writeCapacity) {
        this.writeCapacity = writeCapacity;
    }

    public String getKeyAttributeName() {
        return keyAttributeName;
    }

    /**
     * The name of the key attribute of the table that the endpoint creates when it starts, if the table does not exist
     * (see enabledInitialDescribeTable). It is not used for a table that exists.
     */
    public void setKeyAttributeName(String keyAttributeName) {
        this.keyAttributeName = keyAttributeName;
    }

    public String getKeyAttributeType() {
        return keyAttributeType;
    }

    /**
     * The key type (KeyType) of the key attribute of the table that the endpoint creates when it starts: HASH for a
     * partition key. This attribute is the only key of the table, so it must be HASH. It is not used for a table that
     * exists.
     */
    public void setKeyAttributeType(String keyAttributeType) {
        this.keyAttributeType = keyAttributeType;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the HTTP client of Amazon DynamoDB uses to connect to the proxy. It is used only when the
     * proxyHost and proxyPort options are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the HTTP client of Amazon DynamoDB connects through. The proxy is used only when
     * the proxyPort option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the HTTP client of Amazon DynamoDB connects through. The proxy is used only when the
     * proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Amazon DynamoDB, as a region ID such as eu-west-1, which is the value of Region.EU_WEST_1.id().
     * If not set, the default region provider chain of the AWS SDK is used.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the HTTP client of Amazon DynamoDB trusts every TLS certificate without checking it. It applies to any
     * endpoint, not only to an overridden one, so use it only for testing, for example against a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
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

    public String getKeyScalarType() {
        return keyScalarType;
    }

    /**
     * The data type (ScalarAttributeType) of the key attribute of the table that the endpoint creates when it starts: S
     * for String, N for Number or B for Binary. It is not used for a table that exists.
     */
    public void setKeyScalarType(String keyScalarType) {
        this.keyScalarType = keyScalarType;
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

    public boolean isEnabledInitialDescribeTable() {
        return enabledInitialDescribeTable;
    }

    /**
     * Whether the endpoint calls DescribeTable on its table when it starts, and waits until the table is ACTIVE, for at
     * most 5 minutes. If the table does not exist, the endpoint creates it with the keyAttributeName, keyAttributeType,
     * keyScalarType, readCapacity and writeCapacity options, and waits until it is ACTIVE. If false, the endpoint
     * starts without calling DynamoDB.
     */
    public void setEnabledInitialDescribeTable(boolean enabledInitialDescribeTable) {
        this.enabledInitialDescribeTable = enabledInitialDescribeTable;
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

    // *************************************************
    //
    // *************************************************

    public Ddb2Configuration copy() {
        try {
            return (Ddb2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
