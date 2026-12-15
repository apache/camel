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
package org.apache.camel.component.google.storage;

import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageClass;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class GoogleCloudStorageConfiguration implements Cloneable, GoogleCommonConfiguration {

    @UriPath(label = "common",
             description = "The name of the bucket. A value that starts with arn: is cut to the part after its last colon."
                           + " The CamelGoogleCloudStorageOverrideBucketName header overrides it for a producer operation.")
    @Metadata(required = true)
    private String bucketName;

    @UriParam(label = "common",
              description = "The service account key file (JSON) used as the credentials of the Storage client. It is"
                            + " loaded as a resource: the classpath:, file:, http: or https: prefix says where from, and a"
                            + " value without a prefix is looked up on the classpath first and then in the file system."
                            + " When not set, the Application Default Credentials are used, for example from the"
                            + " GOOGLE_APPLICATION_CREDENTIALS environment variable. Not used when"
                            + " useWorkloadIdentityFederation is enabled or when storageClient is set.")
    private String serviceAccountKey;

    @UriParam(label = "security",
              description = "Whether to authenticate with Workload Identity Federation instead of a service account "
                            + "key: with the credential configuration file given in workloadIdentityConfig or, when "
                            + "it is not set, with the Application Default Credentials, which detect Workload "
                            + "Identity on GKE.")
    private boolean useWorkloadIdentityFederation;

    @UriParam(label = "security",
              description = "The Workload Identity Federation credential configuration file (JSON, of type"
                            + " external_account), which says how to exchange a token of an external identity provider,"
                            + " such as AWS, Azure or an OIDC provider, for Google credentials. Used when"
                            + " useWorkloadIdentityFederation is enabled. It is loaded as a resource: the classpath:, file:,"
                            + " http: or https: prefix says where from, and a value without a prefix is looked up on the"
                            + " classpath first and then in the file system.")
    private String workloadIdentityConfig;

    @UriParam(label = "security",
              description = "The email of a service account to impersonate with the credentials of Workload "
                            + "Identity Federation, so the workload gets the permissions of that service account. "
                            + "Used when useWorkloadIdentityFederation is enabled; the federated identity needs the "
                            + "Service Account Token Creator role on the service account.")
    private String impersonatedServiceAccount;

    @UriParam(label = "producer",
              enums = "copyObject,listObjects,deleteObject,deleteBucket,listBuckets,getObject,createDownloadLink",
              description = "The operation that the producer performs, when the CamelGoogleCloudStorageOperation header"
                            + " does not set one. When neither sets an operation, the producer uploads the message body as"
                            + " an object.")
    private GoogleCloudStorageOperations operation;

    @UriParam(label = "common",
              description = "The name of the object (Blob) in the bucket. The consumer then polls only this object instead"
                            + " of listing the bucket. The producer uses it as the object of the operation or of the"
                            + " upload, and it takes precedence over the CamelGoogleCloudStorageObjectName header.")
    private String objectName;

    @UriParam(label = "common", defaultValue = "US-EAST1",
              description = "The location, such as US, EU or US-EAST1, of the buckets that the component creates when"
                            + " autoCreateBucket is enabled. Not used for a bucket that already exists.")
    private String storageLocation = "US-EAST1";

    @UriParam(label = "common", defaultValue = "STANDARD",
              enums = "STANDARD,NEARLINE,COLDLINE,ARCHIVE,REGIONAL,MULTI_REGIONAL,DURABLE_REDUCED_AVAILABILITY",
              description = "The default storage class of the buckets that the component creates when autoCreateBucket"
                            + " is enabled. An object uploaded without a storage class of its own gets the storage class"
                            + " of its bucket. Not used for a bucket that already exists.")
    private StorageClass storageClass = StorageClass.STANDARD;

    @UriParam(label = "producer",
              enums = "STANDARD,NEARLINE,COLDLINE,ARCHIVE,REGIONAL,MULTI_REGIONAL,DURABLE_REDUCED_AVAILABILITY",
              description = "The Cloud Storage class of the objects that the producer uploads. When not set, an object gets"
                            + " the default storage class of its bucket. The CamelGoogleCloudStorageStorageClass header"
                            + " overrides it per message.")
    private StorageClass objectStorageClass;

    @UriParam(label = "common", defaultValue = "true",
              description = "Whether to create a bucket that does not exist, in the storageLocation and with the"
                            + " storageClass. The endpoint checks its bucket when it starts, the consumer checks the"
                            + " destinationBucket of moveAfterRead when it starts, and the producer checks the destination"
                            + " bucket of each copyObject. When false, a missing bucket makes the calls fail.")
    private boolean autoCreateBucket = true;

    @UriParam(label = "consumer",
              description = "Whether to copy each consumed object, under the same name, to the destinationBucket after"
                            + " its exchange completed successfully. The object is removed from the bucket only when"
                            + " deleteAfterRead is enabled too (the default); otherwise it stays and a later poll consumes"
                            + " and copies it again. When the exchange fails, the object is not copied.")
    private boolean moveAfterRead;

    @UriParam(label = "consumer",
              description = "The bucket that moveAfterRead copies the consumed objects to. Required when moveAfterRead is"
                            + " enabled. When it does not exist, the consumer creates it at start if autoCreateBucket is"
                            + " enabled.")
    private String destinationBucket;

    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to delete each consumed object from the bucket after its exchange completed"
                            + " successfully. When the exchange fails, the object is not deleted and a later poll consumes"
                            + " it again. When false, the objects stay in the bucket and every poll consumes them again.")
    private boolean deleteAfterRead = true;

    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to download the content of the object into the message body. When false, the body is"
                            + " the Blob, which holds the metadata of the object and not its content. The headers with the"
                            + " metadata of the object are set in both cases.")
    private boolean includeBody = true;

    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to consume the objects whose name ends with a slash (/), which stand for folders. When"
                            + " false, the consumer skips them.")
    private boolean includeFolders = true;

    @UriParam(label = "consumer",
              description = "Downloads the content of each consumed object to a local file, whose java.io.File is the"
                            + " message body, instead of into memory. A value without ${...} is a directory, and the file is"
                            + " the object name in it: mydownload is the same as mydownload/${file:name}. A value with"
                            + " ${...} is a file language expression in which ${file:name} is the object name, such as"
                            + " ${date:now:yyyyMMdd}/${file:name}. The consumer does not create directories: the parent"
                            + " directory of the file must exist. An object name that is absolute or has a .. segment is"
                            + " rejected, as is a file outside the directory before the first ${...} (the working directory"
                            + " when there is none). Used only when includeBody is enabled.")
    @Metadata(supportSimpleExpression = true)
    private String downloadFileName;

    @UriParam(description = "The Storage client to use. When not set, a single Storage in the registry is used, or else"
                            + " the endpoint creates one, with the credentials that serviceAccountKey and"
                            + " useWorkloadIdentityFederation describe. Those options are not used when a client is set.")
    @Metadata(autowired = true)
    private Storage storageClient;

    @UriParam(label = "consumer",
              description = "A regular expression that the whole name of an object must match for the consumer to consume"
                            + " it. Not used when objectName is set.")
    private String filter;

    @UriParam(label = "consumer",
              description = "Consumes only the objects whose name starts with this prefix, which the consumer passes to"
                            + " the listing of the bucket as BlobListOption.prefix. Not used when objectName is set. The"
                            + " listObjects operation of the producer takes its prefix from the"
                            + " CamelGoogleCloudStoragePrefixName header instead.")
    private String prefix;

    public String getBucketName() {
        return this.bucketName;
    }

    /**
     * The name of the bucket. A value that starts with arn: is cut to the part after its last colon. The
     * CamelGoogleCloudStorageOverrideBucketName header overrides it for a producer operation.
     */
    public void setBucketName(String bucketName) {
        this.bucketName = bucketName;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The service account key file (JSON) used as the credentials of the Storage client. It is loaded as a resource:
     * the classpath:, file:, http: or https: prefix says where from, and a value without a prefix is looked up on the
     * classpath first and then in the file system. When not set, the Application Default Credentials are used, for
     * example from the GOOGLE_APPLICATION_CREDENTIALS environment variable. Not used when useWorkloadIdentityFederation
     * is enabled or when storageClient is set.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    @Override
    public boolean isUseWorkloadIdentityFederation() {
        return useWorkloadIdentityFederation;
    }

    /**
     * Whether to authenticate with Workload Identity Federation instead of a service account key: with the credential
     * configuration file given in workloadIdentityConfig or, when it is not set, with the Application Default
     * Credentials, which detect Workload Identity on GKE.
     */
    public void setUseWorkloadIdentityFederation(boolean useWorkloadIdentityFederation) {
        this.useWorkloadIdentityFederation = useWorkloadIdentityFederation;
    }

    @Override
    public String getWorkloadIdentityConfig() {
        return workloadIdentityConfig;
    }

    /**
     * The Workload Identity Federation credential configuration file (JSON, of type external_account), which says how
     * to exchange a token of an external identity provider, such as AWS, Azure or an OIDC provider, for Google
     * credentials. Used when useWorkloadIdentityFederation is enabled. It is loaded as a resource: the classpath:,
     * file:, http: or https: prefix says where from, and a value without a prefix is looked up on the classpath first
     * and then in the file system.
     */
    public void setWorkloadIdentityConfig(String workloadIdentityConfig) {
        this.workloadIdentityConfig = workloadIdentityConfig;
    }

    @Override
    public String getImpersonatedServiceAccount() {
        return impersonatedServiceAccount;
    }

    /**
     * The email of a service account to impersonate with the credentials of Workload Identity Federation, so the
     * workload gets the permissions of that service account. Used when useWorkloadIdentityFederation is enabled; the
     * federated identity needs the Service Account Token Creator role on the service account.
     */
    public void setImpersonatedServiceAccount(String impersonatedServiceAccount) {
        this.impersonatedServiceAccount = impersonatedServiceAccount;
    }

    public String getObjectName() {
        return objectName;
    }

    /**
     * The name of the object (Blob) in the bucket. The consumer then polls only this object instead of listing the
     * bucket. The producer uses it as the object of the operation or of the upload, and it takes precedence over the
     * CamelGoogleCloudStorageObjectName header.
     */
    public void setObjectName(String objectName) {
        this.objectName = objectName;
    }

    public String getStorageLocation() {
        return storageLocation;
    }

    /**
     * The location, such as US, EU or US-EAST1, of the buckets that the component creates when autoCreateBucket is
     * enabled. Not used for a bucket that already exists.
     */
    public void setStorageLocation(String storageLocation) {
        this.storageLocation = storageLocation;
    }

    public StorageClass getStorageClass() {
        return storageClass;
    }

    /**
     * The default storage class of the buckets that the component creates when autoCreateBucket is enabled. An object
     * uploaded without a storage class of its own gets the storage class of its bucket. Not used for a bucket that
     * already exists.
     */
    public void setStorageClass(StorageClass storageClass) {
        this.storageClass = storageClass;
    }

    public StorageClass getObjectStorageClass() {
        return objectStorageClass;
    }

    /**
     * The Cloud Storage class of the objects that the producer uploads. When not set, an object gets the default
     * storage class of its bucket. The CamelGoogleCloudStorageStorageClass header overrides it per message.
     */
    public void setObjectStorageClass(StorageClass objectStorageClass) {
        this.objectStorageClass = objectStorageClass;
    }

    public Storage getStorageClient() {
        return storageClient;
    }

    /**
     * The Storage client to use. When not set, a single Storage in the registry is used, or else the endpoint creates
     * one, with the credentials that serviceAccountKey and useWorkloadIdentityFederation describe. Those options are
     * not used when a client is set.
     */
    public void setStorageClient(Storage storageClient) {
        this.storageClient = storageClient;
    }

    public GoogleCloudStorageOperations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs, when the CamelGoogleCloudStorageOperation header does not set one. When
     * neither sets an operation, the producer uploads the message body as an object.
     */
    public void setOperation(GoogleCloudStorageOperations operation) {
        this.operation = operation;
    }

    public boolean isAutoCreateBucket() {
        return autoCreateBucket;
    }

    /**
     * Whether to create a bucket that does not exist, in the storageLocation and with the storageClass. The endpoint
     * checks its bucket when it starts, the consumer checks the destinationBucket of moveAfterRead when it starts, and
     * the producer checks the destination bucket of each copyObject. When false, a missing bucket makes the calls fail.
     */
    public void setAutoCreateBucket(boolean autoCreateBucket) {
        this.autoCreateBucket = autoCreateBucket;
    }

    public boolean isMoveAfterRead() {
        return moveAfterRead;
    }

    /**
     * Whether to copy each consumed object, under the same name, to the destinationBucket after its exchange completed
     * successfully. The object is removed from the bucket only when deleteAfterRead is enabled too (the default);
     * otherwise it stays and a later poll consumes and copies it again. When the exchange fails, the object is not
     * copied.
     */
    public void setMoveAfterRead(boolean moveAfterRead) {
        this.moveAfterRead = moveAfterRead;
    }

    public String getDestinationBucket() {
        return destinationBucket;
    }

    /**
     * The bucket that moveAfterRead copies the consumed objects to. Required when moveAfterRead is enabled. When it
     * does not exist, the consumer creates it at start if autoCreateBucket is enabled.
     */
    public void setDestinationBucket(String destinationBucket) {
        this.destinationBucket = destinationBucket;
    }

    /**
     * Whether to consume the objects whose name ends with a slash (/), which stand for folders. When false, the
     * consumer skips them.
     */
    public void setIncludeFolders(boolean includeFolders) {
        this.includeFolders = includeFolders;
    }

    public boolean isIncludeFolders() {
        return includeFolders;
    }

    public String getDownloadFileName() {
        return downloadFileName;
    }

    /**
     * Downloads the content of each consumed object to a local file, whose java.io.File is the message body, instead of
     * into memory. A value without ${...} is a directory, and the file is the object name in it: mydownload is the same
     * as mydownload/${file:name}. A value with ${...} is a file language expression in which ${file:name} is the object
     * name, such as ${date:now:yyyyMMdd}/${file:name}. The consumer does not create directories: the parent directory
     * of the file must exist. An object name that is absolute or has a .. segment is rejected, as is a file outside the
     * directory before the first ${...} (the working directory when there is none). Used only when includeBody is
     * enabled.
     */
    public void setDownloadFileName(String downloadFileName) {
        this.downloadFileName = downloadFileName;
    }

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Whether to delete each consumed object from the bucket after its exchange completed successfully. When the
     * exchange fails, the object is not deleted and a later poll consumes it again. When false, the objects stay in the
     * bucket and every poll consumes them again.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    /**
     * Whether to download the content of the object into the message body. When false, the body is the Blob, which
     * holds the metadata of the object and not its content. The headers with the metadata of the object are set in both
     * cases.
     */
    public void setIncludeBody(boolean includeBody) {
        this.includeBody = includeBody;
    }

    public boolean isIncludeBody() {
        return includeBody;
    }

    public GoogleCloudStorageConfiguration copy() {
        try {
            return (GoogleCloudStorageConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    /**
     * A regular expression that the whole name of an object must match for the consumer to consume it. Not used when
     * objectName is set.
     */
    public void setFilter(String filter) {
        this.filter = filter;
    }

    public String getFilter() {
        return filter;
    }

    public String getPrefix() {
        return prefix;
    }

    /**
     * Consumes only the objects whose name starts with this prefix, which the consumer passes to the listing of the
     * bucket as BlobListOption.prefix. Not used when objectName is set. The listObjects operation of the producer takes
     * its prefix from the CamelGoogleCloudStoragePrefixName header instead.
     */
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }
}
