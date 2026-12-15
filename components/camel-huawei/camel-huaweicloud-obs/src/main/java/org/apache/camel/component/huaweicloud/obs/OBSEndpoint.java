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
package org.apache.camel.component.huaweicloud.obs;

import com.obs.services.HttpProxyConfiguration;
import com.obs.services.ObsClient;
import com.obs.services.ObsConfiguration;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.huaweicloud.common.models.ServiceKeys;
import org.apache.camel.component.huaweicloud.obs.constants.OBSHeaders;
import org.apache.camel.component.huaweicloud.obs.models.OBSRegion;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.ObjectHelper;

/**
 * Upload, download and list objects and manage buckets of Huawei Cloud Object Storage Service (OBS).
 */
@UriEndpoint(firstVersion = "3.12.0", scheme = "hwcloud-obs", title = "Huawei Object Storage Service (OBS)",
             syntax = "hwcloud-obs:operation",
             category = { Category.CLOUD }, headersClass = OBSHeaders.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.BYTES, javaType = "byte[]",
                                   description = "The content of the object as a byte array, one message per object, with its"
                                                 + " bucket, key and metadata in headers such as CamelHwCloudObsObjectKey, and the"
                                                 + " key in CamelFileName too. Folders are consumed too, with an empty body, unless"
                                                 + " includeFolders=false"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "putObject",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }),
                                          @BodyType.When(option = "operation", value = "createBucket",
                                                         carriers = { Carrier.TEXT, Carrier.POJO }),
                                          @BodyType.When(option = "operation", value = "listObjects",
                                                         carriers = { Carrier.TEXT, Carrier.POJO }) },
                                  description = "For putObject the content to upload: text, bytes, a stream or a file, such as"
                                                + " the file of a file consumer, whose name is the object name when objectName is"
                                                + " not set. A Map or a POJO fails: marshal it first. createBucket takes a"
                                                + " CreateBucketRequest of the OBS SDK or its JSON as text, and listObjects a"
                                                + " ListObjectsRequest or its JSON, and with another body use the options. The"
                                                + " other operations do not use the body"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "putObject", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "getObject", carriers = Carrier.BYTES,
                                                          javaType = "byte[]"),
                                           @BodyType.When(option = "operation", value = "listObjects", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "listBuckets", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "createBucket", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "deleteBucket", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "getBucketMetadata",
                                                          carriers = Carrier.TEXT, javaType = "java.lang.String") },
                                   description = "The JSON of the result as text: the PutObjectResult of putObject, the array of"
                                                 + " the objects or the buckets for listObjects and listBuckets, the bucket for"
                                                 + " createBucket, the response headers for deleteBucket and the metadata for"
                                                 + " getBucketMetadata. getObject gives the content of the object as a byte array"
                                                 + " with its metadata in headers. Unchanged after checkBucketExists, which sets the"
                                                 + " CamelHwCloudObsBucketExists exchange property"))
public class OBSEndpoint extends ScheduledPollEndpoint {

    @UriPath(description = "The operation that the producer performs: listBuckets, createBucket, deleteBucket,"
                           + " checkBucketExists, getBucketMetadata, listObjects, getObject or putObject. The"
                           + " CamelHwCloudObsOperation exchange property replaces this option. The consumer does not use it.",
             displayName = "Operation", label = "producer")
    @Metadata(required = true)
    private String operation;

    @UriParam(description = "The region ID of OBS, for example cn-north-1. When the endpoint option is not set,"
                            + " the client connects to the endpoint of the region, such as obs.cn-north-1.myhuaweicloud.com. Only these regions are"
                            + " accepted: af-south-1, ap-southeast-1, ap-southeast-2, ap-southeast-3, cn-east-2, cn-east-3,"
                            + " cn-north-1, cn-south-1, la-south-2, na-mexico-1, sa-argentina-1, sa-brazil-1, sa-chile-1 and"
                            + " sa-peru-1. For another region, set the endpoint option.",
              displayName = "Service region")
    @Metadata(required = true)
    private String region;

    @UriParam(description = "The endpoint of OBS, as a host name such as obs.cn-north-4.myhuaweicloud.com, optionally"
                            + " with http:// or https:// and a port. Without a scheme, HTTPS is used. When set, the region"
                            + " option is not used.",
              displayName = "Endpoint url")
    @Metadata(required = false)
    private String endpoint;

    @UriParam(description = "The host name or IP address of the HTTP proxy server. The client uses a proxy only when this"
                            + " option and the proxyPort option are both set.",
              displayName = "Proxy server host", label = "proxy")
    @Metadata(required = false)
    private String proxyHost;

    @UriParam(description = "The port of the proxy server. The client uses a proxy only when this option and the proxyHost"
                            + " option are both set.",
              displayName = "Proxy server port", label = "proxy")
    @Metadata(required = false)
    private int proxyPort;

    @UriParam(description = "The user name to authenticate with the proxy server, with basic authentication. It is used"
                            + " only when a proxy is used.",
              displayName = "Proxy user", security = "secret", label = "proxy")
    @Metadata(required = false)
    private String proxyUser;

    @UriParam(description = "The password to authenticate with the proxy server. It is used only when the proxyUser"
                            + " option is set.",
              displayName = "Proxy password", security = "secret",
              label = "proxy")
    @Metadata(required = false)
    private String proxyPassword;

    @UriParam(description = "Whether to skip the verification of the TLS certificate of OBS, so that the client trusts any"
                            + " certificate. When false, the certificate is checked against the default trust store of the JVM."
                            + " Skipping it makes the connection insecure: use it only for testing.",
              displayName = "SSL Verification Ignored", defaultValue = "false",
              label = "security", security = "insecure:ssl")
    @Metadata(required = false)
    private boolean ignoreSslVerification;

    @UriParam(description = "The AK/SK pair as an org.apache.camel.component.huaweicloud.common.models.ServiceKeys. When"
                            + " set, its accessKey and secretKey are used instead of the accessKey and secretKey options.",
              displayName = "Service Configuration",
              security = "secret", label = "security")
    @Metadata(required = false)
    private ServiceKeys serviceKeys;

    @UriParam(description = "The access key ID (AK) of the Huawei Cloud credentials. It is not used when the serviceKeys"
                            + " option is set.",
              displayName = "API access key (AK)", security = "secret",
              label = "security")
    @Metadata(required = true)
    private String accessKey;

    @UriParam(description = "The secret access key (SK) of the Huawei Cloud credentials. It is not used when the"
                            + " serviceKeys option is set.",
              displayName = "API secret key (SK)", security = "secret",
              label = "security")
    @Metadata(required = true)
    private String secretKey;

    @UriParam(description = "The name of the bucket. The consumer requires it and consumes the objects of this bucket. The"
                            + " producer performs the bucket and object operations on it, and the CamelHwCloudObsBucketName"
                            + " exchange property replaces it.",
              displayName = "Bucket Name", endpointIdentity = true)
    @Metadata(required = false)
    private String bucketName;

    @UriParam(description = "The name (key) of the object for the getObject and putObject operations. For putObject with a"
                            + " file in the body, the name of the file is used when this option is not set. The"
                            + " CamelHwCloudObsObjectName exchange property replaces this option. The consumer does not use it:"
                            + " see fileName.",
              displayName = "Object Name")
    @Metadata(required = false)
    private String objectName;

    @UriParam(description = "The location (region ID) of the bucket that the createBucket operation creates, and that"
                            + " putObject creates when the bucket does not exist. It defaults to cn-north-1 and must be one of"
                            + " the regions that the region option accepts. The CamelHwCloudObsBucketLocation exchange property"
                            + " replaces this option. createBucket does not use it when the body holds the request.",
              displayName = "Bucket Location",
              label = "producer")
    @Metadata(required = false)
    private String bucketLocation;

    private ObsClient obsClient;

    @UriParam(description = "Whether to copy each consumed object, under the same key, to the bucket of the"
                            + " destinationBucket option once its exchange is complete. The object is only copied: set"
                            + " deleteAfterRead too, to remove it from the source bucket. When the exchange fails, the object is"
                            + " not copied.",
              displayName = "Move After Read", defaultValue = "false", label = "consumer")
    @Metadata(required = false)
    private boolean moveAfterRead;

    @UriParam(description = "The bucket that moveAfterRead copies the consumed objects to, which is required with"
                            + " moveAfterRead. When the consumer starts, it creates this bucket in the location of the source"
                            + " bucket if it does not exist, and fails if it exists in another location.",
              displayName = "Destination Bucket", label = "consumer")
    @Metadata(required = false)
    private String destinationBucket;

    @UriParam(description = "The key of the one object to consume. The consumer then gets this object at each poll instead"
                            + " of listing the bucket, and does not use the prefix, delimiter and maxMessagesPerPoll options."
                            + " Without deleteAfterRead, the same object is consumed again at each poll.",
              displayName = "File Name",
              label = "consumer")
    @Metadata(required = false)
    private String fileName;

    @UriParam(description = "Consume only the objects whose key starts with this prefix. It is not used when fileName is"
                            + " set.",
              displayName = "Prefix",
              label = "consumer")
    @Metadata(required = false)
    private String prefix;

    @UriParam(description = "The delimiter, such as /, that groups the keys when the consumer lists the bucket: the"
                            + " objects whose key contains the delimiter after the prefix are grouped into common prefixes and"
                            + " are not consumed, so that only the objects directly under the prefix are consumed. It is not used"
                            + " when fileName is set.",
              displayName = "Delimiter", label = "consumer")
    @Metadata(required = false)
    private String delimiter;

    @UriParam(description = "Whether to consume the folders too, which are the objects whose key ends with /. When false,"
                            + " the folders are skipped. The objects in a folder are consumed either way.",
              displayName = "Include Folders", defaultValue = "true", label = "consumer")
    @Metadata(required = false)
    private boolean includeFolders = true;

    @UriParam(description = "Whether to delete each consumed object from the bucket once its exchange is complete. When the"
                            + " exchange fails, the object is not deleted. When false, the objects stay in the bucket and later"
                            + " polls consume them again.",
              displayName = "Delete after read", defaultValue = "false", label = "consumer")
    @Metadata(required = false)
    private boolean deleteAfterRead;

    @UriParam(description = "The maximum number of objects that each poll lists, which the consumer passes to OBS as"
                            + " the max-keys of the listing. OBS lists at most 1000 objects per request, and 1000 when this option"
                            + " is 0 or less. The folders that includeFolders=false skips, and the objects that a previous poll"
                            + " is still processing, count too. It is not used when fileName is set.",
              displayName = "Maximum messages per poll",
              defaultValue = "10", label = "consumer")
    @Metadata(required = false)
    private int maxMessagesPerPoll = 10;

    public OBSEndpoint() {
    }

    public OBSEndpoint(String uri, String operation, OBSComponent component) {
        super(uri, component);
        this.operation = operation;
    }

    public Producer createProducer() throws Exception {
        return new OBSProducer(this);
    }

    public Consumer createConsumer(Processor processor) throws Exception {
        OBSConsumer consumer = new OBSConsumer(this, processor);
        configureConsumer(consumer);
        consumer.setMaxMessagesPerPoll(maxMessagesPerPoll);
        return consumer;
    }

    public String getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs: listBuckets, createBucket, deleteBucket, checkBucketExists,
     * getBucketMetadata, listObjects, getObject or putObject. The CamelHwCloudObsOperation exchange property replaces
     * this option. The consumer does not use it.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The region ID of OBS, for example cn-north-1. When the endpoint option is not set, the client connects to the
     * endpoint of the region, such as obs.cn-north-1.myhuaweicloud.com. Only these regions are accepted: af-south-1,
     * ap-southeast-1, ap-southeast-2, ap-southeast-3, cn-east-2, cn-east-3, cn-north-1, cn-south-1, la-south-2,
     * na-mexico-1, sa-argentina-1, sa-brazil-1, sa-chile-1 and sa-peru-1. For another region, set the endpoint option.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public String getEndpoint() {
        return endpoint;
    }

    /**
     * The endpoint of OBS, as a host name such as obs.cn-north-4.myhuaweicloud.com, optionally with http:// or https://
     * and a port. Without a scheme, HTTPS is used. When set, the region option is not used.
     */
    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name or IP address of the HTTP proxy server. The client uses a proxy only when this option and the
     * proxyPort option are both set.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public int getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy server. The client uses a proxy only when this option and the proxyHost option are both
     * set.
     */
    public void setProxyPort(int proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getProxyUser() {
        return proxyUser;
    }

    /**
     * The user name to authenticate with the proxy server, with basic authentication. It is used only when a proxy is
     * used.
     */
    public void setProxyUser(String proxyUser) {
        this.proxyUser = proxyUser;
    }

    public String getProxyPassword() {
        return proxyPassword;
    }

    /**
     * The password to authenticate with the proxy server. It is used only when the proxyUser option is set.
     */
    public void setProxyPassword(String proxyPassword) {
        this.proxyPassword = proxyPassword;
    }

    public boolean isIgnoreSslVerification() {
        return ignoreSslVerification;
    }

    /**
     * Whether to skip the verification of the TLS certificate of OBS, so that the client trusts any certificate. When
     * false, the certificate is checked against the default trust store of the JVM. Skipping it makes the connection
     * insecure: use it only for testing.
     */
    public void setIgnoreSslVerification(boolean ignoreSslVerification) {
        this.ignoreSslVerification = ignoreSslVerification;
    }

    public ServiceKeys getServiceKeys() {
        return serviceKeys;
    }

    /**
     * The AK/SK pair as an org.apache.camel.component.huaweicloud.common.models.ServiceKeys. When set, its accessKey
     * and secretKey are used instead of the accessKey and secretKey options.
     */
    public void setServiceKeys(ServiceKeys serviceKeys) {
        this.serviceKeys = serviceKeys;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID (AK) of the Huawei Cloud credentials. It is not used when the serviceKeys option is set.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key (SK) of the Huawei Cloud credentials. It is not used when the serviceKeys option is set.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getBucketName() {
        return bucketName;
    }

    /**
     * The name of the bucket. The consumer requires it and consumes the objects of this bucket. The producer performs
     * the bucket and object operations on it, and the CamelHwCloudObsBucketName exchange property replaces it.
     */
    public void setBucketName(String bucketName) {
        this.bucketName = bucketName;
    }

    public String getBucketLocation() {
        return bucketLocation;
    }

    /**
     * The location (region ID) of the bucket that the createBucket operation creates, and that putObject creates when
     * the bucket does not exist. It defaults to cn-north-1 and must be one of the regions that the region option
     * accepts. The CamelHwCloudObsBucketLocation exchange property replaces this option. createBucket does not use it
     * when the body holds the request.
     */
    public void setBucketLocation(String bucketLocation) {
        this.bucketLocation = bucketLocation;
    }

    public ObsClient getObsClient() {
        return obsClient;
    }

    public void setObsClient(ObsClient obsClient) {
        this.obsClient = obsClient;
    }

    public boolean isMoveAfterRead() {
        return moveAfterRead;
    }

    /**
     * Whether to copy each consumed object, under the same key, to the bucket of the destinationBucket option once its
     * exchange is complete. The object is only copied: set deleteAfterRead too, to remove it from the source bucket.
     * When the exchange fails, the object is not copied.
     */
    public void setMoveAfterRead(boolean moveAfterRead) {
        this.moveAfterRead = moveAfterRead;
    }

    public String getDestinationBucket() {
        return destinationBucket;
    }

    /**
     * The bucket that moveAfterRead copies the consumed objects to, which is required with moveAfterRead. When the
     * consumer starts, it creates this bucket in the location of the source bucket if it does not exist, and fails if
     * it exists in another location.
     */
    public void setDestinationBucket(String destinationBucket) {
        this.destinationBucket = destinationBucket;
    }

    public String getFileName() {
        return fileName;
    }

    /**
     * The key of the one object to consume. The consumer then gets this object at each poll instead of listing the
     * bucket, and does not use the prefix, delimiter and maxMessagesPerPoll options. Without deleteAfterRead, the same
     * object is consumed again at each poll.
     */
    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getPrefix() {
        return prefix;
    }

    /**
     * Consume only the objects whose key starts with this prefix. It is not used when fileName is set.
     */
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getDelimiter() {
        return delimiter;
    }

    /**
     * The delimiter, such as /, that groups the keys when the consumer lists the bucket: the objects whose key contains
     * the delimiter after the prefix are grouped into common prefixes and are not consumed, so that only the objects
     * directly under the prefix are consumed. It is not used when fileName is set.
     */
    public void setDelimiter(String delimiter) {
        this.delimiter = delimiter;
    }

    public boolean isIncludeFolders() {
        return includeFolders;
    }

    /**
     * Whether to consume the folders too, which are the objects whose key ends with /. When false, the folders are
     * skipped. The objects in a folder are consumed either way.
     */
    public void setIncludeFolders(boolean includeFolders) {
        this.includeFolders = includeFolders;
    }

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Whether to delete each consumed object from the bucket once its exchange is complete. When the exchange fails,
     * the object is not deleted. When false, the objects stay in the bucket and later polls consume them again.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of objects that each poll lists, which the consumer passes to OBS as the max-keys of the
     * listing. OBS lists at most 1000 objects per request, and 1000 when this option is 0 or less. The folders that
     * includeFolders=false skips, and the objects that a previous poll is still processing, count too. It is not used
     * when fileName is set.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public String getObjectName() {
        return objectName;
    }

    /**
     * The name (key) of the object for the getObject and putObject operations. For putObject with a file in the body,
     * the name of the file is used when this option is not set. The CamelHwCloudObsObjectName exchange property
     * replaces this option. The consumer does not use it: see fileName.
     */
    public void setObjectName(String objectName) {
        this.objectName = objectName;
    }

    /**
     * Initialize and return a new OBS Client
     *
     * @return
     */
    public ObsClient initClient() {
        if (obsClient != null) {
            return obsClient;
        }

        // check for mandatory AK/SK in ServiceKeys object or in endpoint
        if (ObjectHelper.isEmpty(getServiceKeys()) && ObjectHelper.isEmpty(getAccessKey())) {
            throw new IllegalArgumentException("Authentication parameter 'access key (AK)' not found");
        }
        if (ObjectHelper.isEmpty(getServiceKeys()) && ObjectHelper.isEmpty(getSecretKey())) {
            throw new IllegalArgumentException("Authentication parameter 'secret key (SK)' not found");
        }

        ObsConfiguration obsConfiguration = buildObsConfiguration();

        // setup AK/SK credential information. AK/SK provided through ServiceKeys overrides the AK/SK passed through the endpoint
        String auth = getServiceKeys() != null
                ? getServiceKeys().getAccessKey()
                : getAccessKey();
        String secret = getServiceKeys() != null
                ? getServiceKeys().getSecretKey()
                : getSecretKey();

        return new ObsClient(auth, secret, obsConfiguration);
    }

    /**
     * Builds the {@link ObsConfiguration} for the OBS client from the endpoint options: the endpoint or region, an
     * optional HTTP proxy, and the TLS verification settings. {@code ignoreSslVerification} is the single switch for
     * TLS verification: by default ({@code false}) both the server certificate chain and the server host name are
     * verified; when {@code true}, neither is verified (the documented testing-only path).
     */
    ObsConfiguration buildObsConfiguration() {
        // build client with mandatory region/endpoint parameter. Endpoint takes higher precedence than region
        ObsConfiguration obsConfiguration = new ObsConfiguration();
        if (ObjectHelper.isNotEmpty(getEndpoint())) {
            obsConfiguration.setEndPoint(getEndpoint());
        } else if (ObjectHelper.isNotEmpty(getRegion())) {
            obsConfiguration.setEndPoint(OBSRegion.valueOf(getRegion()));
        } else {
            throw new IllegalArgumentException("Region/endpoint not found");
        }

        // setup proxy information (if needed)
        if (ObjectHelper.isNotEmpty(getProxyHost())
                && getProxyPort() > 0) {
            HttpProxyConfiguration httpConfig = new HttpProxyConfiguration();
            httpConfig.setProxyAddr(getProxyHost());
            httpConfig.setProxyPort(getProxyPort());

            if (ObjectHelper.isNotEmpty(getProxyUser())) {
                httpConfig.setProxyUName(getProxyUser());
                if (ObjectHelper.isNotEmpty(getProxyPassword())) {
                    httpConfig.setUserPaaswd(getProxyPassword());
                }
            }
            obsConfiguration.setHttpProxy(httpConfig);
        }

        // ignoreSslVerification governs both the certificate chain and the server host name: verify both by default,
        // and skip both when it is set
        obsConfiguration.setValidateCertificate(!isIgnoreSslVerification());
        obsConfiguration.setIsStrictHostnameVerification(!isIgnoreSslVerification());
        if (!isIgnoreSslVerification()) {
            // the SDK's strict path, when no host-name verifier is set, installs one that rejects every connection
            // (it delegates to the JDK default verifier, which denies), so supply a real verifier that checks the host
            // against the certificate; when ignoreSslVerification is set, strict verification is off and none is needed
            obsConfiguration.setHostnameVerifier(ObsHostNameVerifier.INSTANCE);
        }

        return obsConfiguration;
    }
}
