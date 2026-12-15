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

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class GoogleCloudStorageConstants {

    /**
     * The operation to perform. It takes precedence over the operation option.
     */
    @Metadata(label = "producer", description = "The operation to perform. It takes precedence over the operation option.",
              javaType = "org.apache.camel.component.google.storage.GoogleCloudStorageOperations")
    public static final String OPERATION = "CamelGoogleCloudStorageOperation";
    /**
     * The name of the bucket the object was consumed from
     */
    @Metadata(label = "consumer", description = "The name of the bucket the object was consumed from",
              javaType = "String")
    public static final String BUCKET_NAME = "CamelGoogleCloudStorageBucketName";
    /**
     * The name of the object. The consumer and getObject set it. The producer takes the object of the operation or of
     * the upload from it when the objectName option is not set.
     */
    @Metadata(description = "The name of the object. The consumer and getObject set it. The producer takes the object of the"
                            + " operation or of the upload from it when the objectName option is not set.",
              javaType = "String")
    public static final String OBJECT_NAME = "CamelGoogleCloudStorageObjectName";
    /**
     * Lists only the objects whose name starts with this prefix, for the listObjects operation.
     */
    @Metadata(label = "producer",
              description = "Lists only the objects whose name starts with this prefix, for the listObjects operation.",
              javaType = "String")
    public static final String PREFIX_NAME = "CamelGoogleCloudStoragePrefixName";
    /**
     * The name of the copy, for the copyObject operation, which requires it.
     */
    @Metadata(label = "producer", description = "The name of the copy, for the copyObject operation, which requires it.",
              javaType = "String")
    public static final String DESTINATION_OBJECT_NAME = "CamelGoogleCloudStorageDestinationObjectName";
    /**
     * The bucket to copy the object to, for the copyObject operation, which requires it. The bucket is created when it
     * does not exist and autoCreateBucket is enabled.
     */
    @Metadata(label = "producer",
              description = "The bucket to copy the object to, for the copyObject operation, which requires it. The bucket is"
                            + " created when it does not exist and autoCreateBucket is enabled.",
              javaType = "String")
    public static final String DESTINATION_BUCKET_NAME = "CamelGoogleCloudStorageDestinationBucketName";
    /**
     * How long, in milliseconds, the URL of the createDownloadLink operation is valid. The operation signs a V2 URL to
     * GET the object, so the credentials must be able to sign, as service account credentials can.
     */
    @Metadata(label = "producer",
              description = "How long, in milliseconds, the URL of the createDownloadLink operation is valid. The"
                            + " operation signs a V2 URL to GET the object, so the credentials must be"
                            + " able to sign, as service account credentials can.",
              javaType = "Long",
              defaultValue = "300000")
    public static final String DOWNLOAD_LINK_EXPIRATION_TIME = "CamelGoogleCloudStorageDownloadLinkExpirationTime";
    /**
     * The size of the object in bytes, set by the consumer and getObject. On upload, the value, or the length of the
     * body when it is not set, is stored in the custom metadata of the object under the key Content-Length.
     */
    @Metadata(description = "The size of the object in bytes, set by the consumer and getObject. On upload, the value, or the"
                            + " length of the body when it is not set, is stored in the custom metadata of the object under"
                            + " the key Content-Length.",
              javaType = "Long")
    public static final String CONTENT_LENGTH = "CamelGoogleCloudStorageContentLength";
    /**
     * The content type of the object, set by the consumer and getObject. On upload, it sets the content type of the
     * object.
     */
    @Metadata(description = "The content type of the object, set by the consumer and getObject. On upload, it sets the"
                            + " content type of the object.",
              javaType = "String")
    public static final String CONTENT_TYPE = "CamelGoogleCloudStorageContentType";
    /**
     * The Cache-Control metadata of the object, which says whether and how long its content may be cached when it is
     * served. Set by the consumer and getObject. On upload, it sets the Cache-Control of the object.
     */
    @Metadata(description = "The Cache-Control metadata of the object, which says whether and how long its content may be"
                            + " cached when it is served. Set by the consumer and getObject. On upload, it sets the"
                            + " Cache-Control of the object.",
              javaType = "String")
    public static final String CACHE_CONTROL = "CamelGoogleCloudStorageCacheControl";
    /**
     * The Content-Disposition metadata of the object, set by the consumer and getObject. On upload, it sets the
     * Content-Disposition of the object.
     */
    @Metadata(description = "The Content-Disposition metadata of the object, set by the consumer and getObject. On upload, it"
                            + " sets the Content-Disposition of the object.",
              javaType = "String")
    public static final String CONTENT_DISPOSITION = "CamelGoogleCloudStorageContentDisposition";
    /**
     * The Content-Encoding metadata of the object, such as gzip, set by the consumer and getObject. On upload, it sets
     * the Content-Encoding of the object.
     */
    @Metadata(description = "The Content-Encoding metadata of the object, such as gzip, set by the consumer and getObject."
                            + " On upload, it sets the Content-Encoding of the object.",
              javaType = "String")
    public static final String CONTENT_ENCODING = "CamelGoogleCloudStorageContentEncoding";
    /**
     * The MD5 hash of the content of the object. The consumer and getObject set it as a hexadecimal string. On upload,
     * it sets the MD5 hash of the object, which the library expects base64 encoded. As the two formats differ, do not
     * pass the consumed value as is to an upload.
     */
    @Metadata(description = "The MD5 hash of the content of the object. The consumer and getObject set it as a hexadecimal"
                            + " string. On upload, it sets the MD5 hash of the object, which the library expects base64"
                            + " encoded. As the two formats differ, do not pass the consumed value as is to an upload.",
              javaType = "String")
    public static final String CONTENT_MD5 = "CamelGoogleCloudStorageContentMd5";
    /**
     * The name of the object. The consumer sets it only when downloadFileName is set, as the ${file:name} of that
     * expression.
     */
    @Metadata(label = "consumer",
              description = "The name of the object. The consumer sets it only when downloadFileName is set, as the"
                            + " ${file:name} of that expression.",
              javaType = "String")
    public static final String FILE_NAME = Exchange.FILE_NAME;
    /**
     * The number of components of a composite object, one made by composing other objects.
     */
    @Metadata(description = "The number of components of a composite object, one made by composing other objects.",
              javaType = "Integer")
    public static final String METADATA_COMPONENT_COUNT = "CamelGoogleCloudStorageComponentCount";
    /**
     * The Content-Language metadata of the object: the language of its content. Set by the consumer and getObject; not
     * used on upload.
     */
    @Metadata(description = "The Content-Language metadata of the object: the language of its content. Set by the consumer"
                            + " and getObject; not used on upload.",
              javaType = "String")
    public static final String METADATA_CONTENT_LANGUAGE = "CamelGoogleCloudStorageContentLanguage";
    /**
     * The Custom-Time metadata of the object, in milliseconds since the epoch: a date and time that the user sets,
     * typically for the DaysSinceCustomTime condition of Object Lifecycle Management. Set by the consumer and
     * getObject; not used on upload.
     */
    @Metadata(description = "The Custom-Time metadata of the object, in milliseconds since the epoch: a date and time that"
                            + " the user sets, typically for the DaysSinceCustomTime condition of Object Lifecycle"
                            + " Management. Set by the consumer and getObject; not used on upload.",
              javaType = "Long")
    public static final String METADATA_CUSTOM_TIME = "CamelGoogleCloudStorageCustomTime";
    /**
     * The CRC32C checksum of the content of the object, as a hexadecimal string.
     */
    @Metadata(description = "The CRC32C checksum of the content of the object, as a hexadecimal string.", javaType = "String")
    public static final String METADATA_CRC32C_HEX = "CamelGoogleCloudStorageCrc32cHex";
    /**
     * The ETag of the object.
     */
    @Metadata(description = "The ETag of the object.", javaType = "String")
    public static final String METADATA_ETAG = "CamelGoogleCloudStorageETag";
    /**
     * The generation of the object: the version of its content, which changes each time the object is written.
     */
    @Metadata(description = "The generation of the object: the version of its content, which changes each time the object"
                            + " is written.",
              javaType = "Long")
    public static final String METADATA_GENERATION = "CamelGoogleCloudStorageGeneration";
    /**
     * The BlobId of the object: its bucket, name and generation.
     */
    @Metadata(description = "The BlobId of the object: its bucket, name and generation.",
              javaType = "com.google.cloud.storage.BlobId")
    public static final String METADATA_BLOB_ID = "CamelGoogleCloudStorageBlobId";
    /**
     * The name of the Cloud KMS key that encrypts the object, when it is encrypted with a customer-managed key.
     */
    @Metadata(description = "The name of the Cloud KMS key that encrypts the object, when it is encrypted with a"
                            + " customer-managed key.",
              javaType = "String")
    public static final String METADATA_KMS_KEY_NAME = "CamelGoogleCloudStorageKmsKeyName";
    /**
     * The media link of the object: the URL to download its content.
     */
    @Metadata(description = "The media link of the object: the URL to download its content.", javaType = "String")
    public static final String METADATA_MEDIA_LINK = "CamelGoogleCloudStorageMediaLink";
    /**
     * The metageneration of the object: the version of its metadata, which changes each time the metadata is updated.
     */
    @Metadata(description = "The metageneration of the object: the version of its metadata, which changes each time the"
                            + " metadata is updated.",
              javaType = "Long")
    public static final String METADATA_METAGENERATION = "CamelGoogleCloudStorageMetageneration";
    /**
     * The storage class of the object. When uploading an object, it sets the storage class of the object, and takes
     * precedence over the objectStorageClass option; a name such as NEARLINE can be given.
     */
    @Metadata(description = "The storage class of the object. When uploading an object, it sets the storage class of"
                            + " the object, and takes precedence over the objectStorageClass option; a name such as"
                            + " NEARLINE can be given.",
              javaType = "com.google.cloud.storage.StorageClass")
    public static final String METADATA_STORAGE_CLASS = "CamelGoogleCloudStorageStorageClass";
    /**
     * The time the object was created, in milliseconds since the epoch.
     */
    @Metadata(description = "The time the object was created, in milliseconds since the epoch.", javaType = "Long")
    public static final String METADATA_CREATE_TIME = "CamelGoogleCloudStorageCreateTime";
    /**
     * The time the metadata of the object was last updated.
     */
    @Metadata(description = "The time the metadata of the object was last updated.", javaType = "Date")
    public static final String METADATA_LAST_UPDATE = "CamelGoogleCloudStorageLastUpdate";
    /**
     * The bucket of the producer operation or upload, instead of the bucket of the endpoint. Not used by listBuckets.
     * The bucket is not created when it does not exist.
     */
    @Metadata(description = "The bucket of the producer operation or upload, instead of the bucket of the endpoint. Not used"
                            + " by listBuckets. The bucket is not created when it does not exist.",
              javaType = "String")
    public static final String OVERRIDE_BUCKET_NAME = "CamelGoogleCloudStorageOverrideBucketName";

    /**
     * Prevent instantiation.
     */
    private GoogleCloudStorageConstants() {
    }
}
