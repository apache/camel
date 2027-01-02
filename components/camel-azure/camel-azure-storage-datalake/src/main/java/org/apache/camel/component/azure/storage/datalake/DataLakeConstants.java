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
package org.apache.camel.component.azure.storage.datalake;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class DataLakeConstants {
    private static final String HEADER_PREFIX = "CamelAzureStorageDataLake";

    /**
     * The options of listFileSystem, as a com.azure.storage.file.datalake.models.ListFileSystemsOptions, such as a
     * prefix of the file system names, the number of file systems per page and the details to return.
     */
    @Metadata(label = "producer",
              description = "The options of listFileSystem, as a com.azure.storage.file.datalake.models.ListFileSystemsOptions,"
                            + " such as a prefix of the file system names, the number of file systems per page and the details to"
                            + " return.",
              javaType = "com.azure.storage.file.datalake.models.ListFileSystemsOptions")
    public static final String LIST_FILESYSTEMS_OPTIONS = HEADER_PREFIX + "ListFileSystemsOptions";
    /**
     * The time within which each call to the service must complete, or it fails with an exception. It replaces the
     * timeout option.
     */
    @Metadata(label = "producer",
              description = "The time within which each call to the service must complete, or it fails with an exception. It"
                            + " replaces the timeout option.",
              javaType = "java.time.Duration")
    public static final String TIMEOUT = HEADER_PREFIX + "Timeout";
    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(label = "producer",
              description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "org.apache.camel.component.azure.storage.datalake.DataLakeOperationsDefinition")
    public static final String DATALAKE_OPERATION = HEADER_PREFIX + "Operation";
    /**
     * The name of the file system that the producer operates on, all lowercase. It replaces the fileSystemName option.
     */
    @Metadata(label = "producer",
              description = "The name of the file system that the producer operates on, all lowercase. It replaces the"
                            + " fileSystemName option.",
              javaType = "String")
    public static final String FILESYSTEM_NAME = HEADER_PREFIX + "FileSystemName";
    /**
     * The path of the directory for createFile and deleteDirectory. It replaces the directoryName option.
     */
    @Metadata(label = "producer",
              description = "The path of the directory for createFile and deleteDirectory. It replaces the directoryName option.",
              javaType = "String")
    public static final String DIRECTORY_NAME = HEADER_PREFIX + "DirectoryName";
    /**
     * (producer) The path of the file in the file system for the operations on a file, or for createFile the name of
     * the file to create in the directory. It replaces the fileName option. downloadToFile sets it to the path of the
     * local file that it wrote. (consumer) The path of the consumed file in the file system.
     */
    @Metadata(description = "(producer) The path of the file in the file system for the operations on a file, or for createFile"
                            + " the name of the file to create in the directory. It replaces the fileName option. downloadToFile"
                            + " sets it to the path of the local file that it wrote. (consumer) The path of the consumed file in"
                            + " the file system.",
              javaType = "String")
    public static final String FILE_NAME = HEADER_PREFIX + "FileName";
    /**
     * (producer) The metadata, as name-value pairs, that createFileSystem, createFile, upload and uploadFromFile give
     * to the file system or file. (consumer) The metadata of the file, set by the consumer with fileDir, getFile with
     * an OutputStream body and downloadToFile.
     */
    @Metadata(description = "(producer) The metadata, as name-value pairs, that createFileSystem, createFile, upload and"
                            + " uploadFromFile give to the file system or file. (consumer) The metadata of the file, set by the"
                            + " consumer with fileDir, getFile with an OutputStream body and downloadToFile.",
              javaType = "Map<String, String>")
    public static final String METADATA = HEADER_PREFIX + "Metadata";
    /**
     * The public access level, CONTAINER or BLOB, of the file system that createFileSystem creates. If not set, the
     * data of the file system is private.
     */
    @Metadata(label = "producer",
              description = "The public access level, CONTAINER or BLOB, of the file system that createFileSystem creates. If not"
                            + " set, the data of the file system is private.",
              javaType = "com.azure.storage.file.datalake.models.PublicAccessType")
    public static final String PUBLIC_ACCESS_TYPE = HEADER_PREFIX + "PublicAccessType";
    /**
     * The HTTP headers of the response of the service, as they were received. Set by the producer operations, except
     * listFileSystem, listPaths, uploadFromFile and getFile without an OutputStream body, and by the consumer with
     * fileDir.
     */
    @Metadata(label = "consumer",
              description = "The HTTP headers of the response of the service, as they were received. Set by the producer"
                            + " operations, except listFileSystem, listPaths, uploadFromFile and getFile without an OutputStream"
                            + " body, and by the consumer with fileDir.",
              javaType = "com.azure.core.http.HttpHeaders")
    public static final String RAW_HTTP_HEADERS = HEADER_PREFIX + "RawHttpHeaders";
    /**
     * The conditions, such as an ETag, a modification time or a lease ID, that the file, directory or file system must
     * meet for the request to succeed, as a com.azure.storage.file.datalake.models.DataLakeRequestConditions. For
     * getFile, downloadToFile, deleteFile, flushToFile, upload, uploadFromFile, createFile, deleteDirectory and
     * deleteFileSystem. appendToFile only uses its lease ID.
     */
    @Metadata(label = "producer",
              description = "The conditions, such as an ETag, a modification time or a lease ID, that the file, directory or file"
                            + " system must meet for the request to succeed, as a"
                            + " com.azure.storage.file.datalake.models.DataLakeRequestConditions. For getFile, downloadToFile,"
                            + " deleteFile, flushToFile, upload, uploadFromFile, createFile, deleteDirectory and deleteFileSystem."
                            + " appendToFile only uses its lease ID.",
              javaType = "com.azure.storage.file.datalake.models.DataLakeRequestConditions")
    public static final String DATALAKE_REQUEST_CONDITION = HEADER_PREFIX + "RequestCondition";
    /**
     * The options of listPaths, as a com.azure.storage.file.datalake.models.ListPathsOptions. When it is set, the path,
     * recursive, maxResults and userPrincipalNameReturned options and headers are not used.
     */
    @Metadata(label = "producer",
              description = "The options of listPaths, as a com.azure.storage.file.datalake.models.ListPathsOptions. When it is"
                            + " set, the path, recursive, maxResults and userPrincipalNameReturned options and headers are not"
                            + " used.",
              javaType = "com.azure.storage.file.datalake.models.ListPathsOptions")
    public static final String LIST_PATH_OPTIONS = HEADER_PREFIX + "ListPathOptions";
    /**
     * For listPaths, the path of the directory to list; for uploadFromFile, the path of the local file to upload. It
     * replaces the path option.
     */
    @Metadata(label = "producer",
              description = "For listPaths, the path of the directory to list; for uploadFromFile, the path of the local file to"
                            + " upload. It replaces the path option.",
              javaType = "String")
    public static final String PATH = HEADER_PREFIX + "Path";
    /**
     * Whether listPaths also lists the paths in the subdirectories, and whether deleteDirectory deletes a directory
     * that is not empty, with all its content. It replaces the recursive option.
     */
    @Metadata(label = "producer",
              description = "Whether listPaths also lists the paths in the subdirectories, and whether deleteDirectory deletes a"
                            + " directory that is not empty, with all its content. It replaces the recursive option.",
              javaType = "Boolean")
    public static final String RECURSIVE = HEADER_PREFIX + "Recursive";
    /**
     * The number of paths per page, at most 5000, that the service returns for listPaths, which still returns the paths
     * of all pages. It replaces the maxResults option.
     */
    @Metadata(label = "producer",
              description = "The number of paths per page, at most 5000, that the service returns for listPaths, which still"
                            + " returns the paths of all pages. It replaces the maxResults option.",
              javaType = "Integer")
    public static final String MAX_RESULTS = HEADER_PREFIX + "MaxResults";
    /**
     * Whether listPaths returns the owner and group of each path as user principal names instead of Microsoft Entra ID
     * object IDs. It replaces the userPrincipalNameReturned option.
     */
    @Metadata(label = "producer",
              description = "Whether listPaths returns the owner and group of each path as user principal names instead of"
                            + " Microsoft Entra ID object IDs. It replaces the userPrincipalNameReturned option.",
              javaType = "Boolean")
    public static final String USER_PRINCIPAL_NAME_RETURNED = HEADER_PREFIX + "UserPrincipalNameReturned";
    /**
     * A Java regular expression that the whole path of a listed file or directory must match for listPaths to return
     * it. It replaces the regex option.
     */
    @Metadata(label = "producer",
              description = "A Java regular expression that the whole path of a listed file or directory must match for listPaths"
                            + " to return it. It replaces the regex option.",
              javaType = "String")
    public static final String REGEX = HEADER_PREFIX + "Regex";
    /**
     * The local directory that downloadToFile downloads the file into. It replaces the fileDir option.
     */
    @Metadata(label = "producer",
              description = "The local directory that downloadToFile downloads the file into. It replaces the fileDir option.",
              javaType = "String")
    public static final String FILE_DIR = HEADER_PREFIX + "FileDir";
    /**
     * The access tier of the file, set by the consumer with fileDir and downloadToFile. Output only: the producer does
     * not read this header.
     */
    @Metadata(label = "consumer",
              description = "The access tier of the file, set by the consumer with fileDir and downloadToFile. Output only:"
                            + " the producer does not read this header.",
              javaType = "com.azure.storage.file.datalake.models.AccessTier")
    public static final String ACCESS_TIER = HEADER_PREFIX + "AccessTier";
    /**
     * The MD5 hash of the content. For appendToFile, the service checks the appended content against it and the request
     * fails if they differ. For getFile with an OutputStream body and downloadToFile, any value makes the service
     * return the MD5 hash of the range read, which must then be at most 4 MiB. The consumer with fileDir, getFile with
     * an OutputStream body and downloadToFile set it to the MD5 hash of the file.
     */
    @Metadata(label = "producer",
              description = "The MD5 hash of the content. For appendToFile, the service checks the appended content against it"
                            + " and the request fails if they differ. For getFile with an OutputStream body and downloadToFile, any"
                            + " value makes the service return the MD5 hash of the range read, which must then be at most 4 MiB."
                            + " The consumer with fileDir, getFile with an OutputStream body and downloadToFile set it to the MD5"
                            + " hash of the file.",
              javaType = "byte[]")
    public static final String CONTENT_MD5 = HEADER_PREFIX + "ContentMD5";
    /**
     * The range of bytes to read, as a com.azure.storage.file.datalake.models.FileRange, for getFile and
     * downloadToFile. It replaces the fileOffset and dataCount options. If none of them is set, the whole file is read.
     */
    @Metadata(label = "producer",
              description = "The range of bytes to read, as a com.azure.storage.file.datalake.models.FileRange, for getFile and"
                            + " downloadToFile. It replaces the fileOffset and dataCount options. If none of them is set, the whole"
                            + " file is read.",
              javaType = "com.azure.storage.file.datalake.models.FileRange")
    public static final String FILE_RANGE = HEADER_PREFIX + "FileRange";
    /**
     * The options, such as the block size and the maximum concurrency, with which downloadToFile, upload and
     * uploadFromFile transfer the data in parallel, as a com.azure.storage.common.ParallelTransferOptions.
     */
    @Metadata(label = "producer",
              description = "The options, such as the block size and the maximum concurrency, with which downloadToFile, upload"
                            + " and uploadFromFile transfer the data in parallel, as a"
                            + " com.azure.storage.common.ParallelTransferOptions.",
              javaType = "com.azure.storage.common.ParallelTransferOptions")
    public static final String PARALLEL_TRANSFER_OPTIONS = HEADER_PREFIX + "ParallelTransferOptions";
    /**
     * The java.nio.file.OpenOption set that opens or creates the local file that downloadToFile writes into. It
     * replaces the openOptions option.
     */
    @Metadata(label = "producer",
              description = "The java.nio.file.OpenOption set that opens or creates the local file that downloadToFile writes"
                            + " into. It replaces the openOptions option.",
              javaType = "Set<java.nio.file.OpenOption>")
    public static final String OPEN_OPTIONS = HEADER_PREFIX + "OpenOptions";
    /**
     * Datetime when the access tier of the blob last changed.
     */
    @Metadata(label = "consumer", description = "Datetime when the access tier of the blob last changed.",
              javaType = "java.time.OffsetDateTime")
    public static final String ACCESS_TIER_CHANGE_TIME = HEADER_PREFIX + "AccessTierChangeTime";
    /**
     * Archive status of file.
     */
    @Metadata(label = "consumer", description = "Archive status of file.",
              javaType = "com.azure.storage.file.datalake.models.ArchiveStatus")
    public static final String ARCHIVE_STATUS = HEADER_PREFIX + "ArchiveStatus";
    /**
     * The name of the file system the file was consumed from. It is not the CamelAzureStorageDataLakeFileSystemName
     * header, which overrides the file system of a producer.
     */
    @Metadata(label = "consumer",
              description = "The name of the file system the file was consumed from. It is not the"
                            + " CamelAzureStorageDataLakeFileSystemName header, which overrides the file system of a producer.",
              javaType = "String")
    public static final String CONSUMED_FILE_SYSTEM_NAME = HEADER_PREFIX + "ConsumedFileSystemName";
    /**
     * Cache control specified for the file.
     */
    @Metadata(label = "consumer", description = "Cache control specified for the file.", javaType = "String")
    public static final String CACHE_CONTROL = HEADER_PREFIX + "CacheControl";
    /**
     * Content disposition specified for the file.
     */
    @Metadata(label = "consumer", description = "Content disposition specified for the file.", javaType = "String")
    public static final String CONTENT_DISPOSITION = HEADER_PREFIX + "ContentDisposition";
    /**
     * Content encoding specified for the file.
     */
    @Metadata(label = "consumer", description = "Content encoding specified for the file.", javaType = "String")
    public static final String CONTENT_ENCODING = HEADER_PREFIX + "ContentEncoding";
    /**
     * Content language specified for the file.
     */
    @Metadata(label = "consumer", description = "Content language specified for the file.", javaType = "String")
    public static final String CONTENT_LANGUAGE = HEADER_PREFIX + "ContentLanguage";
    /**
     * Content type specified for the file.
     */
    @Metadata(label = "consumer", description = "Content type specified for the file.", javaType = "String")
    public static final String CONTENT_TYPE = HEADER_PREFIX + "ContentType";
    /**
     * Conclusion time of the last attempted Copy Blob operation where this file was the destination file.
     */
    @Metadata(label = "consumer",
              description = "Conclusion time of the last attempted Copy Blob operation where this file was the destination file.",
              javaType = "java.time.OffsetDateTime")
    public static final String COPY_COMPLETION_TIME = HEADER_PREFIX + "CopyCompletionTime";
    /**
     * String identifier for this copy operation.
     */
    @Metadata(label = "consumer", description = "String identifier for this copy operation.", javaType = "String")
    public static final String COPY_ID = HEADER_PREFIX + "CopyId";
    /**
     * Contains the number of bytes copied and the total bytes in the source in the last attempted Copy Blob operation
     * where this file was the destination file.
     */
    @Metadata(label = "consumer",
              description = "Contains the number of bytes copied and the total bytes in the source in the last attempted Copy Blob operation where this file was the destination file.",
              javaType = "String")
    public static final String COPY_PROGRESS = HEADER_PREFIX + "CopyProgress";
    /**
     * URL up to 2 KB in length that specifies the source file or file used in the last attempted Copy Blob operation
     * where this file was the destination file.
     */
    @Metadata(label = "consumer",
              description = "URL up to 2 KB in length that specifies the source file or file used in the last attempted Copy Blob operation where this file was the destination file.",
              javaType = "String")
    public static final String COPY_SOURCE = HEADER_PREFIX + "CopySource";
    /**
     * Status of the last copy operation performed on the file.
     */
    @Metadata(label = "consumer", description = "Status of the last copy operation performed on the file.",
              javaType = "com.azure.storage.file.datalake.models.CopyStatusType")
    public static final String COPY_STATUS = HEADER_PREFIX + "CopyStatus";
    /**
     * The description of the copy's status
     */
    @Metadata(label = "consumer", description = "The description of the copy's status", javaType = "String")
    public static final String COPY_STATUS_DESCRIPTION = HEADER_PREFIX + "CopyStatusDescription";
    /**
     * Creation time of the file.
     */
    @Metadata(label = "consumer", description = "Creation time of the file.", javaType = "java.time.OffsetDateTime")
    public static final String CREATION_TIME = HEADER_PREFIX + "CreationTime";
    /**
     * The SHA-256 hash of the encryption key used to encrypt the file.
     */
    @Metadata(label = "consumer", description = "The SHA-256 hash of the encryption key used to encrypt the file.",
              javaType = "String")
    public static final String ENCRYPTION_KEY_SHA_256 = HEADER_PREFIX + "EncryptionKeySha256";
    /**
     * The ETag of the file.
     */
    @Metadata(label = "consumer", description = "The ETag of the file.", javaType = "String")
    public static final String E_TAG = HEADER_PREFIX + "ETag";
    /**
     * The size of the file in bytes.
     */
    @Metadata(label = "consumer", description = "The size of the file in bytes.", javaType = "Long")
    public static final String FILE_SIZE = HEADER_PREFIX + "FileSize";
    /**
     * Datetime when the file was last modified.
     */
    @Metadata(label = "consumer", description = "Datetime when the file was last modified.",
              javaType = "java.time.OffsetDateTime")
    public static final String LAST_MODIFIED = HEADER_PREFIX + "LastModified";
    /**
     * The time the file was last modified, in milliseconds since the epoch, with second precision (the last three
     * digits are always 0). Set together with CamelAzureStorageDataLakeLastModified.
     */
    @Metadata(label = "consumer",
              description = "The time the file was last modified, in milliseconds since the epoch, with second precision (the"
                            + " last three digits are always 0). Set together with CamelAzureStorageDataLakeLastModified.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * Type of lease on the file.
     */
    @Metadata(label = "consumer", description = "Type of lease on the file.",
              javaType = "com.azure.storage.file.datalake.models.LeaseDurationType")
    public static final String LEASE_DURATION = HEADER_PREFIX + "LeaseDuration";
    /**
     * State of the lease on the file.
     */
    @Metadata(label = "consumer", description = "State of the lease on the file.",
              javaType = "com.azure.storage.file.datalake.models.LeaseStateType")
    public static final String LEASE_STATE = HEADER_PREFIX + "LeaseState";
    /**
     * Status of the lease on the file.
     */
    @Metadata(label = "consumer", description = "Status of the lease on the file.",
              javaType = "com.azure.storage.file.datalake.models.LeaseStatusType")
    public static final String LEASE_STATUS = HEADER_PREFIX + "LeaseStatus";
    /**
     * Flag indicating if the file was incrementally copied.
     */
    @Metadata(label = "producer", description = "Flag indicating if the file was incrementally copied.",
              javaType = "Boolean")
    public static final String INCREMENTAL_COPY = HEADER_PREFIX + "IncrementalCopy";
    /**
     * Flag indicating if the file's content is encrypted on the server.
     */
    @Metadata(label = "consumer", description = "Flag indicating if the file's content is encrypted on the server.",
              javaType = "Boolean")
    public static final String SERVER_ENCRYPTED = HEADER_PREFIX + "ServerEncrypted";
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
     * The link that downloadLink generates: the URL of the file with a service SAS that grants read access to it.
     */
    @Metadata(label = "consumer",
              description = "The link that downloadLink generates: the URL of the file with a service SAS that grants read access"
                            + " to it.",
              javaType = "String")
    public static final String DOWNLOAD_LINK = HEADER_PREFIX + "DownloadLink";
    /**
     * The position in bytes at which appendToFile appends the data. It replaces the fileOffset option for appendToFile
     * only: it does not change the range that getFile and downloadToFile read.
     */
    @Metadata(label = "producer",
              description = "The position in bytes at which appendToFile appends the data. It replaces the fileOffset option for"
                            + " appendToFile only: it does not change the range that getFile and downloadToFile read.",
              javaType = "Long")
    public static final String FILE_OFFSET = HEADER_PREFIX + "FileOffset";
    /**
     * The lease ID that the file, directory or file system must have for the request to succeed. Used for appendToFile
     * and as the lease ID of the request conditions for getFile, downloadToFile, deleteFile, flushToFile, upload,
     * uploadFromFile, createFile, deleteDirectory and deleteFileSystem, unless
     * CamelAzureStorageDataLakeRequestCondition already sets a lease ID.
     */
    @Metadata(label = "producer",
              description = "The lease ID that the file, directory or file system must have for the request to succeed. Used"
                            + " for appendToFile and as the lease ID of the request conditions for getFile, downloadToFile,"
                            + " deleteFile, flushToFile, upload, uploadFromFile, createFile, deleteDirectory and"
                            + " deleteFileSystem, unless CamelAzureStorageDataLakeRequestCondition already sets a lease ID.",
              javaType = "String")
    public static final String LEASE_ID = HEADER_PREFIX + "LeaseId";
    /**
     * The HTTP properties of the file, such as its content type, content encoding and cache control, as a
     * com.azure.storage.file.datalake.models.PathHttpHeaders, which createFile, upload, uploadFromFile and flushToFile
     * set on the file.
     */
    @Metadata(label = "producer",
              description = "The HTTP properties of the file, such as its content type, content encoding and cache control, as a"
                            + " com.azure.storage.file.datalake.models.PathHttpHeaders, which createFile, upload, uploadFromFile"
                            + " and flushToFile set on the file.",
              javaType = "com.azure.storage.file.datalake.models.PathHttpHeaders")
    public static final String PATH_HTTP_HEADERS = HEADER_PREFIX + "PathHttpHeaders";
    /**
     * Whether flushToFile keeps the appended data beyond the position that it does not commit. It replaces the
     * retainUncommitedData option.
     */
    @Metadata(label = "producer",
              description = "Whether flushToFile keeps the appended data beyond the position that it does not commit. It replaces"
                            + " the retainUncommitedData option.",
              javaType = "Boolean")
    public static final String RETAIN_UNCOMMITED_DATA = HEADER_PREFIX + "RetainCommitedData";
    /**
     * Whether the file changed event that flushToFile raises tells that the file is complete (true) or that it was
     * modified (false). It replaces the close option.
     */
    @Metadata(label = "producer",
              description = "Whether the file changed event that flushToFile raises tells that the file is complete (true) or"
                            + " that it was modified (false). It replaces the close option.",
              javaType = "Boolean")
    public static final String CLOSE = HEADER_PREFIX + "Close";
    /**
     * The length in bytes of the file once flushToFile has committed the appended data, including the data committed
     * before. It replaces the position option.
     */
    @Metadata(label = "producer",
              description = "The length in bytes of the file once flushToFile has committed the appended data, including the data"
                            + " committed before. It replaces the position option.",
              javaType = "Long")
    public static final String POSITION = HEADER_PREFIX + "Position";
    /**
     * The query expression of openQueryInputStream. It replaces the expression option.
     */
    @Metadata(label = "producer",
              description = "The query expression of openQueryInputStream. It replaces the expression option.",
              javaType = "String")
    public static final String EXPRESSION = HEADER_PREFIX + "Expression";
    /**
     * The format of the file that openQueryInputStream queries, such as a FileQueryDelimitedSerialization (CSV) or a
     * FileQueryJsonSerialization. Not used when the CamelAzureStorageDataLakeQueryOptions header is set.
     */
    @Metadata(label = "producer",
              description = "The format of the file that openQueryInputStream queries, such as a FileQueryDelimitedSerialization"
                            + " (CSV) or a FileQueryJsonSerialization. Not used when the CamelAzureStorageDataLakeQueryOptions"
                            + " header is set.",
              javaType = "com.azure.storage.file.datalake.models.FileQuerySerialization")
    public static final String INPUT_SERIALIZATION = HEADER_PREFIX + "InputSerialization";
    /**
     * The format of the result of openQueryInputStream, such as a FileQueryDelimitedSerialization (CSV) or a
     * FileQueryJsonSerialization. Not used when the CamelAzureStorageDataLakeQueryOptions header is set.
     */
    @Metadata(label = "producer",
              description = "The format of the result of openQueryInputStream, such as a FileQueryDelimitedSerialization (CSV) or"
                            + " a FileQueryJsonSerialization. Not used when the CamelAzureStorageDataLakeQueryOptions header is"
                            + " set.",
              javaType = "com.azure.storage.file.datalake.models.FileQuerySerialization")
    public static final String OUTPUT_SERIALIZATION = HEADER_PREFIX + "OutputSerialization";
    /**
     * A java.util.function.Consumer that receives the errors that the service reports while it runs the query of
     * openQueryInputStream. Not used when the CamelAzureStorageDataLakeQueryOptions header is set.
     */
    @Metadata(label = "producer",
              description = "A java.util.function.Consumer that receives the errors that the service reports while it runs the"
                            + " query of openQueryInputStream. Not used when the CamelAzureStorageDataLakeQueryOptions header is"
                            + " set.",
              javaType = "java.util.function.Consumer<com.azure.storage.file.datalake.models.FileQueryError>")
    public static final String ERROR_CONSUMER = HEADER_PREFIX + "ErrorConsumer";
    /**
     * A java.util.function.Consumer that receives the progress of the query of openQueryInputStream, as the number of
     * bytes scanned. Not used when the CamelAzureStorageDataLakeQueryOptions header is set.
     */
    @Metadata(label = "producer",
              description = "A java.util.function.Consumer that receives the progress of the query of openQueryInputStream, as"
                            + " the number of bytes scanned. Not used when the CamelAzureStorageDataLakeQueryOptions header is set.",
              javaType = "java.util.function.Consumer<com.azure.storage.file.datalake.models.FileQueryProgress>")
    public static final String PROGRESS_CONSUMER = HEADER_PREFIX + "ProgressConsumer";
    /**
     * All the options of openQueryInputStream, as a com.azure.storage.file.datalake.options.FileQueryOptions. When it
     * is set, the expression option and the other query headers are not used.
     */
    @Metadata(label = "producer", description = "All the options of openQueryInputStream, as a"
                                                + " com.azure.storage.file.datalake.options.FileQueryOptions. When it is set, the expression option and"
                                                + " the other query headers are not used.",
              javaType = "com.azure.storage.file.datalake.options.FileQueryOptions")
    public static final String QUERY_OPTIONS = HEADER_PREFIX + "QueryOptions";
    /**
     * The POSIX access permissions of the file that createFile and upload create, in symbolic (rwxr-x---) or 4-digit
     * octal (0750) notation. It replaces the permission option.
     */
    @Metadata(label = "producer",
              description = "The POSIX access permissions of the file that createFile and upload create, in symbolic (rwxr-x---)"
                            + " or 4-digit octal (0750) notation. It replaces the permission option.",
              javaType = "String")
    public static final String PERMISSION = HEADER_PREFIX + "Permission";
    /**
     * The umask, in 4-digit octal notation, that restricts the permissions of the file that createFile and upload
     * create. It replaces the umask option.
     */
    @Metadata(label = "producer",
              description = "The umask, in 4-digit octal notation, that restricts the permissions of the file that createFile and"
                            + " upload create. It replaces the umask option.",
              javaType = "String")
    public static final String UMASK = HEADER_PREFIX + "Umask";
    /**
     * The com.azure.storage.file.datalake.DataLakeFileClient that the operations on a file use instead of the fileName
     * and fileSystemName options and headers.
     */
    @Metadata(label = "producer",
              description = "The com.azure.storage.file.datalake.DataLakeFileClient that the operations on a file use instead of"
                            + " the fileName and fileSystemName options and headers.",
              javaType = "com.azure.storage.file.datalake.DataLakeFileClient")
    public static final String FILE_CLIENT = HEADER_PREFIX + "FileClient";
    /**
     * Whether appendToFile also flushes the file, which commits the appended data. If not set, false: the data must
     * then be committed with flushToFile.
     */
    @Metadata(label = "producer",
              description = "Whether appendToFile also flushes the file, which commits the appended data. If not set, false: the"
                            + " data must then be committed with flushToFile.",
              javaType = "Boolean")
    public static final String FLUSH = HEADER_PREFIX + "Flush";

    private DataLakeConstants() {
    }
}
