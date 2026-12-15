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
package org.apache.camel.component.alibaba.oss;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.aliyun.sdk.service.oss2.OSSClient;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.alibaba.common.models.ServiceKeys;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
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
 * Store and retrieve objects in Alibaba Cloud Object Storage Service (OSS).
 */
@UriEndpoint(firstVersion = "4.23.0", scheme = "alibaba-oss", title = "Alibaba Object Storage Service (OSS)",
             syntax = "alibaba-oss:bucketName",
             category = { Category.CLOUD }, headersClass = OSSHeaders.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.BYTES, javaType = "byte[]",
                                   byOption = @BodyType.When(option = "includeBody", value = "false",
                                                             carriers = Carrier.STREAM),
                                   description = "The content of the object as a byte array, one message per object, with"
                                                 + " its bucket, key and metadata in headers. With includeBody=false the"
                                                 + " stream of the content of the object, which is closed when the exchange"
                                                 + " is done"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = @BodyType.When(option = "operation", value = "putObject",
                                                            carriers = {
                                                                    Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                    Carrier.FILE }),
                                  description = "The content to upload for putObject: text, bytes, a stream or a file."
                                                + " Without objectName, putObject stores a java.io.File or a"
                                                + " GenericFile of the file component under its file name. For that"
                                                + " GenericFile, the CamelFileName header can add its folders in front"
                                                + " of that name. A Map, a List or a POJO fails: marshal it first. The"
                                                + " other operations do not read the body, they take their input from"
                                                + " options and headers"),
           producerOut = @BodyType(value = Carrier.MAP,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "getObject",
                                                          carriers = { Carrier.BYTES, Carrier.STREAM }),
                                           @BodyType.When(option = "operation", value = "listObjects", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<String, Object>>"),
                                           @BodyType.When(option = "operation", value = "listBuckets", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<String, Object>>") },
                                   description = "A Map of the result for putObject, deleteObject, copyObject and"
                                                 + " headObject, such as the eTag and the status code. getObject gives the"
                                                 + " content of the object as a byte array with its metadata in headers,"
                                                 + " or as a stream with includeBody=false, listObjects and listBuckets a"
                                                 + " List of a Map per object or bucket"))
public class OSSEndpoint extends ScheduledPollEndpoint {

    @UriPath(description = "The name of the bucket, or of the destination bucket for copyObject. The CamelAlibabaOssBucketName"
                           + " exchange property replaces this option for the producer, and a header of the same name replaces"
                           + " both.",
             displayName = "Bucket Name")
    private String bucketName;

    @UriParam(description = "The operation that the producer performs. The CamelAlibabaOssOperation exchange property replaces"
                            + " this option, and a header of the same name replaces both.",
              displayName = "Operation", label = "producer",
              enums = "listBuckets,listObjects,putObject,getObject,deleteObject,copyObject,headObject")
    private String operation;

    @UriParam(description = "The region ID of the bucket, for example cn-hangzhou. The SDK uses it to sign requests, and"
                            + " to build the endpoint when the endpoint option is not set. The Camel endpoint needs it to"
                            + " create its client, also when the endpoint option is set.",
              displayName = "Service region")
    private String region;

    @UriParam(description = "The endpoint of Object Storage Service, for example oss-cn-hangzhou.aliyuncs.com. If not set, the"
                            + " SDK builds it from the region option. The region option is needed as well.",
              displayName = "Endpoint url")
    private String endpoint;

    @UriParam(description = "The AccessKey pair as an org.apache.camel.component.alibaba.common.models.ServiceKeys. Its"
                            + " accessKey and its secretKey are each used when the option of the same name is not set.",
              displayName = "Service Configuration",
              security = "secret", label = "security")
    private ServiceKeys serviceKeys;

    @UriParam(description = "The AccessKey ID of the AccessKey pair for Object Storage Service. If not set, the accessKey of"
                            + " the serviceKeys option is used.",
              displayName = "API access key (AK)", security = "secret",
              label = "security")
    private String accessKey;

    @UriParam(description = "The AccessKey secret of the AccessKey pair for Object Storage Service. If not set, the secretKey"
                            + " of the serviceKeys option is used.",
              displayName = "API secret key (SK)", security = "secret",
              label = "security")
    private String secretKey;

    @UriParam(description = "The name of the object for the producer, or of the destination object for copyObject. The"
                            + " CamelAlibabaOssObjectName exchange property replaces this option, and a header of the same name"
                            + " replaces both.",
              displayName = "Object Name", label = "producer")
    private String objectName;

    @UriParam(description = "The prefix of the names of the objects to list, for the consumer and for listObjects. The"
                            + " CamelAlibabaOssPrefix exchange property replaces this option for the producer, and a header of"
                            + " the same name replaces both.",
              displayName = "Prefix")
    private String prefix;

    @UriParam(description = "The maximum number of objects that the producer returns for listObjects, or all of them if no"
                            + " value is set. The producer asks for at most 999 objects per request. The"
                            + " CamelAlibabaOssMaxKeys exchange property replaces this option, and a header of the same name"
                            + " replaces both.",
              displayName = "Max Keys",
              label = "producer")
    private Integer maxKeys;

    @UriParam(description = "Whether to delete the object from the bucket after it is processed successfully. If false, the"
                            + " consumer consumes the object again in a later poll.",
              displayName = "Delete after read", defaultValue = "false", label = "consumer")
    private boolean deleteAfterRead;

    @UriParam(description = "The maximum number of objects that the consumer lists in one poll. Object Storage Service accepts"
                            + " a value of at most 1000. The consumer treats a value of 0 or less as 10.",
              displayName = "Maximum messages per poll",
              defaultValue = "10", label = "consumer")
    private int maxMessagesPerPoll = 10;

    @UriParam(description = "If true, the content of an object is read into a byte array, which is the body. If false, the"
                            + " body is the stream of the content of the object, which is closed when the exchange is done."
                            + " The option holds for each consumed object and for the getObject operation. For large"
                            + " objects, also disable stream caching for the route, or let stream caching spool to disk, so"
                            + " that an object is not read into memory",
              displayName = "Include Body", defaultValue = "true")
    private boolean includeBody = true;

    @UriParam(description = "To use a custom com.aliyun.sdk.service.oss2.OSSClient. When this option is set or autowired, the"
                            + " region, endpoint, accessKey, secretKey, and serviceKeys options are not used. The Camel"
                            + " endpoint does not close a client that is set or autowired.",
              displayName = "OSS Client", label = "advanced")
    @Metadata(autowired = true)
    private volatile OSSClient ossClient;

    private boolean autowiredOssClient;

    // the number of producers and consumers of this endpoint that are started and use its client, guarded by lock
    private int clientUsers;

    // the objects that the consumers of this endpoint took and have not released yet. A start of the route after a
    // stop creates a new consumer, which does not take them again either. A stop of this endpoint keeps them while one
    // of its producers or consumers runs, unless Camel stops
    private final Set<String> inProgress = ConcurrentHashMap.newKeySet();

    public OSSEndpoint() {
    }

    public OSSEndpoint(String uri, String bucketName, OSSComponent component) {
        super(uri, component);
        this.bucketName = bucketName;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new OSSProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        OSSConsumer consumer = new OSSConsumer(this, processor);
        configureConsumer(consumer);
        consumer.setMaxMessagesPerPoll(maxMessagesPerPoll);
        return consumer;
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        // a polling consumer, as pollEnrich uses one, starts the consumer when it polls. Camel logs a failure of
        // that start at DEBUG only, so the region is checked here
        if (ossClient == null && ObjectHelper.isEmpty(region)) {
            throw new IllegalArgumentException(OSSUtils.REGION_MANDATORY);
        }
        return super.createPollingConsumer();
    }

    /**
     * Returns the client that the producer and the consumer send their requests with. If no client is set or autowired,
     * the first call creates it from the options of this endpoint, while it holds the lock of this endpoint: the calls
     * made at the same time wait for this creation, and the calls made once the client exists do not take the lock. A
     * failed creation keeps no client, so each call that waited for it, and each later call, tries again.
     */
    public OSSClient initClient() {
        OSSClient answer = ossClient;
        if (answer == null) {
            lock.lock();
            try {
                answer = ossClient;
                if (answer == null) {
                    answer = createClient();
                    ossClient = answer;
                }
            } finally {
                lock.unlock();
            }
        }
        return answer;
    }

    OSSClient createClient() {
        return OSSUtils.createClient(this);
    }

    /**
     * Counts a producer or consumer of this endpoint that starts and uses its client. A stop of this endpoint closes
     * the client it created only when none of them runs, or when Camel stops.
     */
    void retainClient() {
        lock.lock();
        try {
            clientUsers++;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Removes from the count a producer or consumer of this endpoint that stops. The last of them closes the client
     * that this endpoint created, if this endpoint is stopping or stopped by then.
     */
    void releaseClient() throws Exception {
        lock.lock();
        try {
            if (--clientUsers == 0 && isStoppingOrStopped()) {
                closeClient();
            }
        } finally {
            lock.unlock();
        }
    }

    Set<String> getInProgress() {
        return inProgress;
    }

    @Override
    protected void doStop() throws Exception {
        lock.lock();
        try {
            // removing a route that consumes from this endpoint stops it, also when other routes still use its client.
            // Then this endpoint keeps the client and the objects in progress. The last producer or consumer that
            // stops closes the client that this endpoint created. While Camel stops, this endpoint empties the set
            // and closes that client also if a producer still uses it. Camel may stop that producer later, or never
            if (clientUsers == 0 || getCamelContext().isStopping()) {
                inProgress.clear();
                closeClient();
            }
        } finally {
            lock.unlock();
        }
        super.doStop();
    }

    // called with the lock of this endpoint held
    private void closeClient() throws Exception {
        if (ossClient != null && !autowiredOssClient) {
            ossClient.close();
            ossClient = null;
        }
    }

    public String getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAlibabaOssOperation exchange property replaces this option,
     * and a header of the same name replaces both.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The region ID of the bucket, for example cn-hangzhou. The SDK uses it to sign requests, and to build the endpoint
     * when the endpoint option is not set. The Camel endpoint needs it to create its client, also when the endpoint
     * option is set.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public String getEndpoint() {
        return endpoint;
    }

    /**
     * The endpoint of Object Storage Service, for example oss-cn-hangzhou.aliyuncs.com. If not set, the SDK builds it
     * from the region option. The region option is needed as well.
     */
    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public ServiceKeys getServiceKeys() {
        return serviceKeys;
    }

    /**
     * The AccessKey pair as an org.apache.camel.component.alibaba.common.models.ServiceKeys. Its accessKey and its
     * secretKey are each used when the option of the same name is not set.
     */
    public void setServiceKeys(ServiceKeys serviceKeys) {
        this.serviceKeys = serviceKeys;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The AccessKey ID of the AccessKey pair for Object Storage Service. If not set, the accessKey of the serviceKeys
     * option is used.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The AccessKey secret of the AccessKey pair for Object Storage Service. If not set, the secretKey of the
     * serviceKeys option is used.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getBucketName() {
        return bucketName;
    }

    /**
     * The name of the bucket, or of the destination bucket for copyObject. The CamelAlibabaOssBucketName exchange
     * property replaces this option for the producer, and a header of the same name replaces both.
     */
    public void setBucketName(String bucketName) {
        this.bucketName = bucketName;
    }

    public String getObjectName() {
        return objectName;
    }

    /**
     * The name of the object for the producer, or of the destination object for copyObject. The
     * CamelAlibabaOssObjectName exchange property replaces this option, and a header of the same name replaces both.
     */
    public void setObjectName(String objectName) {
        this.objectName = objectName;
    }

    public String getPrefix() {
        return prefix;
    }

    /**
     * The prefix of the names of the objects to list, for the consumer and for listObjects. The CamelAlibabaOssPrefix
     * exchange property replaces this option for the producer, and a header of the same name replaces both.
     */
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public Integer getMaxKeys() {
        return maxKeys;
    }

    /**
     * The maximum number of objects that the producer returns for listObjects, or all of them if no value is set. The
     * producer asks for at most 999 objects per request. The CamelAlibabaOssMaxKeys exchange property replaces this
     * option, and a header of the same name replaces both.
     */
    public void setMaxKeys(Integer maxKeys) {
        this.maxKeys = maxKeys;
    }

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Whether to delete the object from the bucket after it is processed successfully. If false, the consumer consumes
     * the object again in a later poll.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of objects that the consumer lists in one poll. Object Storage Service accepts a value of at
     * most 1000. The consumer treats a value of 0 or less as 10.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public boolean isIncludeBody() {
        return includeBody;
    }

    /**
     * If true, the content of an object is read into a byte array, which is the body. If false, the body is the stream
     * of the content of the object, which is closed when the exchange is done. The option holds for each consumed
     * object and for the getObject operation. For large objects, also disable stream caching for the route, or let
     * stream caching spool to disk, so that an object is not read into memory
     */
    public void setIncludeBody(boolean includeBody) {
        this.includeBody = includeBody;
    }

    public OSSClient getOssClient() {
        return ossClient;
    }

    /**
     * To use a custom com.aliyun.sdk.service.oss2.OSSClient. When this option is set or autowired, the region,
     * endpoint, accessKey, secretKey, and serviceKeys options are not used. The Camel endpoint does not close a client
     * that is set or autowired.
     */
    public void setOssClient(OSSClient ossClient) {
        lock.lock();
        try {
            this.ossClient = ossClient;
            this.autowiredOssClient = ossClient != null;
        } finally {
            lock.unlock();
        }
    }
}
