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
package org.apache.camel.component.huaweicloud.iam;

import com.huaweicloud.sdk.core.auth.GlobalCredentials;
import com.huaweicloud.sdk.core.http.HttpConfig;
import com.huaweicloud.sdk.iam.v3.IamClient;
import com.huaweicloud.sdk.iam.v3.region.IamRegion;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.huaweicloud.common.models.ServiceKeys;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * List, read and update the users and user groups of Huawei Cloud Identity and Access Management (IAM).
 */
@UriEndpoint(firstVersion = "3.11.0", scheme = "hwcloud-iam", title = "Huawei Identity and Access Management (IAM)",
             syntax = "hwcloud-iam:operation",
             category = { Category.CLOUD }, producerOnly = true)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "updateUser",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE,
                                                                 Carrier.POJO }),
                                          @BodyType.When(option = "operation", value = "updateGroup",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE,
                                                                 Carrier.POJO }) },
                                  description = "Not used by the list and get operations, which take the ids from the options"
                                                + " or the CamelHwCloudIamUserId and CamelHwCloudIamGroupId exchange properties."
                                                + " updateUser needs an UpdateUserOption of the Huawei Cloud SDK or its JSON, and"
                                                + " updateGroup a KeystoneUpdateGroupOption or its JSON, as text, bytes, a stream"
                                                + " or a file: another body fails"),
           producerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                   description = "The JSON of the result as text: the array of the users or the groups for"
                                                 + " listUsers, listGroups and getGroupUsers, the user or the group for getUser,"
                                                 + " updateUser and updateGroup. The keys are the field names of the IAM API, such"
                                                 + " as domain_id, as in the JSON of the request"))
public class IAMEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(IAMEndpoint.class);

    @UriPath(description = "The operation that the producer performs: listUsers, getUser, updateUser, listGroups, getGroupUsers"
                           + " or updateGroup. The CamelHwCloudIamOperation exchange property replaces this option.",
             displayName = "Operation", label = "producer",
             enums = "listUsers,getUser,updateUser,listGroups,getGroupUsers,updateGroup")
    @Metadata(required = true)
    private String operation;

    @UriParam(description = "The region ID of IAM, for example cn-north-4. The producer uses it to find the endpoint of IAM, and"
                            + " fails to start the client when the Huawei Cloud SDK does not know the region for IAM.",
              displayName = "Service region")
    @Metadata(required = true)
    private String region;

    @UriParam(description = "The host name or IP address of the proxy server. The producer uses a proxy only when this option"
                            + " and the proxyPort option are set, and logs a warning when this option is set without the"
                            + " proxyPort option.",
              displayName = "Proxy server host", label = "proxy")
    @Metadata(required = false)
    private String proxyHost;

    @UriParam(description = "The port of the proxy server. The producer uses a proxy only when this option is above 0 and the"
                            + " proxyHost option is set.",
              displayName = "Proxy server port", label = "proxy")
    @Metadata(required = false)
    private int proxyPort;

    @UriParam(description = "The user name to authenticate with the proxy server. It is used only when the proxyHost and"
                            + " proxyPort options are set.",
              displayName = "Proxy user", security = "secret", label = "proxy")
    @Metadata(required = false)
    private String proxyUser;

    @UriParam(description = "The password to authenticate with the proxy server. It is used only when the proxyHost,"
                            + " proxyPort and proxyUser options are set.",
              displayName = "Proxy password", security = "secret", label = "proxy")
    @Metadata(required = false)
    private String proxyPassword;

    @UriParam(description = "Whether to skip the verification of the TLS certificate of the server. This makes the connection"
                            + " insecure: use it only for testing.",
              displayName = "SSL Verification Ignored",
              defaultValue = "false", label = "security", security = "insecure:ssl")
    @Metadata(required = false)
    private boolean ignoreSslVerification;

    @UriParam(description = "The AK/SK pair as an org.apache.camel.component.huaweicloud.common.models.ServiceKeys. When set,"
                            + " its accessKey and its secretKey replace the accessKey and secretKey options.",
              displayName = "Service Configuration",
              security = "secret", label = "security")
    @Metadata(required = false)
    private ServiceKeys serviceKeys;

    @UriParam(description = "The access key ID (AK) of the Huawei Cloud credentials. Not used when the serviceKeys option is"
                            + " set.",
              displayName = "API access key (AK)", security = "secret", label = "security")
    @Metadata(required = false)
    private String accessKey;

    @UriParam(description = "The secret access key (SK) of the Huawei Cloud credentials. Not used when the serviceKeys option is"
                            + " set.",
              displayName = "API secret key (SK)", security = "secret", label = "security")
    @Metadata(required = false)
    private String secretKey;

    @UriParam(description = "The ID of the IAM user for getUser and updateUser, which fail without it. The"
                            + " CamelHwCloudIamUserId exchange property replaces this option.",
              displayName = "User ID")
    @Metadata(required = false)
    private String userId;

    @UriParam(description = "The ID of the user group for getGroupUsers and updateGroup, which fail without it. The"
                            + " CamelHwCloudIamGroupId exchange property replaces this option.",
              displayName = "Group ID")
    @Metadata(required = false)
    private String groupId;

    private IamClient iamClient;

    public IAMEndpoint() {
    }

    public IAMEndpoint(String uri, String operation, IAMComponent component) {
        super(uri, component);
        this.operation = operation;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new IAMProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot receive messages from this endpoint");
    }

    public String getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs: listUsers, getUser, updateUser, listGroups, getGroupUsers or
     * updateGroup. The CamelHwCloudIamOperation exchange property replaces this option.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The region ID of IAM, for example cn-north-4. The producer uses it to find the endpoint of IAM, and fails to
     * start the client when the Huawei Cloud SDK does not know the region for IAM.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name or IP address of the proxy server. The producer uses a proxy only when this option and the
     * proxyPort option are set, and logs a warning when this option is set without the proxyPort option.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public int getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy server. The producer uses a proxy only when this option is above 0 and the proxyHost option
     * is set.
     */
    public void setProxyPort(int proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getProxyUser() {
        return proxyUser;
    }

    /**
     * The user name to authenticate with the proxy server. It is used only when the proxyHost and proxyPort options are
     * set.
     */
    public void setProxyUser(String proxyUser) {
        this.proxyUser = proxyUser;
    }

    public String getProxyPassword() {
        return proxyPassword;
    }

    /**
     * The password to authenticate with the proxy server. It is used only when the proxyHost, proxyPort and proxyUser
     * options are set.
     */
    public void setProxyPassword(String proxyPassword) {
        this.proxyPassword = proxyPassword;
    }

    public boolean isIgnoreSslVerification() {
        return ignoreSslVerification;
    }

    /**
     * Whether to skip the verification of the TLS certificate of the server. This makes the connection insecure: use it
     * only for testing.
     */
    public void setIgnoreSslVerification(boolean ignoreSslVerification) {
        this.ignoreSslVerification = ignoreSslVerification;
    }

    public ServiceKeys getServiceKeys() {
        return serviceKeys;
    }

    /**
     * The AK/SK pair as an org.apache.camel.component.huaweicloud.common.models.ServiceKeys. When set, its accessKey
     * and its secretKey replace the accessKey and secretKey options.
     */
    public void setServiceKeys(ServiceKeys serviceKeys) {
        this.serviceKeys = serviceKeys;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID (AK) of the Huawei Cloud credentials. Not used when the serviceKeys option is set.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key (SK) of the Huawei Cloud credentials. Not used when the serviceKeys option is set.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getUserId() {
        return userId;
    }

    /**
     * The ID of the IAM user for getUser and updateUser, which fail without it. The CamelHwCloudIamUserId exchange
     * property replaces this option.
     */
    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getGroupId() {
        return groupId;
    }

    /**
     * The ID of the user group for getGroupUsers and updateGroup, which fail without it. The CamelHwCloudIamGroupId
     * exchange property replaces this option.
     */
    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public IamClient getIamClient() {
        return iamClient;
    }

    public void setIamClient(IamClient iamClient) {
        this.iamClient = iamClient;
    }

    /**
     * Initialize and return a new IAM Client
     *
     * @return
     */
    public IamClient initClient() {
        if (iamClient != null) {
            return iamClient;
        }

        // check for mandatory AK/SK in ServiceKeys object or in endpoint
        if (ObjectHelper.isEmpty(getServiceKeys()) && ObjectHelper.isEmpty(getAccessKey())) {
            throw new IllegalArgumentException("Authentication parameter 'access key (AK)' not found");
        }
        if (ObjectHelper.isEmpty(getServiceKeys()) && ObjectHelper.isEmpty(getSecretKey())) {
            throw new IllegalArgumentException("Authentication parameter 'secret key (SK)' not found");
        }

        // setup AK/SK credential information. AK/SK provided through ServiceKeys overrides the AK/SK passed through the endpoint
        GlobalCredentials auth = new GlobalCredentials()
                .withAk(getServiceKeys() != null
                        ? getServiceKeys().getAccessKey()
                        : getAccessKey())
                .withSk(getServiceKeys() != null
                        ? getServiceKeys().getSecretKey()
                        : getSecretKey());

        // setup http information (including proxy information if provided)
        HttpConfig httpConfig = HttpConfig.getDefaultHttpConfig();
        httpConfig.withIgnoreSSLVerification(isIgnoreSslVerification());
        if (ObjectHelper.isNotEmpty(getProxyHost()) && getProxyPort() <= 0) {
            LOG.warn("The proxyHost option is set without a proxyPort above 0: the proxy is not used, and IAM is called"
                     + " directly. Set the proxyPort option to use the proxy {}.",
                    getProxyHost());
        }
        if (ObjectHelper.isNotEmpty(getProxyHost())
                && getProxyPort() > 0) {
            httpConfig.withProxyHost(getProxyHost())
                    .withProxyPort(getProxyPort());

            if (ObjectHelper.isNotEmpty(getProxyUser())) {
                httpConfig.withProxyUsername(getProxyUser());
                if (ObjectHelper.isNotEmpty(getProxyPassword())) {
                    httpConfig.withProxyPassword(getProxyPassword());
                }
            }
        }

        // Build IamClient with mandatory region parameter.
        if (ObjectHelper.isNotEmpty(getRegion())) {
            return IamClient.newBuilder()
                    .withCredential(auth)
                    .withHttpConfig(httpConfig)
                    .withRegion(IamRegion.valueOf(getRegion()))
                    .build();
        } else {
            throw new IllegalArgumentException("Region not found");
        }
    }
}
