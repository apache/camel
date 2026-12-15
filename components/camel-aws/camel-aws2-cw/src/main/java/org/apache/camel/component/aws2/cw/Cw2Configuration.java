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
package org.apache.camel.component.aws2.cw;

import java.time.Instant;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;

@UriParams
public class Cw2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "The CloudWatch namespace of the metrics, for example MyApp/Orders. putMetricData puts the metric"
                           + " data into it, listMetrics lists only the metrics of it, and describeAlarmsForMetric looks up"
                           + " the metric in it. The CamelAwsCwMetricNamespace header replaces it. putMetricData fails for a"
                           + " namespace that starts with AWS/, which CloudWatch reserves for the metrics of AWS services.")
    @Metadata(required = true)
    private String namespace;
    @UriParam(defaultValue = "putMetricData",
              description = "The operation that the producer performs: putMetricData puts metric data, listMetrics lists"
                            + " metrics, describeAlarms describes alarms, and describeAlarmsForMetric describes the alarms"
                            + " of one metric. The CamelAwsCwOperation header replaces this option.")
    private Cw2Operations operation = Cw2Operations.putMetricData;
    @UriParam(description = "To use a custom software.amazon.awssdk.services.cloudwatch.CloudWatchClient, which is autowired"
                            + " when the registry has a single one. When this option is set, the credentials, region, proxy,"
                            + " endpoint override and trustAllCertificates options are not used. The endpoint does not"
                            + " close a client that is set or autowired.")
    @Metadata(label = "advanced", autowired = true)
    private CloudWatchClient amazonCwClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless amazonCwClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless amazonCwClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(description = "The metric name. putMetricData uses it for the metric that it builds when the body is not a"
                            + " MetricDatum, listMetrics lists only the metrics with this name, and describeAlarmsForMetric,"
                            + " which requires a metric name, describes the alarms of this metric. The CamelAwsCwMetricName"
                            + " header replaces it.")
    private String name;
    @UriParam(description = "The value of the metric that putMetricData builds when the body is not a MetricDatum. The"
                            + " CamelAwsCwMetricValue header replaces it, and the value is 1 when neither is set. CloudWatch"
                            + " rejects NaN, infinity, and values outside the range -2^360 to 2^360.")
    private Double value;
    @UriParam(description = "The unit of the metric that putMetricData builds when the body is not a MetricDatum: the name"
                            + " of a StandardUnit of CloudWatch, such as Count, Bytes, Percent or Kilobytes/Second, or its"
                            + " constant name, such as KILOBYTES_SECOND, in any case. An unknown unit fails the exchange. The"
                            + " CamelAwsCwMetricUnit header replaces it, and the unit is Count when neither is set.")
    private String unit;
    @UriParam(description = "The timestamp of the metric that putMetricData builds when the body is not a MetricDatum, as"
                            + " an ISO-8601 instant such as 2026-11-18T22:00:00Z. The CamelAwsCwMetricTimestamp header"
                            + " replaces it. If neither is set, CloudWatch uses the time it receives the data. CloudWatch"
                            + " accepts timestamps from up to two weeks in the past to up to two hours in the future.")
    private Instant timestamp;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol of the proxy that the CloudWatch client uses. It is used only when the proxyHost"
                            + " and proxyPort options are both set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the CloudWatch client uses. The client uses a proxy only when"
                            + " the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the CloudWatch client uses. The client uses a proxy only when the"
                            + " proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The ID of the AWS region of CloudWatch, in lower case, for example eu-west-1 (the value of"
                            + " Region.EU_WEST_1.id()). If not set, the AWS SDK resolves the region itself, for example from"
                            + " the AWS_REGION environment variable.")
    private String region;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the CloudWatch client accepts any TLS certificate of the server without checking it."
                            + " It applies whether or not the endpoint is overridden. Use it only for tests, for example"
                            + " with a local emulator.")
    private boolean trustAllCertificates;
    @UriParam(defaultValue = "false",
              description = "Whether the CloudWatch client sends the requests to the URI of the uriEndpointOverride option"
                            + " instead of the CloudWatch endpoint of the region. It has no effect when uriEndpointOverride"
                            + " is not set.")
    private boolean overrideEndpoint;
    @UriParam(description = "The URI that the CloudWatch client sends the requests to, for example http://localhost:4566"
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

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless amazonCwClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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
     * unless amazonCwClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is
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

    public String getName() {
        return name;
    }

    /**
     * The metric name. putMetricData uses it for the metric that it builds when the body is not a MetricDatum,
     * listMetrics lists only the metrics with this name, and describeAlarmsForMetric, which requires a metric name,
     * describes the alarms of this metric. The CamelAwsCwMetricName header replaces it.
     */
    public void setName(String name) {
        this.name = name;
    }

    public Double getValue() {
        return value;
    }

    /**
     * The value of the metric that putMetricData builds when the body is not a MetricDatum. The CamelAwsCwMetricValue
     * header replaces it, and the value is 1 when neither is set. CloudWatch rejects NaN, infinity, and values outside
     * the range -2^360 to 2^360.
     */
    public void setValue(Double value) {
        this.value = value;
    }

    public String getUnit() {
        return unit;
    }

    /**
     * The unit of the metric that putMetricData builds when the body is not a MetricDatum: the name of a StandardUnit
     * of CloudWatch, such as Count, Bytes, Percent or Kilobytes/Second, or its constant name, such as KILOBYTES_SECOND,
     * in any case. An unknown unit fails the exchange. The CamelAwsCwMetricUnit header replaces it, and the unit is
     * Count when neither is set.
     */
    public void setUnit(String unit) {
        this.unit = unit;
    }

    public String getNamespace() {
        return namespace;
    }

    /**
     * The CloudWatch namespace of the metrics, for example MyApp/Orders. putMetricData puts the metric data into it,
     * listMetrics lists only the metrics of it, and describeAlarmsForMetric looks up the metric in it. The
     * CamelAwsCwMetricNamespace header replaces it. putMetricData fails for a namespace that starts with AWS/, which
     * CloudWatch reserves for the metrics of AWS services.
     */
    public void setNamespace(String namespace) {
        this.namespace = namespace;
    }

    public Cw2Operations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs: putMetricData puts metric data, listMetrics lists metrics,
     * describeAlarms describes alarms, and describeAlarmsForMetric describes the alarms of one metric. The
     * CamelAwsCwOperation header replaces this option.
     */
    public void setOperation(Cw2Operations operation) {
        this.operation = operation;
    }

    /**
     * The timestamp of the metric that putMetricData builds when the body is not a MetricDatum, as an ISO-8601 instant
     * such as 2026-11-18T22:00:00Z. The CamelAwsCwMetricTimestamp header replaces it. If neither is set, CloudWatch
     * uses the time it receives the data. CloudWatch accepts timestamps from up to two weeks in the past to up to two
     * hours in the future.
     */
    public void setTimestamp(Instant timestamp) {
        this.timestamp = timestamp;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public CloudWatchClient getAmazonCwClient() {
        return amazonCwClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.cloudwatch.CloudWatchClient, which is autowired when the registry
     * has a single one. When this option is set, the credentials, region, proxy, endpoint override and
     * trustAllCertificates options are not used. The endpoint does not close a client that is set or autowired.
     */
    public void setAmazonCwClient(CloudWatchClient amazonCwClient) {
        this.amazonCwClient = amazonCwClient;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol of the proxy that the CloudWatch client uses. It is used only when the proxyHost and proxyPort
     * options are both set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the CloudWatch client uses. The client uses a proxy only when the proxyPort
     * option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the CloudWatch client uses. The client uses a proxy only when the proxyHost option is
     * set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The ID of the AWS region of CloudWatch, in lower case, for example eu-west-1 (the value of
     * Region.EU_WEST_1.id()). If not set, the AWS SDK resolves the region itself, for example from the AWS_REGION
     * environment variable.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the CloudWatch client accepts any TLS certificate of the server without checking it. It applies whether
     * or not the endpoint is overridden. Use it only for tests, for example with a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether the CloudWatch client sends the requests to the URI of the uriEndpointOverride option instead of the
     * CloudWatch endpoint of the region. It has no effect when uriEndpointOverride is not set.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI that the CloudWatch client sends the requests to, for example http://localhost:4566 for a local emulator.
     * It is used only when overrideEndpoint is true.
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

    public Cw2Configuration copy() {
        try {
            return (Cw2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
