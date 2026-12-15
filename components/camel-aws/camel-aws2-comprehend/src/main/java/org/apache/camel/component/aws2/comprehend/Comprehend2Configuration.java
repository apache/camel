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
package org.apache.camel.component.aws2.comprehend;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.comprehend.ComprehendClient;

@UriParams
public class Comprehend2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "A logical name of the endpoint, which you choose freely. The producer does not use it: the"
                           + " operation and its input are given by the options, the headers and the body.")
    @Metadata(required = true)
    private String label;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.comprehend.ComprehendClient, which is"
                            + " autowired when the registry has a single one. When this option is set, the credentials,"
                            + " region, proxy, endpoint override and trustAllCertificates options are not used. The"
                            + " endpoint does not close a client that is set or autowired.")
    @Metadata(autowired = true)
    private ComprehendClient comprehendClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless comprehendClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless comprehendClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(defaultValue = "detectDominantLanguage",
              description = "The operation that the producer performs. The CamelAwsComprehendOperation header replaces"
                            + " this option.")
    @Metadata(required = true)
    private Comprehend2Operations operation = Comprehend2Operations.detectDominantLanguage;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the HTTP client of Amazon Comprehend uses to connect to the proxy. It is"
                            + " used only when the proxyHost and proxyPort options are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the HTTP client of Amazon Comprehend connects through. The"
                            + " proxy is used only when the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the HTTP client of Amazon Comprehend connects through. The proxy"
                            + " is used only when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The AWS region of Amazon Comprehend, as a region ID such as eu-west-1, which is the value of"
                            + " Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is"
                            + " used. Amazon Comprehend is not available in every region.")
    private String region;
    @UriParam(description = "The language of the text, as a language code of Amazon Comprehend: en, es, fr, de, it, pt,"
                            + " ar, hi, ja, ko, zh or zh-TW. Some operations support fewer of them, such as detectSyntax and"
                            + " detectToxicContent. It is"
                            + " required for every operation except detectDominantLanguage and classifyDocument, which"
                            + " do not use it. The CamelAwsComprehendLanguageCode header replaces this option. It is"
                            + " not used when pojoRequest is true.")
    private String languageCode;
    @UriParam(description = "The ARN of the Amazon Comprehend endpoint that classifies the text, for example the"
                            + " endpoint of a custom document classifier. It is required for classifyDocument and"
                            + " not used by the other operations. The CamelAwsComprehendEndpointArn header replaces this"
                            + " option. It is not used when pojoRequest is true.")
    private String endpointArn;
    @UriParam(description = "Whether the body is the request of the AWS SDK for the operation, such as a"
                            + " DetectSentimentRequest for detectSentiment. If true, the producer sends that request as it"
                            + " is, without the languageCode and endpointArn options or their headers, and a body of"
                            + " another type fails. If false, the producer builds the request from the text of the body,"
                            + " the options and the headers.")
    private boolean pojoRequest;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the HTTP client of Amazon Comprehend trusts every TLS certificate without checking"
                            + " it. It applies to any endpoint, not only to an overridden one, so use it only for testing,"
                            + " for example against a local emulator.")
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

    public ComprehendClient getComprehendClient() {
        return comprehendClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.comprehend.ComprehendClient, which is autowired when the registry
     * has a single one. When this option is set, the credentials, region, proxy, endpoint override and
     * trustAllCertificates options are not used. The endpoint does not close a client that is set or autowired.
     */
    public void setComprehendClient(ComprehendClient comprehendClient) {
        this.comprehendClient = comprehendClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless comprehendClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * unless comprehendClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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

    public Comprehend2Operations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsComprehendOperation header replaces this option.
     */
    public void setOperation(Comprehend2Operations operation) {
        this.operation = operation;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the HTTP client of Amazon Comprehend uses to connect to the proxy. It is used only when the
     * proxyHost and proxyPort options are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the HTTP client of Amazon Comprehend connects through. The proxy is used only
     * when the proxyPort option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the HTTP client of Amazon Comprehend connects through. The proxy is used only when the
     * proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Amazon Comprehend, as a region ID such as eu-west-1, which is the value of
     * Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is used. Amazon Comprehend is
     * not available in every region.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public String getLanguageCode() {
        return languageCode;
    }

    /**
     * The language of the text, as a language code of Amazon Comprehend: en, es, fr, de, it, pt, ar, hi, ja, ko, zh or
     * zh-TW. Some operations support fewer of them, such as detectSyntax and detectToxicContent. It is required for
     * every operation except detectDominantLanguage and classifyDocument, which do not use it. The
     * CamelAwsComprehendLanguageCode header replaces this option. It is not used when pojoRequest is true.
     */
    public void setLanguageCode(String languageCode) {
        this.languageCode = languageCode;
    }

    public String getEndpointArn() {
        return endpointArn;
    }

    /**
     * The ARN of the Amazon Comprehend endpoint that classifies the text, for example the endpoint of a custom document
     * classifier. It is required for classifyDocument and not used by the other operations. The
     * CamelAwsComprehendEndpointArn header replaces this option. It is not used when pojoRequest is true.
     */
    public void setEndpointArn(String endpointArn) {
        this.endpointArn = endpointArn;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the body is the request of the AWS SDK for the operation, such as a DetectSentimentRequest for
     * detectSentiment. If true, the producer sends that request as it is, without the languageCode and endpointArn
     * options or their headers, and a body of another type fails. If false, the producer builds the request from the
     * text of the body, the options and the headers.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the HTTP client of Amazon Comprehend trusts every TLS certificate without checking it. It applies to any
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
    // *************************************************
    //
    // *************************************************

    public Comprehend2Configuration copy() {
        try {
            return (Comprehend2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
