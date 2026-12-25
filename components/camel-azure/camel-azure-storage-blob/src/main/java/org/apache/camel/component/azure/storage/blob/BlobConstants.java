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
package org.apache.camel.component.azure.storage.blob;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class BlobConstants {
    // constants
    public static final Long PAGE_BLOB_DEFAULT_SIZE = 512L;
    private static final String HEADER_PREFIX = "CamelAzureStorageBlob";
    // header names
    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(label = "producer",
              description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "org.apache.camel.component.azure.storage.blob.BlobOperationsDefinition")
    public static final String BLOB_OPERATION = HEADER_PREFIX + "Operation";
    /**
     * The HTTP properties of the blob, such as its content type, content encoding and cache control, as a
     * com.azure.storage.blob.models.BlobHttpHeaders, which uploadBlockBlob, uploadBlockBlobChunked,
     * commitBlobBlockList, createAppendBlob and createPageBlob set on the blob. commitAppendBlob and uploadPageBlob use
     * it when they create the blob.
     */
    @Metadata(label = "producer",
              description = "The HTTP properties of the blob, such as its content type, content encoding and cache control, as a"
                            + " com.azure.storage.blob.models.BlobHttpHeaders, which uploadBlockBlob, uploadBlockBlobChunked,"
                            + " commitBlobBlockList, createAppendBlob and createPageBlob set on the blob. commitAppendBlob and"
                            + " uploadPageBlob use it when they create the blob.",
              javaType = "com.azure.storage.blob.models.BlobHttpHeaders")
    public static final String BLOB_HTTP_HEADERS = HEADER_PREFIX + "HttpHeaders";
    /**
     * The ETag of the blob.
     */
    @Metadata(label = "consumer",
              description = "The ETag of the blob.",
              javaType = "String")
    public static final String E_TAG = HEADER_PREFIX + "ETag";
    /**
     * Creation time of the blob.
     */
    @Metadata(label = "consumer", description = "Creation time of the blob.", javaType = "java.time.OffsetDateTime")
    public static final String CREATION_TIME = HEADER_PREFIX + "CreationTime";
    /**
     * Datetime when the blob was last modified.
     */
    @Metadata(label = "consumer", description = "Datetime when the blob was last modified.",
              javaType = "java.time.OffsetDateTime")
    public static final String LAST_MODIFIED = HEADER_PREFIX + "LastModified";
    /**
     * The time the blob was last modified, in milliseconds since the epoch, with second precision (the last three
     * digits are always 0). Set together with CamelAzureStorageBlobLastModified.
     */
    @Metadata(label = "consumer",
              description = "The time the blob was last modified, in milliseconds since the epoch, with second precision (the"
                            + " last three digits are always 0). Set together with CamelAzureStorageBlobLastModified.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * Content type specified for the blob.
     */
    @Metadata(label = "consumer", description = "Content type specified for the blob.", javaType = "String")
    public static final String CONTENT_TYPE = HEADER_PREFIX + "ContentType";
    /**
     * The MD5 hash of the content. The consumer, getBlob and downloadBlobToFile set it to the MD5 hash of the blob, and
     * the upload operations to the hash the service returns. For uploadBlockBlob, stageBlockBlobList, commitAppendBlob
     * and uploadPageBlob, the service checks the uploaded content against it and the request fails if they differ;
     * stageBlockBlobList only sends it when it stages one block. For getBlob with an OutputStream body and
     * downloadBlobToFile, any value makes the service return the MD5 hash of the range read, which must then be at most
     * 4 MiB.
     */
    @Metadata(description = "The MD5 hash of the content. The consumer, getBlob and downloadBlobToFile set it to the MD5 hash of"
                            + " the blob, and the upload operations to the hash the service returns. For uploadBlockBlob,"
                            + " stageBlockBlobList, commitAppendBlob and uploadPageBlob, the service checks the uploaded content"
                            + " against it and the request fails if they differ; stageBlockBlobList only sends it when it stages"
                            + " one block. For getBlob with an OutputStream body and"
                            + " downloadBlobToFile, any value makes the service return the MD5 hash of the range read, which must"
                            + " then be at most 4 MiB.",
              javaType = "byte[]")
    public static final String CONTENT_MD5 = HEADER_PREFIX + "ContentMD5";
    /**
     * Content encoding specified for the blob.
     */
    @Metadata(label = "consumer", description = "Content encoding specified for the blob.", javaType = "String")
    public static final String CONTENT_ENCODING = HEADER_PREFIX + "ContentEncoding";
    /**
     * Content disposition specified for the blob.
     */
    @Metadata(label = "consumer", description = "Content disposition specified for the blob.", javaType = "String")
    public static final String CONTENT_DISPOSITION = HEADER_PREFIX + "ContentDisposition";
    /**
     * Content language specified for the blob.
     */
    @Metadata(label = "consumer", description = "Content language specified for the blob.", javaType = "String")
    public static final String CONTENT_LANGUAGE = HEADER_PREFIX + "ContentLanguage";
    /**
     * Cache control specified for the blob.
     */
    @Metadata(label = "consumer", description = "Cache control specified for the blob.", javaType = "String")
    public static final String CACHE_CONTROL = HEADER_PREFIX + "CacheControl";
    /**
     * The size of the blob in bytes.
     */
    @Metadata(label = "consumer",
              description = "The size of the blob in bytes.",
              javaType = "long")
    public static final String BLOB_SIZE = HEADER_PREFIX + "BlobSize";
    /**
     * The length in bytes of the stream in the message body, for uploadBlockBlob, uploadBlockBlobChunked and
     * commitAppendBlob, when the length cannot be known without reading the stream. Not used for a File or byte[] body.
     * The producer removes the header once it read it.
     */
    @Metadata(label = "producer",
              description = "The length in bytes of the stream in the message body, for uploadBlockBlob, uploadBlockBlobChunked"
                            + " and commitAppendBlob, when the length cannot be known without reading the stream. Not used for a"
                            + " File or byte[] body. The producer removes the header once it read it.",
              javaType = "long")
    public static final String BLOB_UPLOAD_SIZE = HEADER_PREFIX + "BlobUploadSize";
    /**
     * The sequence number of the page blob. createPageBlob, and uploadPageBlob when it creates the blob, give it to the
     * blob they create, a value of 0 or more, which replaces the blobSequenceNumber option. The consumer, getBlob,
     * downloadBlobToFile and the page blob operations set it to the current sequence number of the blob.
     */
    @Metadata(description = "The sequence number of the page blob. createPageBlob, and uploadPageBlob when it creates the blob,"
                            + " give it to the blob they create, a value of 0 or more, which replaces the blobSequenceNumber"
                            + " option. The consumer, getBlob, downloadBlobToFile and the page blob operations set it to the current"
                            + " sequence number of the blob.",
              javaType = "Long")
    public static final String BLOB_SEQUENCE_NUMBER = HEADER_PREFIX + "SequenceNumber";
    /**
     * The type of the blob.
     */
    @Metadata(label = "consumer", description = "The type of the blob.",
              javaType = "org.apache.camel.component.azure.storage.blob.BlobType")
    public static final String BLOB_TYPE = HEADER_PREFIX + "BlobType";
    /**
     * Whether the producer acquires a lease on the blob before uploadBlockBlob, uploadBlockBlobChunked,
     * commitAppendBlob, createPageBlob, uploadPageBlob, resizePageBlob and clearPageBlob, and releases it afterwards. A
     * blob that does not exist yet is written without a lease. It replaces the leaseBlob option.
     */
    @Metadata(label = "common",
              description = "Whether the producer acquires a lease on the blob before uploadBlockBlob, uploadBlockBlobChunked,"
                            + " commitAppendBlob, createPageBlob, uploadPageBlob, resizePageBlob and clearPageBlob, and releases it"
                            + " afterwards. A blob that does not exist yet is written without a lease. It replaces the leaseBlob"
                            + " option.",
              javaType = "boolean")
    public static final String LEASE_BLOB = HEADER_PREFIX + "LeaseBlob";
    /**
     * The duration in seconds of the lease that leaseBlob acquires: from 15 to 60, or -1 for a lease that does not
     * expire. It replaces the leaseDurationInSeconds option.
     */
    @Metadata(label = "common",
              description = "The duration in seconds of the lease that leaseBlob acquires: from 15 to 60, or -1 for a lease that"
                            + " does not expire. It replaces the leaseDurationInSeconds option.",
              javaType = "java.lang.Integer")
    public static final String LEASE_DURATION_IN_SECONDS = HEADER_PREFIX + "LeaseDurationInSeconds";
    /**
     * Status of the lease on the blob.
     */
    @Metadata(label = "consumer", description = "Status of the lease on the blob.",
              javaType = "com.azure.storage.blob.models.LeaseStatusType")
    public static final String LEASE_STATUS = HEADER_PREFIX + "LeaseStatus";
    /**
     * State of the lease on the blob.
     */
    @Metadata(label = "consumer", description = "State of the lease on the blob.",
              javaType = "com.azure.storage.blob.models.LeaseStateType")
    public static final String LEASE_STATE = HEADER_PREFIX + "LeaseState";
    /**
     * Type of lease on the blob.
     */
    @Metadata(label = "consumer", description = "Type of lease on the blob.",
              javaType = "com.azure.storage.blob.models.LeaseDurationType")
    public static final String LEASE_DURATION = HEADER_PREFIX + "LeaseDuration";
    /**
     * Identifier of the last copy operation performed on the blob.
     */
    @Metadata(label = "consumer", description = "Identifier of the last copy operation performed on the blob.",
              javaType = "String")
    public static final String COPY_ID = HEADER_PREFIX + "CopyId";
    /**
     * Status of the last copy operation performed on the blob.
     */
    @Metadata(label = "consumer", description = "Status of the last copy operation performed on the blob.",
              javaType = "com.azure.storage.blob.models.CopyStatusType")
    public static final String COPY_STATUS = HEADER_PREFIX + "CopyStatus";
    /**
     * Source of the last copy operation performed on the blob.
     */
    @Metadata(label = "consumer", description = "Source of the last copy operation performed on the blob.", javaType = "String")
    public static final String COPY_SOURCE = HEADER_PREFIX + "CopySource";
    /**
     * Progress of the last copy operation performed on the blob.
     */
    @Metadata(label = "consumer", description = "Progress of the last copy operation performed on the blob.",
              javaType = "String")
    public static final String COPY_PROGRESS = HEADER_PREFIX + "CopyProgress";
    /**
     * Datetime when the last copy operation on the blob completed.
     */
    @Metadata(label = "consumer", description = "Datetime when the last copy operation on the blob completed.",
              javaType = "java.time.OffsetDateTime")
    public static final String COPY_COMPILATION_TIME = HEADER_PREFIX + "CopyCompletionTime";
    /**
     * Description of the last copy operation on the blob.
     */
    @Metadata(label = "consumer", description = "Description of the last copy operation on the blob.", javaType = "String")
    public static final String COPY_STATUS_DESCRIPTION = HEADER_PREFIX + "CopyStatusDescription";
    /**
     * Snapshot identifier of the last incremental copy snapshot for the blob.
     */
    @Metadata(label = "consumer", description = "Snapshot identifier of the last incremental copy snapshot for the blob.",
              javaType = "String")
    public static final String COPY_DESTINATION_SNAPSHOT = HEADER_PREFIX + "CopyDestinationSnapshot";
    /**
     * Flag indicating if the blob's content is encrypted on the server.
     */
    @Metadata(label = "consumer", description = "Flag indicating if the blob's content is encrypted on the server.",
              javaType = "boolean")
    public static final String IS_SERVER_ENCRYPTED = HEADER_PREFIX + "IsServerEncrypted";
    /**
     * Flag indicating if the blob was incrementally copied.
     */
    @Metadata(label = "consumer", description = "Flag indicating if the blob was incrementally copied.", javaType = "boolean")
    public static final String IS_INCREMENTAL_COPY = HEADER_PREFIX + "IsIncrementalCopy";
    /**
     * The access tier of the blob, such as HOT, COOL, COLD or ARCHIVE. uploadBlockBlob, uploadBlockBlobChunked and
     * commitBlobBlockList give it to the blob they write, and setBlobTier sets it, with the message body used when the
     * header is not set. The consumer, getBlob, downloadBlobToFile and setBlobTier set it to the access tier of the
     * blob.
     */
    @Metadata(description = "The access tier of the blob, such as HOT, COOL, COLD or ARCHIVE. uploadBlockBlob,"
                            + " uploadBlockBlobChunked and commitBlobBlockList give it to the blob they write, and setBlobTier sets"
                            + " it, with the message body used when the header is not set. The consumer, getBlob, downloadBlobToFile"
                            + " and setBlobTier set it to the access tier of the blob.",
              javaType = "com.azure.storage.blob.models.AccessTier")
    public static final String ACCESS_TIER = HEADER_PREFIX + "AccessTier";
    /**
     * Flag indicating if the access tier of the blob was inferred from properties of the blob.
     */
    @Metadata(label = "consumer",
              description = "Flag indicating if the access tier of the blob was inferred from properties of the blob.",
              javaType = "boolean")
    public static final String IS_ACCESS_TIER_INFRRRED = HEADER_PREFIX + "IsAccessTierInferred";
    /**
     * Archive status of the blob.
     */
    @Metadata(label = "consumer", description = "Archive status of the blob.",
              javaType = "com.azure.storage.blob.models.ArchiveStatus")
    public static final String ARCHIVE_STATUS = HEADER_PREFIX + "ArchiveStatus";
    /**
     * The SHA-256 hash of the customer-provided key that encrypts the blob, when the blob is encrypted with such a key.
     * Set by the consumer and the operations that read the blob or its properties, and by the operations that upload a
     * block blob or append to a blob.
     */
    @Metadata(label = "consumer",
              description = "The SHA-256 hash of the customer-provided key that encrypts the blob, when the blob is encrypted"
                            + " with such a key. Set by the consumer and the operations that read the blob or its properties,"
                            + " and by the operations that upload a block blob or append to a blob.",
              javaType = "String")
    public static final String ENCRYPTION_KEY_SHA_256 = HEADER_PREFIX + "EncryptionKeySha256";
    /**
     * The name of the encryption scope that encrypts the uploaded content, when the blob uses one. Set by the
     * operations that upload a block blob, append to a blob or upload pages.
     */
    @Metadata(label = "producer",
              description = "The name of the encryption scope that encrypts the uploaded content, when the blob uses one. Set by"
                            + " the operations that upload a block blob, append to a blob or upload pages.",
              javaType = "String")
    public static final String ENCRYPTION_SCOPE = HEADER_PREFIX + "EncryptionScope";
    /**
     * Datetime when the access tier of the blob last changed.
     */
    @Metadata(label = "consumer", description = "Datetime when the access tier of the blob last changed.",
              javaType = "java.time.OffsetDateTime")
    public static final String ACCESS_TIER_CHANGE_TIME = HEADER_PREFIX + "accessTierChangeTime";
    /**
     * The metadata, as a map of strings, that createBlobContainer gives to the container, or that uploadBlockBlob,
     * uploadBlockBlobChunked, commitBlobBlockList, createAppendBlob, createPageBlob and createBlobSnapshot give to the
     * blob or the snapshot. The consumer, getBlob and downloadBlobToFile set it to the metadata of the blob.
     */
    @Metadata(description = "The metadata, as a map of strings, that createBlobContainer gives to the container, or that"
                            + " uploadBlockBlob, uploadBlockBlobChunked, commitBlobBlockList, createAppendBlob, createPageBlob and"
                            + " createBlobSnapshot give to the blob or the snapshot. The consumer, getBlob and downloadBlobToFile"
                            + " set it to the metadata of the blob.",
              javaType = "Map<String,String>")
    public static final String METADATA = HEADER_PREFIX + "Metadata";
    /**
     * The number of committed blocks of the append blob. The consumer, getBlob, downloadBlobToFile and commitAppendBlob
     * set it.
     */
    @Metadata(label = "consumer",
              description = "The number of committed blocks of the append blob. The consumer, getBlob, downloadBlobToFile and"
                            + " commitAppendBlob set it.",
              javaType = "Integer")
    public static final String COMMITTED_BLOCK_COUNT = HEADER_PREFIX + "CommittedBlockCount";
    /**
     * The offset in the append blob at which commitAppendBlob appended the block.
     */
    @Metadata(label = "consumer",
              description = "The offset in the append blob at which commitAppendBlob appended the block.",
              javaType = "String")
    public static final String APPEND_OFFSET = HEADER_PREFIX + "AppendOffset";
    /**
     * The HTTP headers of the response of the Blob Storage service, as a com.azure.core.http.HttpHeaders, which most
     * producer operations set.
     */
    @Metadata(label = "consumer",
              description = "The HTTP headers of the response of the Blob Storage service, as a com.azure.core.http.HttpHeaders,"
                            + " which most producer operations set.",
              javaType = "com.azure.core.http.HttpHeaders")
    public static final String RAW_HTTP_HEADERS = HEADER_PREFIX + "RawHttpHeaders";
    /**
     * The path of the file that downloadBlobToFile, or the consumer with fileDir, downloaded the blob into.
     */
    @Metadata(label = "consumer",
              description = "The path of the file that downloadBlobToFile, or the consumer with fileDir, downloaded the blob"
                            + " into.",
              javaType = "String")
    public static final String FILE_NAME = HEADER_PREFIX + "FileName";
    /**
     * The URL of the blob, with a read-only SAS, that downloadLink generates.
     */
    @Metadata(label = "consumer",
              description = "The URL of the blob, with a read-only SAS, that downloadLink generates.",
              javaType = "String")
    public static final String DOWNLOAD_LINK = HEADER_PREFIX + "DownloadLink";
    // headers to be retrieved
    /**
     * A com.azure.storage.blob.models.ListBlobsOptions for listBlobs and listBlobVersions. The
     * CamelAzureStorageBlobListDetails header, the prefix and the page size headers or options replace its details,
     * prefix and page size when they are set. When a regex is set, no prefix is used.
     */
    @Metadata(label = "producer",
              description = "A com.azure.storage.blob.models.ListBlobsOptions for listBlobs and listBlobVersions. The"
                            + " CamelAzureStorageBlobListDetails header, the prefix and the page size headers or options replace"
                            + " its details, prefix and page size when they are set. When a regex is set, no prefix is used.",
              javaType = "com.azure.storage.blob.models.ListBlobsOptions")
    public static final String LIST_BLOB_OPTIONS = HEADER_PREFIX + "ListBlobOptions";
    /**
     * Which extra data listBlobs and listBlobVersions return for each blob, such as metadata, tags, snapshots, versions
     * or deleted blobs, as a com.azure.storage.blob.models.BlobListDetails. listBlobVersions always adds the versions.
     */
    @Metadata(label = "producer",
              description = "Which extra data listBlobs and listBlobVersions return for each blob, such as metadata, tags,"
                            + " snapshots, versions or deleted blobs, as a com.azure.storage.blob.models.BlobListDetails."
                            + " listBlobVersions always adds the versions.",
              javaType = "com.azure.storage.blob.models.BlobListDetails")
    public static final String BLOB_LIST_DETAILS = HEADER_PREFIX + "ListDetails";
    /**
     * List only the blobs whose names start with this prefix, for listBlobs and listBlobVersions. It replaces the
     * prefix option, and is not used when a regex is set.
     */
    @Metadata(label = "producer",
              description = "List only the blobs whose names start with this prefix, for listBlobs and listBlobVersions. It"
                            + " replaces the prefix option, and is not used when a regex is set.",
              javaType = "String")
    public static final String PREFIX = HEADER_PREFIX + "Prefix";
    /**
     * List only the blobs whose whole names match this Java regular expression, for listBlobs and listBlobVersions. It
     * replaces the regex option. When it is set, no prefix is used.
     */
    @Metadata(label = "producer",
              description = "List only the blobs whose whole names match this Java regular expression, for listBlobs and"
                            + " listBlobVersions. It replaces the regex option. When it is set, no prefix is used.",
              javaType = "String")
    public static final String REGEX = HEADER_PREFIX + "Regex";
    /**
     * The number of blobs per page, at most 5000, that the service returns for listBlobs, listBlobVersions and
     * findBlobsByTags. They still return the blobs of all pages. It replaces the maxResultsPerPage option.
     */
    @Metadata(label = "producer",
              description = "The number of blobs per page, at most 5000, that the service returns for listBlobs, listBlobVersions"
                            + " and findBlobsByTags. They still return the blobs of all pages. It replaces the maxResultsPerPage"
                            + " option.",
              javaType = "Integer")
    public static final String MAX_RESULTS_PER_PAGE = HEADER_PREFIX + "MaxResultsPerPage";
    /**
     * The time within which each request of the producer to the Blob Storage service must complete, or it fails with an
     * exception. It replaces the timeout option.
     */
    @Metadata(label = "producer",
              description = "The time within which each request of the producer to the Blob Storage service must complete, or it"
                            + " fails with an exception. It replaces the timeout option.",
              javaType = "java.time.Duration")
    public static final String TIMEOUT = HEADER_PREFIX + "Timeout";
    /**
     * The anonymous public read access of the container that createBlobContainer creates: CONTAINER for the container
     * and its blobs, or BLOB for the blobs only. If not set, the container is private.
     */
    @Metadata(label = "producer",
              description = "The anonymous public read access of the container that createBlobContainer creates: CONTAINER for"
                            + " the container and its blobs, or BLOB for the blobs only. If not set, the container is private.",
              javaType = "com.azure.storage.blob.models.PublicAccessType")
    public static final String PUBLIC_ACCESS_TYPE = HEADER_PREFIX + "PublicAccessType";
    /**
     * The conditions, as a com.azure.storage.blob.models.BlobRequestConditions, that the blob or container must meet
     * for the request to succeed: ETag, modification time, blob tags and lease ID. Used by deleteBlobContainer and by
     * most blob operations, while stageBlockBlobList, getBlobBlockList and setBlobTier only use its lease ID.
     */
    @Metadata(label = "producer",
              description = "The conditions, as a com.azure.storage.blob.models.BlobRequestConditions, that the blob or container"
                            + " must meet for the request to succeed: ETag, modification time, blob tags and lease ID. Used by"
                            + " deleteBlobContainer and by most blob operations, while stageBlockBlobList, getBlobBlockList and"
                            + " setBlobTier only use its lease ID.",
              javaType = "com.azure.storage.blob.models.BlobRequestConditions")
    public static final String BLOB_REQUEST_CONDITION = HEADER_PREFIX + "RequestCondition";
    /**
     * The name of the container for the producer. It replaces the containerName option.
     */
    @Metadata(label = "producer",
              description = "The name of the container for the producer. It replaces the containerName option.",
              javaType = "String")
    public static final String BLOB_CONTAINER_NAME = HEADER_PREFIX + "BlobContainerName";
    /**
     * The name of the blob. The consumer sets it to the name of the blob it read. For the producer it replaces the
     * blobName option.
     */
    @Metadata(label = "common",
              description = "The name of the blob. The consumer sets it to the name of the blob it read. For the producer it"
                            + " replaces the blobName option.",
              javaType = "String")
    public static final String BLOB_NAME = HEADER_PREFIX + "BlobName";
    /**
     * The name of the container the blob was consumed from. It is not the CamelAzureStorageBlobBlobContainerName
     * header, which overrides the container of a producer.
     */
    @Metadata(label = "consumer",
              description = "The name of the container the blob was consumed from. It is not the"
                            + " CamelAzureStorageBlobBlobContainerName header, which overrides the container of a producer.",
              javaType = "String")
    public static final String CONSUMED_CONTAINER_NAME = HEADER_PREFIX + "ConsumedContainerName";
    /**
     * The directory that downloadBlobToFile downloads the blob into. It replaces the fileDir option.
     */
    @Metadata(label = "producer",
              description = "The directory that downloadBlobToFile downloads the blob into. It replaces the fileDir option.",
              javaType = "String")
    public static final String FILE_DIR = HEADER_PREFIX + "FileDir";
    /**
     * A range of bytes of the page blob, as a com.azure.storage.blob.models.PageRange, whose start is a multiple of 512
     * and whose end is a multiple of 512 minus 1, such as 0-511 or 512-1023. uploadPageBlob writes, and clearPageBlob
     * clears, this range, and both require it. For createPageBlob and resizePageBlob the blob ends with the range: its
     * size is the end of the range plus 1. With blobType pageblob, it is the range that getBlob, downloadBlobToFile and
     * getPageBlobRanges read, instead of blobOffset and dataCount.
     */
    @Metadata(label = "producer",
              description = "A range of bytes of the page blob, as a com.azure.storage.blob.models.PageRange, whose start is a"
                            + " multiple of 512 and whose end is a multiple of 512 minus 1, such as 0-511 or 512-1023."
                            + " uploadPageBlob writes, and clearPageBlob clears, this range, and both require it. For createPageBlob"
                            + " and resizePageBlob the blob ends with the range: its size is the end of the range plus 1. With"
                            + " blobType pageblob, it is"
                            + " the range that getBlob, downloadBlobToFile and getPageBlobRanges read, instead of blobOffset and"
                            + " dataCount.",
              javaType = "com.azure.storage.blob.models.PageRange")
    public static final String PAGE_BLOB_RANGE = HEADER_PREFIX + "PageBlobRange";
    /**
     * The size in bytes of the page blob that createPageBlob creates, or that resizePageBlob sets: a multiple of 512,
     * up to 8 TiB. It replaces the pageBlobSize option, and is not used when the CamelAzureStorageBlobPageBlobRange
     * header is set.
     */
    @Metadata(label = "producer",
              description = "The size in bytes of the page blob that createPageBlob creates, or that resizePageBlob sets: a"
                            + " multiple of 512, up to 8 TiB. It replaces the pageBlobSize option, and is not used when the"
                            + " CamelAzureStorageBlobPageBlobRange header is set.",
              javaType = "Long")
    public static final String PAGE_BLOB_SIZE = HEADER_PREFIX + "PageBlobSize";
    /**
     * Whether stageBlockBlobList only stages the blocks. If false, it commits them right away. It replaces the
     * commitBlockListLater option.
     */
    @Metadata(label = "producer",
              description = "Whether stageBlockBlobList only stages the blocks. If false, it commits them right away. It replaces"
                            + " the commitBlockListLater option.",
              javaType = "boolean")
    public static final String COMMIT_BLOCK_LIST_LATER = HEADER_PREFIX + "CommitBlobBlockListLater";
    /**
     * Which blocks of the block blob getBlobBlockList returns: COMMITTED, UNCOMMITTED or ALL. It replaces the
     * blockListType option.
     */
    @Metadata(label = "producer",
              description = "Which blocks of the block blob getBlobBlockList returns: COMMITTED, UNCOMMITTED or ALL. It replaces"
                            + " the blockListType option.",
              javaType = "com.azure.storage.blob.models.BlockListType")
    public static final String BLOCK_LIST_TYPE = HEADER_PREFIX + "BlockListType";
    /**
     * Whether commitAppendBlob first creates the append blob if it does not exist. It replaces the createAppendBlob
     * option.
     */
    @Metadata(label = "producer",
              description = "Whether commitAppendBlob first creates the append blob if it does not exist. It replaces the"
                            + " createAppendBlob option.",
              javaType = "boolean")
    public static final String CREATE_APPEND_BLOB = HEADER_PREFIX + "CreateAppendBlob";
    /**
     * Whether uploadPageBlob first creates the page blob if it does not exist. It replaces the createPageBlob option.
     */
    @Metadata(label = "producer",
              description = "Whether uploadPageBlob first creates the page blob if it does not exist. It replaces the"
                            + " createPageBlob option.",
              javaType = "boolean")
    public static final String CREATE_PAGE_BLOB = HEADER_PREFIX + "CreatePageBlob";
    /**
     * What deleteBlob does with the snapshots of the blob: INCLUDE deletes the blob and its snapshots, ONLY deletes the
     * snapshots only. If not set, deleteBlob deletes the blob, which fails if the blob has snapshots. Do not set it
     * when the blob to delete is a snapshot.
     */
    @Metadata(label = "producer",
              description = "What deleteBlob does with the snapshots of the blob: INCLUDE deletes the blob and its snapshots,"
                            + " ONLY deletes the snapshots only. If not set, deleteBlob deletes the blob, which fails if the blob"
                            + " has snapshots. Do not set it when the blob to delete is a snapshot.",
              javaType = "com.azure.storage.blob.models.DeleteSnapshotsOptionType")
    public static final String DELETE_SNAPSHOT_OPTION_TYPE = HEADER_PREFIX + "DeleteSnapshotsOptionType";
    /**
     * The options of listBlobContainers, as a com.azure.storage.blob.models.ListBlobContainersOptions: the prefix of
     * the names of the containers to list, whether to include their metadata or deleted containers, and the number of
     * containers per page. If not set, listBlobContainers lists all containers without their metadata.
     */
    @Metadata(label = "producer",
              description = "The options of listBlobContainers, as a com.azure.storage.blob.models.ListBlobContainersOptions: the"
                            + " prefix of the names of the containers to list, whether to include their metadata or deleted"
                            + " containers, and the number of containers per page. If not set, listBlobContainers lists all"
                            + " containers without their metadata.",
              javaType = "com.azure.storage.blob.models.ListBlobContainersOptions")
    public static final String LIST_BLOB_CONTAINERS_OPTIONS = HEADER_PREFIX + "ListBlobContainersOptions";
    /**
     * The block size, maximum concurrency and maximum single upload size of a parallel transfer, as a
     * com.azure.storage.blob.models.ParallelTransferOptions: for downloadBlobToFile, and for uploadBlockBlobChunked,
     * where it replaces the blockSize, maxConcurrency and maxSingleUploadSize options.
     */
    @Metadata(label = "producer",
              description = "The block size, maximum concurrency and maximum single upload size of a parallel transfer, as a"
                            + " com.azure.storage.blob.models.ParallelTransferOptions: for downloadBlobToFile, and for"
                            + " uploadBlockBlobChunked, where it replaces the blockSize, maxConcurrency and maxSingleUploadSize"
                            + " options.",
              javaType = "com.azure.storage.blob.models.ParallelTransferOptions")
    public static final String PARALLEL_TRANSFER_OPTIONS = HEADER_PREFIX + "ParallelTransferOptions";
    /**
     * The path of the local file that uploadBlockBlobChunked uploads, instead of the message body.
     */
    @Metadata(label = "producer",
              description = "The path of the local file that uploadBlockBlobChunked uploads, instead of the message body.",
              javaType = "String")
    public static final String FILE_PATH = HEADER_PREFIX + "FilePath";
    /**
     * The size in bytes of each block that uploadBlockBlobChunked stages, from 1 byte to 4000 MiB. It replaces the
     * blockSize option.
     */
    @Metadata(label = "producer",
              description = "The size in bytes of each block that uploadBlockBlobChunked stages, from 1 byte to 4000 MiB. It"
                            + " replaces the blockSize option.",
              javaType = "Long")
    public static final String BLOCK_SIZE = HEADER_PREFIX + "BlockSize";
    /**
     * The maximum number of requests that uploadBlockBlobChunked sends in parallel. It replaces the maxConcurrency
     * option.
     */
    @Metadata(label = "producer",
              description = "The maximum number of requests that uploadBlockBlobChunked sends in parallel. It replaces the"
                            + " maxConcurrency option.",
              javaType = "Integer")
    public static final String MAX_CONCURRENCY = HEADER_PREFIX + "MaxConcurrency";
    /**
     * The size in bytes, from 1 byte to 5000 MiB, up to which uploadBlockBlobChunked uploads the data in a single
     * request. It replaces the maxSingleUploadSize option.
     */
    @Metadata(label = "producer",
              description = "The size in bytes, from 1 byte to 5000 MiB, up to which uploadBlockBlobChunked uploads the data in a"
                            + " single request. It replaces the maxSingleUploadSize option.",
              javaType = "Long")
    public static final String MAX_SINGLE_UPLOAD_SIZE = HEADER_PREFIX + "MaxSingleUploadSize";
    /**
     * How long, in milliseconds, the link that downloadLink generates stays valid. It replaces the
     * downloadLinkExpiration option.
     */
    @Metadata(label = "producer",
              description = "How long, in milliseconds, the link that downloadLink generates stays valid. It replaces the"
                            + " downloadLinkExpiration option.",
              javaType = "Long")
    public static final String DOWNLOAD_LINK_EXPIRATION = HEADER_PREFIX + "DownloadLinkExpiration";
    /**
     * The name of the storage account of the source blob of copyBlob, which requires it.
     */
    @Metadata(label = "producer",
              description = "The name of the storage account of the source blob of copyBlob, which requires it.",
              javaType = "String")
    public static final String SOURCE_BLOB_ACCOUNT_NAME = HEADER_PREFIX + "SourceBlobAccountName";
    /**
     * The name of the container of the source blob of copyBlob, which requires it.
     */
    @Metadata(label = "producer",
              description = "The name of the container of the source blob of copyBlob, which requires it.",
              javaType = "String")
    public static final String SOURCE_BLOB_CONTAINER_NAME = HEADER_PREFIX + "SourceBlobContainerName";
    public static final String DESTINATION_BLOB_NAME = HEADER_PREFIX + "DestinationBlobContainerName";
    // change feed
    /**
     * The time from which getChangeFeed returns the events of the change feed. Events of the previous hour can also be
     * returned, and events of this hour can be missing: round the start time down to the hour to get all of them. It
     * replaces the changeFeedStartTime option.
     */
    @Metadata(label = "producer",
              description = "The time from which getChangeFeed returns the events of the change feed. Events of the previous hour"
                            + " can also be returned, and events of this hour can be missing: round the start time down to the hour"
                            + " to get all of them. It replaces the changeFeedStartTime option.",
              javaType = "java.time.OffsetDateTime")
    public static final String CHANGE_FEED_START_TIME = HEADER_PREFIX + "ChangeFeedStartTime";
    /**
     * The time until which getChangeFeed returns the events of the change feed. Events of the next hour can also be
     * returned, and events of this hour can be missing: round the end time up to the hour to get all of them. It
     * replaces the changeFeedEndTime option.
     */
    @Metadata(label = "producer",
              description = "The time until which getChangeFeed returns the events of the change feed. Events of the next hour"
                            + " can also be returned, and events of this hour can be missing: round the end time up to the hour to"
                            + " get all of them. It replaces the changeFeedEndTime option.",
              javaType = "java.time.OffsetDateTime")
    public static final String CHANGE_FEED_END_TIME = HEADER_PREFIX + "ChangeFeedEndTime";
    /**
     * A com.azure.core.util.Context that getChangeFeed passes through the HTTP pipeline of the Azure SDK, when a start
     * or end time is set. It replaces the changeFeedContext option.
     */
    @Metadata(label = "producer",
              description = "A com.azure.core.util.Context that getChangeFeed passes through the HTTP pipeline of the Azure SDK,"
                            + " when a start or end time is set. It replaces the changeFeedContext option.",
              javaType = "com.azure.core.util.Context")
    public static final String CHANGE_FEED_CONTEXT = HEADER_PREFIX + "Context";
    /**
     * The ID of a blob snapshot. createBlobSnapshot sets it to the ID of the snapshot it created. For getBlob,
     * downloadBlobToFile and downloadLink it is the snapshot to read instead of the blob, and it replaces the
     * snapshotId option.
     */
    @Metadata(description = "The ID of a blob snapshot. createBlobSnapshot sets it to the ID of the snapshot it created. For"
                            + " getBlob, downloadBlobToFile and downloadLink it is the snapshot to read instead of the blob, and it"
                            + " replaces the snapshotId option.",
              javaType = "String")
    public static final String BLOB_SNAPSHOT_ID = HEADER_PREFIX + "SnapshotId";
    /**
     * The ID of a blob version. For getBlob, downloadBlobToFile and downloadLink it is the version to read instead of
     * the current version, and it replaces the versionId option. The consumer, getBlob and downloadBlobToFile set it to
     * the version of the blob they read, when the storage account has blob versioning enabled.
     */
    @Metadata(description = "The ID of a blob version. For getBlob, downloadBlobToFile and downloadLink it is the version to read"
                            + " instead of the current version, and it replaces the versionId option. The consumer, getBlob and"
                            + " downloadBlobToFile set it to the version of the blob they read, when the storage account has blob"
                            + " versioning enabled.",
              javaType = "String")
    public static final String BLOB_VERSION_ID = HEADER_PREFIX + "VersionId";
    /**
     * Whether the blob that the consumer, getBlob or downloadBlobToFile read is the current version of the blob.
     */
    @Metadata(label = "consumer",
              description = "Whether the blob that the consumer, getBlob or downloadBlobToFile read is the current version of the"
                            + " blob.",
              javaType = "Boolean")
    public static final String BLOB_IS_CURRENT_VERSION = HEADER_PREFIX + "IsCurrentVersion";
    /**
     * The blob index tags, as a map of strings. setBlobTags sets them on the blob, with the message body used when the
     * header is not set. getBlobTags sets the header to the tags of the blob.
     */
    @Metadata(description = "The blob index tags, as a map of strings. setBlobTags sets them on the blob, with the message"
                            + " body used when the header is not set. getBlobTags sets the header to the tags of the blob.",
              javaType = "Map<String,String>")
    public static final String BLOB_TAGS = HEADER_PREFIX + "Tags";
    /**
     * The SQL-like expression on the blob index tags with which findBlobsByTags finds blobs across the storage account,
     * with the tag names in double quotes and the values in single quotes. If not set, the message body is the
     * expression.
     */
    @Metadata(label = "producer",
              description = "The SQL-like expression on the blob index tags with which findBlobsByTags finds blobs across the"
                            + " storage account, with the tag names in double quotes and the values in single quotes. If not"
                            + " set, the message body is the expression.",
              javaType = "String")
    public static final String BLOB_TAG_FILTER = HEADER_PREFIX + "TagFilter";
    /**
     * Whether the blob has a legal hold, which protects it from changes and deletion until the hold is cleared.
     * setBlobLegalHold sets or clears the legal hold, with the message body used when the header is not set, and then
     * sets the header to the legal hold state that the service returns.
     */
    @Metadata(description = "Whether the blob has a legal hold, which protects it from changes and deletion until the hold is"
                            + " cleared. setBlobLegalHold sets or clears the legal hold, with the message body used when the header"
                            + " is not set, and then sets the header to the legal hold state that the service returns.",
              javaType = "Boolean")
    public static final String BLOB_LEGAL_HOLD = HEADER_PREFIX + "LegalHold";
    /**
     * The immutability policy, as a com.azure.storage.blob.models.BlobImmutabilityPolicy, that
     * setBlobImmutabilityPolicy sets on the blob. When it is set, the expiry time and mode headers are not used. If not
     * set, a BlobImmutabilityPolicy in the message body is used.
     */
    @Metadata(label = "producer",
              description = "The immutability policy, as a com.azure.storage.blob.models.BlobImmutabilityPolicy, that"
                            + " setBlobImmutabilityPolicy sets on the blob. When it is set, the expiry time and mode headers are not"
                            + " used. If not set, a BlobImmutabilityPolicy in the message body is used.",
              javaType = "com.azure.storage.blob.models.BlobImmutabilityPolicy")
    public static final String BLOB_IMMUTABILITY_POLICY = HEADER_PREFIX + "ImmutabilityPolicy";
    /**
     * The time until which the immutability policy that setBlobImmutabilityPolicy sets protects the blob. Required
     * unless a BlobImmutabilityPolicy is in the message body or in the CamelAzureStorageBlobImmutabilityPolicy header.
     * setBlobImmutabilityPolicy sets it to the expiry time that the service returns.
     */
    @Metadata(label = "producer",
              description = "The time until which the immutability policy that setBlobImmutabilityPolicy sets protects the blob."
                            + " Required unless a BlobImmutabilityPolicy is in the message body or in the"
                            + " CamelAzureStorageBlobImmutabilityPolicy header. setBlobImmutabilityPolicy sets it to the expiry time"
                            + " that the service returns.",
              javaType = "java.time.OffsetDateTime")
    public static final String BLOB_IMMUTABILITY_POLICY_EXPIRY_TIME = HEADER_PREFIX + "ImmutabilityPolicyExpiryTime";
    /**
     * The mode of the immutability policy that setBlobImmutabilityPolicy sets: UNLOCKED, the default, which can still
     * be changed or deleted, or LOCKED, which can only be extended. setBlobImmutabilityPolicy sets it to the mode that
     * the service returns.
     */
    @Metadata(label = "producer",
              description = "The mode of the immutability policy that setBlobImmutabilityPolicy sets: UNLOCKED, the default,"
                            + " which can still be changed or deleted, or LOCKED, which can only be extended."
                            + " setBlobImmutabilityPolicy sets it to the mode that the service returns.",
              javaType = "com.azure.storage.blob.models.BlobImmutabilityPolicyMode")
    public static final String BLOB_IMMUTABILITY_POLICY_MODE = HEADER_PREFIX + "ImmutabilityPolicyMode";
    /**
     * The priority, STANDARD or HIGH, with which setBlobTier rehydrates a blob from the archive tier. Not used when the
     * blob is not in the archive tier.
     */
    @Metadata(label = "producer",
              description = "The priority, STANDARD or HIGH, with which setBlobTier rehydrates a blob from the archive tier. Not"
                            + " used when the blob is not in the archive tier.",
              javaType = "com.azure.storage.blob.models.RehydratePriority")
    public static final String REHYDRATE_PRIORITY = HEADER_PREFIX + "RehydratePriority";

    private BlobConstants() {
    }
}
