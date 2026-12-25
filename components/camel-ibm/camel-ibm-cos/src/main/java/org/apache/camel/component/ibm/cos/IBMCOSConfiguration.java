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
package org.apache.camel.component.ibm.cos;

import com.ibm.cloud.objectstorage.services.s3.AmazonS3;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * IBM COS component configuration
 */
@UriParams
public class IBMCOSConfiguration implements Cloneable {

    private String bucketName;
    @UriParam(label = "advanced",
              description = "The IBM COS client (com.ibm.cloud.objectstorage.services.s3.AmazonS3) to use. When set, the apiKey, serviceInstanceId and endpointUrl options are not used, and Camel does not shut the client down.")
    @Metadata(autowired = true)
    private AmazonS3 cosClient;
    @UriParam(label = "security", security = "secret",
              description = "The IBM Cloud API key that the client exchanges for an IBM Cloud IAM token to authenticate. Required unless cosClient is set. HMAC credentials (an access key and a secret key) are not supported here: use a cosClient configured with them instead.")
    private String apiKey;
    @UriParam(label = "security", security = "secret",
              description = "The ID of the IBM COS service instance (its resource instance ID, a CRN), sent in the ibm-service-instance-id request header. The createBucket and listBuckets operations, and autoCreateBucket, need it.")
    private String serviceInstanceId;
    @UriParam(description = "The URL of the IBM COS endpoint, such as https://s3.us-south.cloud-object-storage.appdomain.cloud. Required unless cosClient is set. Some operations, such as createBucket, need a regional endpoint instead of a cross-region one.")
    private String endpointUrl;
    @UriParam(description = "The location (region) of the bucket, such as us-south or eu-gb. Only reported in the service metadata of the endpoint (for example in the services dev console): the client is not configured with it, its region comes from endpointUrl.")
    private String location;
    @UriParam(label = "consumer",
              description = "The key of a single object to consume. The consumer then gets only this object on every poll (prefix, delimiter and maxMessagesPerPoll are not used), and the endpoint does not check or create the bucket when it starts. While the object does not exist, such as after deleteAfterRead or moveAfterRead removed it, a poll consumes nothing.")
    private String fileName;
    @UriParam(description = "Only consume the objects whose key starts with this prefix, such as inbox/. Only used by the consumer: the listObjects operation takes its prefix from the CamelIBMCOSPrefix header.")
    private String prefix;
    @UriParam(description = "The delimiter, such as /, that groups keys when the consumer lists the objects. The objects whose key contains the delimiter after the prefix are rolled up into common prefixes and are not consumed, so only the objects at the level of the prefix are consumed. Only used by the consumer: the listObjects operation takes its delimiter from the CamelIBMCOSDelimiter header.")
    private String delimiter;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to delete the object from the bucket after its exchange has been processed successfully. When the processing fails, the object is kept. When false, the object is consumed again by later polls. Not used when moveAfterRead is true.")
    private boolean deleteAfterRead = true;
    @UriParam(label = "consumer",
              description = "Whether to move the object to the destinationBucket after its exchange has been processed successfully: it is copied to that bucket and then deleted from this one. Takes precedence over deleteAfterRead.")
    private boolean moveAfterRead;
    @UriParam(label = "consumer",
              description = "The bucket that moveAfterRead moves the objects to. Required when moveAfterRead is true.")
    private String destinationBucket;
    @UriParam(label = "consumer",
              description = "A prefix to add to the key of the object when moveAfterRead copies it to the destination bucket.")
    private String destinationBucketPrefix;
    @UriParam(label = "consumer",
              description = "A suffix to add to the key of the object when moveAfterRead copies it to the destination bucket.")
    private String destinationBucketSuffix;
    @UriParam(label = "producer",
              description = "Whether to delete the local file that is the message body (a java.io.File, or the file of the File component) after putObject uploaded it. Other bodies are not affected.")
    private boolean deleteAfterWrite;
    @UriParam(label = "producer",
              description = "Whether putObject uploads through the TransferManager of the SDK, which sends a body larger than partSize as a multipart upload. A body of partSize or less is still uploaded in a single request.")
    private boolean multiPartUpload;
    @UriParam(label = "producer", defaultValue = "" + 25 * 1024 * 1024,
              description = "The minimum size in bytes of each part of a multipart upload, and the size above which the upload is multipart, when multiPartUpload is true. The TransferManager uses larger parts when needed to stay within 10,000 parts.")
    private long partSize = 25L * 1024 * 1024;
    @UriParam(label = "producer",
              description = "The storage class to set on the objects that putObject uploads, sent in the x-amz-storage-class request header.")
    private String storageClass;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to set the content of the consumed object as the message body, as a stream. When false, the message has no body, the object is closed right away, and only the headers carry its key and metadata.")
    private boolean includeBody = true;
    @UriParam(label = "producer",
              description = "The operation to perform. The CamelIBMCOSOperation header overrides it. When neither is set, putObject is used.")
    private IBMCOSOperations operation;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether to close the content stream of the consumed object when its exchange is done. Only applies when includeBody is true. When false, the route must close the stream (the message body) itself, otherwise the HTTP connection is not released.")
    private boolean autocloseBody = true;
    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to create the bucket when the endpoint starts and the bucket does not exist. Not done when fileName is set.")
    private boolean autoCreateBucket;
    @UriParam(label = "producer",
              description = "The key of the object for the operations that work on one object (putObject, getObject, getObjectRange, deleteObject and copyObject). The CamelIBMCOSKey header overrides it.")
    private String keyName;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer also consumes folder markers: empty objects whose key ends with a slash. When false, they are skipped.")
    private boolean includeFolders = true;

    public IBMCOSConfiguration copy() {
        try {
            return (IBMCOSConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public String getBucketName() {
        return bucketName;
    }

    /**
     * Name of the bucket
     */
    public void setBucketName(String bucketName) {
        this.bucketName = bucketName;
    }

    public AmazonS3 getCosClient() {
        return cosClient;
    }

    /**
     * The IBM COS client (com.ibm.cloud.objectstorage.services.s3.AmazonS3) to use. When set, the apiKey,
     * serviceInstanceId and endpointUrl options are not used, and Camel does not shut the client down.
     */
    public void setCosClient(AmazonS3 cosClient) {
        this.cosClient = cosClient;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The IBM Cloud API key that the client exchanges for an IBM Cloud IAM token to authenticate. Required unless
     * cosClient is set. HMAC credentials (an access key and a secret key) are not supported here: use a cosClient
     * configured with them instead.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getServiceInstanceId() {
        return serviceInstanceId;
    }

    /**
     * The ID of the IBM COS service instance (its resource instance ID, a CRN), sent in the ibm-service-instance-id
     * request header. The createBucket and listBuckets operations, and autoCreateBucket, need it.
     */
    public void setServiceInstanceId(String serviceInstanceId) {
        this.serviceInstanceId = serviceInstanceId;
    }

    public String getEndpointUrl() {
        return endpointUrl;
    }

    /**
     * The URL of the IBM COS endpoint, such as https://s3.us-south.cloud-object-storage.appdomain.cloud. Required
     * unless cosClient is set. Some operations, such as createBucket, need a regional endpoint instead of a
     * cross-region one.
     */
    public void setEndpointUrl(String endpointUrl) {
        this.endpointUrl = endpointUrl;
    }

    public String getLocation() {
        return location;
    }

    /**
     * The location (region) of the bucket, such as us-south or eu-gb. Only reported in the service metadata of the
     * endpoint (for example in the services dev console): the client is not configured with it, its region comes from
     * endpointUrl.
     */
    public void setLocation(String location) {
        this.location = location;
    }

    public String getFileName() {
        return fileName;
    }

    /**
     * The key of a single object to consume. The consumer then gets only this object on every poll (prefix, delimiter
     * and maxMessagesPerPoll are not used), and the endpoint does not check or create the bucket when it starts. While
     * the object does not exist, such as after deleteAfterRead or moveAfterRead removed it, a poll consumes nothing.
     */
    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getPrefix() {
        return prefix;
    }

    /**
     * Only consume the objects whose key starts with this prefix, such as inbox/. Only used by the consumer: the
     * listObjects operation takes its prefix from the CamelIBMCOSPrefix header.
     */
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getDelimiter() {
        return delimiter;
    }

    /**
     * The delimiter, such as /, that groups keys when the consumer lists the objects. The objects whose key contains
     * the delimiter after the prefix are rolled up into common prefixes and are not consumed, so only the objects at
     * the level of the prefix are consumed. Only used by the consumer: the listObjects operation takes its delimiter
     * from the CamelIBMCOSDelimiter header.
     */
    public void setDelimiter(String delimiter) {
        this.delimiter = delimiter;
    }

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Whether to delete the object from the bucket after its exchange has been processed successfully. When the
     * processing fails, the object is kept. When false, the object is consumed again by later polls. Not used when
     * moveAfterRead is true.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    public boolean isMoveAfterRead() {
        return moveAfterRead;
    }

    /**
     * Whether to move the object to the destinationBucket after its exchange has been processed successfully: it is
     * copied to that bucket and then deleted from this one. Takes precedence over deleteAfterRead.
     */
    public void setMoveAfterRead(boolean moveAfterRead) {
        this.moveAfterRead = moveAfterRead;
    }

    public String getDestinationBucket() {
        return destinationBucket;
    }

    /**
     * The bucket that moveAfterRead moves the objects to. Required when moveAfterRead is true.
     */
    public void setDestinationBucket(String destinationBucket) {
        this.destinationBucket = destinationBucket;
    }

    public String getDestinationBucketPrefix() {
        return destinationBucketPrefix;
    }

    /**
     * A prefix to add to the key of the object when moveAfterRead copies it to the destination bucket.
     */
    public void setDestinationBucketPrefix(String destinationBucketPrefix) {
        this.destinationBucketPrefix = destinationBucketPrefix;
    }

    public String getDestinationBucketSuffix() {
        return destinationBucketSuffix;
    }

    /**
     * A suffix to add to the key of the object when moveAfterRead copies it to the destination bucket.
     */
    public void setDestinationBucketSuffix(String destinationBucketSuffix) {
        this.destinationBucketSuffix = destinationBucketSuffix;
    }

    public boolean isDeleteAfterWrite() {
        return deleteAfterWrite;
    }

    /**
     * Whether to delete the local file that is the message body (a java.io.File, or the file of the File component)
     * after putObject uploaded it. Other bodies are not affected.
     */
    public void setDeleteAfterWrite(boolean deleteAfterWrite) {
        this.deleteAfterWrite = deleteAfterWrite;
    }

    public boolean isMultiPartUpload() {
        return multiPartUpload;
    }

    /**
     * Whether putObject uploads through the TransferManager of the SDK, which sends a body larger than partSize as a
     * multipart upload. A body of partSize or less is still uploaded in a single request.
     */
    public void setMultiPartUpload(boolean multiPartUpload) {
        this.multiPartUpload = multiPartUpload;
    }

    public long getPartSize() {
        return partSize;
    }

    /**
     * The minimum size in bytes of each part of a multipart upload, and the size above which the upload is multipart,
     * when multiPartUpload is true. The TransferManager uses larger parts when needed to stay within 10,000 parts.
     */
    public void setPartSize(long partSize) {
        this.partSize = partSize;
    }

    public String getStorageClass() {
        return storageClass;
    }

    /**
     * The storage class to set on the objects that putObject uploads, sent in the x-amz-storage-class request header.
     */
    public void setStorageClass(String storageClass) {
        this.storageClass = storageClass;
    }

    public boolean isIncludeBody() {
        return includeBody;
    }

    /**
     * Whether to set the content of the consumed object as the message body, as a stream. When false, the message has
     * no body, the object is closed right away, and only the headers carry its key and metadata.
     */
    public void setIncludeBody(boolean includeBody) {
        this.includeBody = includeBody;
    }

    public IBMCOSOperations getOperation() {
        return operation;
    }

    /**
     * The operation to perform. The CamelIBMCOSOperation header overrides it. When neither is set, putObject is used.
     */
    public void setOperation(IBMCOSOperations operation) {
        this.operation = operation;
    }

    public boolean isAutocloseBody() {
        return autocloseBody;
    }

    /**
     * Whether to close the content stream of the consumed object when its exchange is done. Only applies when
     * includeBody is true. When false, the route must close the stream (the message body) itself, otherwise the HTTP
     * connection is not released.
     */
    public void setAutocloseBody(boolean autocloseBody) {
        this.autocloseBody = autocloseBody;
    }

    public boolean isAutoCreateBucket() {
        return autoCreateBucket;
    }

    /**
     * Whether to create the bucket when the endpoint starts and the bucket does not exist. Not done when fileName is
     * set.
     */
    public void setAutoCreateBucket(boolean autoCreateBucket) {
        this.autoCreateBucket = autoCreateBucket;
    }

    public String getKeyName() {
        return keyName;
    }

    /**
     * The key of the object for the operations that work on one object (putObject, getObject, getObjectRange,
     * deleteObject and copyObject). The CamelIBMCOSKey header overrides it.
     */
    public void setKeyName(String keyName) {
        this.keyName = keyName;
    }

    public boolean isIncludeFolders() {
        return includeFolders;
    }

    /**
     * Whether the consumer also consumes folder markers: empty objects whose key ends with a slash. When false, they
     * are skipped.
     */
    public void setIncludeFolders(boolean includeFolders) {
        this.includeFolders = includeFolders;
    }
}
