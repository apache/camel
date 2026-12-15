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
package org.apache.camel.component.aws.parameterstore;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.ssm.SsmClient;

@UriParams
public class ParameterStoreConfiguration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "A logical name of your choice for the endpoint. The producer does not send it to Parameter"
                           + " Store.")
    @Metadata(required = true)
    private String label;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.ssm.SsmClient. When this option is set or"
                            + " autowired, the credentials, region, proxy, endpoint override and trustAllCertificates"
                            + " options are not used to build a client. The Camel endpoint does not close a client that is"
                            + " set or autowired.")
    @Metadata(autowired = true)
    private SsmClient ssmClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. It is not"
                            + " used when useDefaultCredentialsProvider or useProfileCredentialsProvider is true. Creating"
                            + " the endpoint fails when neither accessKey and secretKey, nor the ssmClient option, nor one"
                            + " of the useDefaultCredentialsProvider, useProfileCredentialsProvider and"
                            + " useSessionCredentials options is set.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. It is"
                            + " not used when useDefaultCredentialsProvider or useProfileCredentialsProvider is true.")
    private String secretKey;

    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is used"
                            + " only when useSessionCredentials is true, together with the accessKey and secretKey options.")
    private String sessionToken;
    @UriParam(description = "The operation that the producer performs. The CamelAwsParameterStoreOperation header replaces"
                            + " this option.")
    @Metadata(required = true)
    private ParameterStoreOperations operation;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the HTTP client of the SSM client uses to connect to the proxy. It is used"
                            + " only when the proxyHost and proxyPort options are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the HTTP client of the SSM client connects through. The proxy"
                            + " is used only when the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the HTTP client of the SSM client connects through. The proxy is"
                            + " used only when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(description = "The AWS region of Parameter Store, as a region ID such as eu-west-1, which is the value of"
                            + " Region.EU_WEST_1.id(). Parameters are stored per region. If not set, the AWS SDK takes the"
                            + " region from its default region provider chain, for example the AWS_REGION environment"
                            + " variable.",
              enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global")
    private String region;
    @UriParam(description = "Whether the body is the request object of the AWS SDK for the operation, such as a"
                            + " GetParameterRequest or a PutParameterRequest, which the producer sends as it is. The headers"
                            + " that give the input of the operation, such as CamelAwsParameterStoreName, are then not used,"
                            + " and a body of another type fails the exchange. Use it for request fields that have no"
                            + " header, such as the nextToken to read the next page of a result.")
    private boolean pojoRequest;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the HTTP client of the SSM client trusts every TLS certificate without checking it. It"
                            + " applies to any endpoint, not only to an overridden one, so use it only for testing, for"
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

    @UriParam(defaultValue = "false",
              description = "Whether to load the credentials from a profile of the AWS shared credentials and config files,"
                            + " the one of the profileCredentialsName option. It is not used when useDefaultCredentialsProvider"
                            + " is true, and it takes precedence over the session and static credentials.")
    private boolean useProfileCredentialsProvider;

    @UriParam(label = "security",
              description = "Whether to use temporary credentials made of the accessKey, secretKey and sessionToken options,"
                            + " for example those of an assumed IAM role. It is not used when useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true.")
    private boolean useSessionCredentials;

    @UriParam(description = "The name of the profile in the AWS shared credentials and config files, used when"
                            + " useProfileCredentialsProvider is true. If not set, the AWS SDK uses its default profile, which"
                            + " the AWS_PROFILE environment variable can change.")
    private String profileCredentialsName;

    public SsmClient getSsmClient() {
        return ssmClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.ssm.SsmClient. When this option is set or autowired, the
     * credentials, region, proxy, endpoint override and trustAllCertificates options are not used to build a client.
     * The Camel endpoint does not close a client that is set or autowired.
     */
    public void setSsmClient(SsmClient ssmClient) {
        this.ssmClient = ssmClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. It is not used when
     * useDefaultCredentialsProvider or useProfileCredentialsProvider is true. Creating the endpoint fails when neither
     * accessKey and secretKey, nor the ssmClient option, nor one of the useDefaultCredentialsProvider,
     * useProfileCredentialsProvider and useSessionCredentials options is set.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key of the AWS credentials, used together with the accessKey option. It is not used when
     * useDefaultCredentialsProvider or useProfileCredentialsProvider is true.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    /**
     * The session token of temporary AWS credentials, for example of an assumed IAM role. It is used only when
     * useSessionCredentials is true, together with the accessKey and secretKey options.
     */
    public void setSessionToken(String sessionToken) {
        this.sessionToken = sessionToken;
    }

    public ParameterStoreOperations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsParameterStoreOperation header replaces this option.
     */
    public void setOperation(ParameterStoreOperations operation) {
        this.operation = operation;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the HTTP client of the SSM client uses to connect to the proxy. It is used only when the
     * proxyHost and proxyPort options are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the HTTP client of the SSM client connects through. The proxy is used only when
     * the proxyPort option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the HTTP client of the SSM client connects through. The proxy is used only when the
     * proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Parameter Store, as a region ID such as eu-west-1, which is the value of Region.EU_WEST_1.id().
     * Parameters are stored per region. If not set, the AWS SDK takes the region from its default region provider
     * chain, for example the AWS_REGION environment variable.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the body is the request object of the AWS SDK for the operation, such as a GetParameterRequest or a
     * PutParameterRequest, which the producer sends as it is. The headers that give the input of the operation, such as
     * CamelAwsParameterStoreName, are then not used, and a body of another type fails the exchange. Use it for request
     * fields that have no header, such as the nextToken to read the next page of a result.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the HTTP client of the SSM client trusts every TLS certificate without checking it. It applies to any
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
    public void setUseDefaultCredentialsProvider(boolean useDefaultCredentialsProvider) {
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

    public ParameterStoreConfiguration copy() {
        try {
            return (ParameterStoreConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
