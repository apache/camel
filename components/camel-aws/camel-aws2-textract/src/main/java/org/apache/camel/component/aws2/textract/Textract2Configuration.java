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
package org.apache.camel.component.aws2.textract;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.textract.TextractClient;

@UriParams
public class Textract2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "A logical name of the endpoint, which you choose freely. The producer does not use it: the"
                           + " document comes from the message body or from S3.")
    @Metadata(required = true)
    private String label;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.textract.TextractClient, which is autowired"
                            + " when the registry has a single one. When this option is set, the credentials, region, proxy,"
                            + " endpoint override and trustAllCertificates options are not used. The endpoint does not"
                            + " close a client that is set or autowired.")
    @Metadata(autowired = true)
    private TextractClient textractClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless textractClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless textractClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(defaultValue = "detectDocumentText",
              description = "The operation that the producer performs. The CamelAwsTextractOperation header replaces this"
                            + " option.")
    @Metadata(required = true)
    private Textract2Operations operation = Textract2Operations.detectDocumentText;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol of the proxy that the Textract client uses. It is used only when the proxyHost"
                            + " and proxyPort options are both set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the Textract client uses. The client uses a proxy only when"
                            + " the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the Textract client uses. The client uses a proxy only when the"
                            + " proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The ID of the AWS region of Amazon Textract, in lower case, for example eu-west-1 (the value"
                            + " of Region.EU_WEST_1.id()). If not set, the AWS SDK resolves the region itself, for example"
                            + " from the AWS_REGION environment variable. An S3 document must be in a bucket of this"
                            + " region.")
    private String region;
    @UriParam(description = "Whether the body is the request of the AWS SDK for the operation, such as a"
                            + " DetectDocumentTextRequest for detectDocumentText or a GetDocumentAnalysisRequest for"
                            + " getDocumentAnalysis. If true, the producer sends that request as it is, without the S3"
                            + " options or the headers (the start operations still set the CamelAwsTextractJobId header),"
                            + " and a body of another type fails. If false, the producer builds the request from the"
                            + " options, the headers and the body.")
    private boolean pojoRequest;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the Textract client accepts any TLS certificate of the server without checking it."
                            + " It applies whether or not the endpoint is overridden. Use it only for tests, for example"
                            + " with a local emulator.")
    private boolean trustAllCertificates;
    @UriParam(description = "Whether the Textract client sends the requests to the URI of the uriEndpointOverride option"
                            + " instead of the Textract endpoint of the region. It has no effect when uriEndpointOverride"
                            + " is not set.")
    private boolean overrideEndpoint;
    @UriParam(description = "The URI that the Textract client sends the requests to, for example http://localhost:4566"
                            + " for a local emulator. It is used only when overrideEndpoint is true.")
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
    @UriParam(description = "The name of the S3 bucket of the document. When the bucket and the object (the s3Object"
                            + " option) are both known, the operation reads the document from that S3 object instead of"
                            + " the message body; the start operations need them. This option takes precedence over the"
                            + " CamelAwsTextractS3Bucket header. The bucket must be in the region of Amazon Textract.")
    private String s3Bucket;
    @UriParam(description = "The name (key) of the S3 object of the document in the bucket of the s3Bucket option, for"
                            + " example invoices/invoice-1.pdf. This option takes precedence over the"
                            + " CamelAwsTextractS3Object header.")
    private String s3Object;
    @UriParam(description = "The version of the S3 object of the document, for a bucket with versioning enabled. If not"
                            + " set, the current version is read. It is used only when the document is an S3 object, and"
                            + " takes precedence over the CamelAwsTextractS3ObjectVersion header.")
    private String s3ObjectVersion;

    public TextractClient getTextractClient() {
        return textractClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.textract.TextractClient, which is autowired when the registry has
     * a single one. When this option is set, the credentials, region, proxy, endpoint override and trustAllCertificates
     * options are not used. The endpoint does not close a client that is set or autowired.
     */
    public void setTextractClient(TextractClient textractClient) {
        this.textractClient = textractClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless textractClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * unless textractClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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

    public Textract2Operations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsTextractOperation header replaces this option.
     */
    public void setOperation(Textract2Operations operation) {
        this.operation = operation;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol of the proxy that the Textract client uses. It is used only when the proxyHost and proxyPort options
     * are both set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the Textract client uses. The client uses a proxy only when the proxyPort option
     * is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the Textract client uses. The client uses a proxy only when the proxyHost option is
     * set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The ID of the AWS region of Amazon Textract, in lower case, for example eu-west-1 (the value of
     * Region.EU_WEST_1.id()). If not set, the AWS SDK resolves the region itself, for example from the AWS_REGION
     * environment variable. An S3 document must be in a bucket of this region.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the body is the request of the AWS SDK for the operation, such as a DetectDocumentTextRequest for
     * detectDocumentText or a GetDocumentAnalysisRequest for getDocumentAnalysis. If true, the producer sends that
     * request as it is, without the S3 options or the headers (the start operations still set the CamelAwsTextractJobId
     * header), and a body of another type fails. If false, the producer builds the request from the options, the
     * headers and the body.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the Textract client accepts any TLS certificate of the server without checking it. It applies whether or
     * not the endpoint is overridden. Use it only for tests, for example with a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether the Textract client sends the requests to the URI of the uriEndpointOverride option instead of the
     * Textract endpoint of the region. It has no effect when uriEndpointOverride is not set.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI that the Textract client sends the requests to, for example http://localhost:4566 for a local emulator.
     * It is used only when overrideEndpoint is true.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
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

    public String getLabel() {
        return label;
    }

    /**
     * A logical name of the endpoint, which you choose freely. The producer does not use it: the document comes from
     * the message body or from S3.
     */
    public void setLabel(String label) {
        this.label = label;
    }

    public String getS3Bucket() {
        return s3Bucket;
    }

    /**
     * The name of the S3 bucket of the document. When the bucket and the object (the s3Object option) are both known,
     * the operation reads the document from that S3 object instead of the message body; the start operations need them.
     * This option takes precedence over the CamelAwsTextractS3Bucket header. The bucket must be in the region of Amazon
     * Textract.
     */
    public void setS3Bucket(String s3Bucket) {
        this.s3Bucket = s3Bucket;
    }

    public String getS3Object() {
        return s3Object;
    }

    /**
     * The name (key) of the S3 object of the document in the bucket of the s3Bucket option, for example
     * invoices/invoice-1.pdf. This option takes precedence over the CamelAwsTextractS3Object header.
     */
    public void setS3Object(String s3Object) {
        this.s3Object = s3Object;
    }

    public String getS3ObjectVersion() {
        return s3ObjectVersion;
    }

    /**
     * The version of the S3 object of the document, for a bucket with versioning enabled. If not set, the current
     * version is read. It is used only when the document is an S3 object, and takes precedence over the
     * CamelAwsTextractS3ObjectVersion header.
     */
    public void setS3ObjectVersion(String s3ObjectVersion) {
        this.s3ObjectVersion = s3ObjectVersion;
    }

    public Textract2Configuration copy() {
        try {
            return (Textract2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
