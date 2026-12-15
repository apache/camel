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
package org.apache.camel.component.aws2.translate;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.translate.TranslateClient;

@UriParams
public class Translate2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "A logical name of the endpoint, which you choose freely. The producer does not use it: the"
                           + " languages and the text are given by the options, the headers and the body.")
    @Metadata(required = true)
    private String label;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.translate.TranslateClient, which is"
                            + " autowired when the registry has a single one. When this option is set, the credentials,"
                            + " region, proxy, endpoint override and trustAllCertificates options are not used. The"
                            + " endpoint does not close a client that is set or autowired.")
    @Metadata(autowired = true)
    private TranslateClient translateClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless translateClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless translateClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(defaultValue = "translateText",
              description = "The operation that the producer performs. translateText is the only operation. The"
                            + " CamelAwsTranslateOperation header replaces this option.")
    @Metadata(required = true)
    private Translate2Operations operation = Translate2Operations.translateText;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the HTTP client of Amazon Translate uses to connect to the proxy. It is"
                            + " used only when the proxyHost and proxyPort options are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the HTTP client of Amazon Translate connects through. The"
                            + " proxy is used only when the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the HTTP client of Amazon Translate connects through. The proxy"
                            + " is used only when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(description = "The language code of the text to translate, such as en, fr-CA or zh-TW, from the supported"
                            + " languages of Amazon Translate, or auto to let Amazon Translate detect the language. If not"
                            + " set, the CamelAwsTranslateSourceLanguage header is used, and the producer fails when"
                            + " neither is set. It is not used when autodetectSourceLanguage or pojoRequest is true.")
    private String sourceLanguage;
    @UriParam(description = "The language code of the language to translate the text into, such as de, fr-CA or zh-TW,"
                            + " from the supported languages of Amazon Translate. If not set, the"
                            + " CamelAwsTranslateTargetLanguage header is used, and the producer fails when neither is"
                            + " set. It is not used when pojoRequest is true.")
    private String targetLanguage;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The AWS region of Amazon Translate, as a region ID such as eu-west-1, which is the value of"
                            + " Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is"
                            + " used. Amazon Translate is not available in every region.")
    private String region;
    @UriParam(description = "Whether Amazon Translate detects the language of the text. The producer then sends auto as"
                            + " the source language code, and Amazon Translate detects the language with Amazon"
                            + " Comprehend, which must be available in the region; when the detection has a low"
                            + " confidence, the request fails with a DetectedLanguageLowConfidenceException. The"
                            + " sourceLanguage option and the CamelAwsTranslateSourceLanguage header are then not used,"
                            + " and the detected language is not returned. It is not used when pojoRequest is true.")
    private boolean autodetectSourceLanguage;
    @UriParam(description = "Whether the body is a TranslateTextRequest of the AWS SDK, for example to use the"
                            + " formality, profanity or brevity settings, which have no option. If true, the producer sends"
                            + " that request as it is, without the language options, autodetectSourceLanguage or the"
                            + " headers, and a body of another type fails. If false, the producer builds the request from"
                            + " the text of the body, the options and the headers.")
    private boolean pojoRequest;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the HTTP client of Amazon Translate trusts every TLS certificate without checking"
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

    public TranslateClient getTranslateClient() {
        return translateClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.translate.TranslateClient, which is autowired when the registry
     * has a single one. When this option is set, the credentials, region, proxy, endpoint override and
     * trustAllCertificates options are not used. The endpoint does not close a client that is set or autowired.
     */
    public void setTranslateClient(TranslateClient translateClient) {
        this.translateClient = translateClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless translateClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * unless translateClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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

    public Translate2Operations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. translateText is the only operation. The CamelAwsTranslateOperation
     * header replaces this option.
     */
    public void setOperation(Translate2Operations operation) {
        this.operation = operation;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the HTTP client of Amazon Translate uses to connect to the proxy. It is used only when the
     * proxyHost and proxyPort options are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the HTTP client of Amazon Translate connects through. The proxy is used only when
     * the proxyPort option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the HTTP client of Amazon Translate connects through. The proxy is used only when the
     * proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Amazon Translate, as a region ID such as eu-west-1, which is the value of
     * Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is used. Amazon Translate is
     * not available in every region.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public boolean isAutodetectSourceLanguage() {
        return autodetectSourceLanguage;
    }

    /**
     * Whether Amazon Translate detects the language of the text. The producer then sends auto as the source language
     * code, and Amazon Translate detects the language with Amazon Comprehend, which must be available in the region;
     * when the detection has a low confidence, the request fails with a DetectedLanguageLowConfidenceException. The
     * sourceLanguage option and the CamelAwsTranslateSourceLanguage header are then not used, and the detected language
     * is not returned. It is not used when pojoRequest is true.
     */
    public void setAutodetectSourceLanguage(boolean autodetectSourceLanguage) {
        this.autodetectSourceLanguage = autodetectSourceLanguage;
    }

    public String getSourceLanguage() {
        return sourceLanguage;
    }

    /**
     * The language code of the text to translate, such as en, fr-CA or zh-TW, from the supported languages of Amazon
     * Translate, or auto to let Amazon Translate detect the language. If not set, the CamelAwsTranslateSourceLanguage
     * header is used, and the producer fails when neither is set. It is not used when autodetectSourceLanguage or
     * pojoRequest is true.
     */
    public void setSourceLanguage(String sourceLanguage) {
        this.sourceLanguage = sourceLanguage;
    }

    public String getTargetLanguage() {
        return targetLanguage;
    }

    /**
     * The language code of the language to translate the text into, such as de, fr-CA or zh-TW, from the supported
     * languages of Amazon Translate. If not set, the CamelAwsTranslateTargetLanguage header is used, and the producer
     * fails when neither is set. It is not used when pojoRequest is true.
     */
    public void setTargetLanguage(String targetLanguage) {
        this.targetLanguage = targetLanguage;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the body is a TranslateTextRequest of the AWS SDK, for example to use the formality, profanity or brevity
     * settings, which have no option. If true, the producer sends that request as it is, without the language options,
     * autodetectSourceLanguage or the headers, and a body of another type fails. If false, the producer builds the
     * request from the text of the body, the options and the headers.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the HTTP client of Amazon Translate trusts every TLS certificate without checking it. It applies to any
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

    public Translate2Configuration copy() {
        try {
            return (Translate2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
