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
package org.apache.camel.component.aws2.lambda;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.lambda.LambdaClient;

@UriParams
public class Lambda2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriParam(defaultValue = "invokeFunction",
              description = "The operation that the producer performs. The CamelAwsLambdaOperation header replaces this"
                            + " option.")
    private Lambda2Operations operation = Lambda2Operations.invokeFunction;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless awsLambdaClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless awsLambdaClient is set or useDefaultCredentialsProvider or"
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
              description = "The ID of the AWS region of the Lambda service, in lower case, for example eu-west-1 (the"
                            + " value of Region.EU_WEST_1.id()). If not set, the AWS SDK resolves the region itself, for"
                            + " example from the AWS_REGION environment variable.")
    private String region;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol of the proxy that the Lambda client uses. It is used only when the proxyHost"
                            + " and proxyPort options are both set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the Lambda client uses. The client uses a proxy only when"
                            + " the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the Lambda client uses. The client uses a proxy only when the"
                            + " proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.lambda.LambdaClient, which is autowired when"
                            + " the registry has a single one. When this option is set, the credentials, region, proxy,"
                            + " endpoint override and trustAllCertificates options are not used. The endpoint does not"
                            + " close a client that is set or autowired.")
    @Metadata(autowired = true)
    private LambdaClient awsLambdaClient;
    @UriParam(description = "Whether the body is the request of the AWS SDK for the operation, such as an InvokeRequest"
                            + " for invokeFunction or a CreateFunctionRequest for createFunction. If true, the producer"
                            + " sends that request as it is, without the function of the endpoint, the invocationType and"
                            + " logType options or the headers, and a body of another type fails. If false, the producer"
                            + " builds the request from the endpoint, its options and the headers.")
    private boolean pojoRequest;
    @UriParam(label = "producer", enums = "RequestResponse,Event,DryRun", defaultValue = "RequestResponse",
              description = "How invokeFunction invokes the function. RequestResponse waits until the function has"
                            + " finished and gives its result. Event queues the event for an asynchronous invocation and"
                            + " answers at once with status code 202 and an empty body. DryRun only checks that the"
                            + " function can be invoked (status code 204). The CamelAwsLambdaInvocationType header"
                            + " overrides it per message. Not used with pojoRequest.")
    private String invocationType = "RequestResponse";
    @UriParam(label = "producer", enums = "None,Tail", defaultValue = "None",
              description = "Set to Tail to get the last 4 KB of the execution log of a RequestResponse invocation in the"
                            + " CamelAwsLambdaLogResult header (base64-encoded). The CamelAwsLambdaLogType header overrides"
                            + " it per message. Not used with pojoRequest.")
    private String logType = "None";
    @UriParam(label = "producer,security", defaultValue = "false", security = "insecure:dev", insecureValue = "true",
              description = "Whether createFunction and updateFunction may take the code of the function from the local"
                            + " .zip file named by the CamelAwsLambdaZipFile header. Disabled by default, and then a message"
                            + " with this header fails; set the file as the message body instead. Enable it only when the"
                            + " source of the header is trusted, since it lets a message choose the local file that is"
                            + " uploaded.")
    private boolean allowZipFileFromHeader;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the Lambda client accepts any TLS certificate of the server without checking it. It"
                            + " applies whether or not the endpoint is overridden. Use it only for tests, for example with"
                            + " a local emulator.")
    private boolean trustAllCertificates;
    @UriParam(description = "Whether the Lambda client sends the requests to the URI of the uriEndpointOverride option"
                            + " instead of the Lambda endpoint of the region. It has no effect when uriEndpointOverride is"
                            + " not set.")
    private boolean overrideEndpoint;
    @UriParam(description = "The URI that the Lambda client sends the requests to, for example http://localhost:4566 for"
                            + " a local emulator. It is used only when overrideEndpoint is true.")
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

    public LambdaClient getAwsLambdaClient() {
        return awsLambdaClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.lambda.LambdaClient, which is autowired when the registry has a
     * single one. When this option is set, the credentials, region, proxy, endpoint override and trustAllCertificates
     * options are not used. The endpoint does not close a client that is set or autowired.
     */
    public void setAwsLambdaClient(LambdaClient awsLambdaClient) {
        this.awsLambdaClient = awsLambdaClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless awsLambdaClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * unless awsLambdaClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * The ID of the AWS region of the Lambda service, in lower case, for example eu-west-1 (the value of
     * Region.EU_WEST_1.id()). If not set, the AWS SDK resolves the region itself, for example from the AWS_REGION
     * environment variable.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public Lambda2Operations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsLambdaOperation header replaces this option.
     */
    public void setOperation(Lambda2Operations operation) {
        this.operation = operation;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol of the proxy that the Lambda client uses. It is used only when the proxyHost and proxyPort options
     * are both set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the Lambda client uses. The client uses a proxy only when the proxyPort option is
     * set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the Lambda client uses. The client uses a proxy only when the proxyHost option is set
     * too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the body is the request of the AWS SDK for the operation, such as an InvokeRequest for invokeFunction or
     * a CreateFunctionRequest for createFunction. If true, the producer sends that request as it is, without the
     * function of the endpoint, the invocationType and logType options or the headers, and a body of another type
     * fails. If false, the producer builds the request from the endpoint, its options and the headers.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public String getInvocationType() {
        return invocationType;
    }

    /**
     * How invokeFunction invokes the function. RequestResponse waits until the function has finished and gives its
     * result. Event queues the event for an asynchronous invocation and answers at once with status code 202 and an
     * empty body. DryRun only checks that the function can be invoked (status code 204). The
     * CamelAwsLambdaInvocationType header overrides it per message. Not used with pojoRequest.
     */
    public void setInvocationType(String invocationType) {
        this.invocationType = invocationType;
    }

    public String getLogType() {
        return logType;
    }

    /**
     * Set to Tail to get the last 4 KB of the execution log of a RequestResponse invocation in the
     * CamelAwsLambdaLogResult header (base64-encoded). The CamelAwsLambdaLogType header overrides it per message. Not
     * used with pojoRequest.
     */
    public void setLogType(String logType) {
        this.logType = logType;
    }

    public boolean isAllowZipFileFromHeader() {
        return allowZipFileFromHeader;
    }

    /**
     * Whether createFunction and updateFunction may take the code of the function from the local .zip file named by the
     * CamelAwsLambdaZipFile header. Disabled by default, and then a message with this header fails; set the file as the
     * message body instead. Enable it only when the source of the header is trusted, since it lets a message choose the
     * local file that is uploaded.
     */
    public void setAllowZipFileFromHeader(boolean allowZipFileFromHeader) {
        this.allowZipFileFromHeader = allowZipFileFromHeader;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the Lambda client accepts any TLS certificate of the server without checking it. It applies whether or
     * not the endpoint is overridden. Use it only for tests, for example with a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether the Lambda client sends the requests to the URI of the uriEndpointOverride option instead of the Lambda
     * endpoint of the region. It has no effect when uriEndpointOverride is not set.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI that the Lambda client sends the requests to, for example http://localhost:4566 for a local emulator. It
     * is used only when overrideEndpoint is true.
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

    public Lambda2Configuration copy() {
        try {
            return (Lambda2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

}
