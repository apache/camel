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

import java.time.Duration;
import java.time.OffsetDateTime;

import com.azure.core.util.Context;
import com.azure.storage.blob.BlobServiceClient;
import com.azure.storage.blob.models.BlockListType;
import com.azure.storage.common.StorageSharedKeyCredential;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class BlobConfiguration implements Cloneable {

    @UriPath(description = "The name of the Azure Storage account, which gives the address"
                           + " https://accountName.blob.core.windows.net of its Blob Storage service. If the credentials"
                           + " option is set, the account name of those credentials gives the address instead. Not used"
                           + " when serviceClient is set.")
    private String accountName;
    @UriPath(description = "The name of the blob container. Required for the consumer and for each producer operation"
                           + " on a container or a blob. The CamelAzureStorageBlobBlobContainerName header replaces this"
                           + " option for the producer.")
    private String containerName;
    @UriParam(description = "To use a com.azure.storage.common.StorageSharedKeyCredential, which holds the account name"
                            + " and an account key of the storage account, when credentialType is SHARED_KEY_CREDENTIAL"
                            + " or SHARED_ACCOUNT_KEY. When it is set, its account name gives the address of the service,"
                            + " and the accountName and accessKey options are not used to authenticate. Not used when"
                            + " serviceClient is set.")
    @Metadata(autowired = true)
    private StorageSharedKeyCredential credentials;
    @UriParam(label = "security", security = "secret",
              description = "The shared access signature (SAS) token that authenticates the client when credentialType is"
                            + " AZURE_SAS. If credentialType is not set, AZURE_SAS is inferred when this option is non-empty."
                            + " Not used when serviceClient is set.")
    private String sasToken;
    @UriParam(description = "To use a custom com.azure.storage.blob.BlobServiceClient for the requests to the Blob Storage"
                            + " service. When this option is set or autowired, the client brings the address and the"
                            + " authentication, and the accountName, credentialType, accessKey, credentials, sasToken,"
                            + " azureClientId, azureClientSecret and azureTenantId options are not used to connect.")
    @Metadata(autowired = true)
    private BlobServiceClient serviceClient;
    @UriParam(label = "security", security = "secret",
              description = "The account key of the storage account, which authenticates the client together with"
                            + " accountName when credentialType is SHARED_ACCOUNT_KEY, for which it is required. If"
                            + " credentialType is not set, SHARED_ACCOUNT_KEY is inferred when this option is non-empty."
                            + " Not used when the credentials option or the serviceClient option is set.")
    private String accessKey;
    @UriParam(label = "producer", defaultValue = "listBlobContainers",
              description = "The operation that the producer performs. The CamelAzureStorageBlobOperation header replaces"
                            + " this option. If neither is set, the producer performs listBlobContainers.")
    private BlobOperationsDefinition operation = BlobOperationsDefinition.listBlobContainers;
    @UriParam(label = "common",
              description = "The name of the blob. With it, the consumer reads only this blob, in each poll, and without it"
                            + " the consumer reads all the blobs of the container. The producer requires it for each"
                            + " operation on a blob, and the CamelAzureStorageBlobBlobName header replaces it. For copyBlob"
                            + " it is the name of both the source blob and the blob that the copy creates.")
    private String blobName;
    @UriParam(label = "common",
              description = "The ID of the blob snapshot to read instead of the blob itself, for the consumer and for"
                            + " getBlob, downloadBlobToFile and downloadLink. The CamelAzureStorageBlobSnapshotId header"
                            + " replaces this option for the producer.")
    private String snapshotId;
    @UriParam(label = "common",
              description = "The ID of the blob version to read instead of the current version, for the consumer and for"
                            + " getBlob, downloadBlobToFile and downloadLink. The storage account must have blob versioning"
                            + " enabled. The CamelAzureStorageBlobVersionId header replaces this option for the producer.")
    private String versionId;
    @UriParam(label = "common", enums = "blockblob,appendblob,pageblob", defaultValue = "blockblob",
              description = "The type of blob, which only changes the range that getBlob, downloadBlobToFile and"
                            + " getPageBlobRanges read: with pageblob, the CamelAzureStorageBlobPageBlobRange header, if"
                            + " set, gives the range instead of blobOffset and dataCount. The operation decides which type"
                            + " of blob it creates or writes.")
    private BlobType blobType = BlobType.blockblob;
    @UriParam(label = "common",
              description = "The directory to download blobs into. When it is set, the consumer downloads each blob into a"
                            + " file of this directory, named after the blob, and the body is that java.io.File instead of"
                            + " a stream. downloadBlobToFile requires it, and the CamelAzureStorageBlobFileDir header"
                            + " replaces it. A file that already exists is replaced.")
    private String fileDir;
    @UriParam(label = "common", defaultValue = "0",
              description = "The position in bytes of the first byte to read from the blob, for the consumer and for"
                            + " getBlob, downloadBlobToFile and getPageBlobRanges. Must be 0 or more.")
    private long blobOffset;
    @UriParam(label = "common",
              description = "The number of bytes to read from the blob, from blobOffset, for the consumer and for getBlob,"
                            + " downloadBlobToFile and getPageBlobRanges. If not set, the range goes to the end of the"
                            + " blob. Must be 0 or more.")
    private Long dataCount;
    @UriParam(label = "common",
              description = "The time, for example PT30S or 30s, within which each request to the Blob Storage service"
                            + " must complete, or it fails with an exception. If not set, only the timeouts of the HTTP"
                            + " client apply. It does not apply to reading the blob as a stream (getBlob without an"
                            + " OutputStream body, and the consumer without fileDir), to copyBlob and to getChangeFeed, nor"
                            + " to the delete of deleteAfterRead. For moveAfterRead it is how long the consumer"
                            + " waits for the copy, 5 minutes if not set. The CamelAzureStorageBlobTimeout header replaces"
                            + " this option for the producer.")
    private Duration timeout;
    @UriParam(label = "common",
              description = "List only the blobs whose names start with this prefix: the consumer, listBlobs and"
                            + " listBlobVersions. Not used when regex is set. With removePrefixOnMove, it is also the"
                            + " prefix that moveAfterRead removes. The CamelAzureStorageBlobPrefix header replaces this"
                            + " option for the producer.")
    private String prefix;
    @UriParam(label = "common",
              description = "The number of blobs per page, at most 5000, that the service returns when the consumer,"
                            + " listBlobs, listBlobVersions or findBlobsByTags list blobs. The producer still returns the"
                            + " blobs of all pages. If not set, the service returns up to 5000 per page, and the consumer"
                            + " asks for maxMessagesPerPoll blobs per page when maxMessagesPerPoll is set and regex is not."
                            + " The CamelAzureStorageBlobMaxResultsPerPage header replaces this option for the producer.")
    private Integer maxResultsPerPage;
    @UriParam(label = "consumer", defaultValue = "0",
              description = "Maximum number of blobs to retrieve during one consumer polling cycle. A value of 0 or less"
                            + " means unlimited.")
    private int maxMessagesPerPoll;
    @UriParam(label = "common", defaultValue = "0",
              description = "How many more times the Azure SDK requests the rest of the blob, from where it stopped, when"
                            + " reading the content of a download fails: for getBlob with an OutputStream body,"
                            + " downloadBlobToFile and the consumer with fileDir. The default 0 turns these retries off,"
                            + " rather than the 5 retries of the SDK. Must be 0 or more.")
    private int maxRetryRequests;
    @UriParam(defaultValue = "true",
              description = "Whether the consumer and getBlob close the stream of the blob content: the InputStream body"
                            + " when the exchange completes, or the OutputStream body that getBlob writes into once the"
                            + " download is done. If false, the route must close it.")
    private boolean closeStreamAfterRead = true;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether uploadBlockBlob, uploadBlockBlobChunked, commitAppendBlob and uploadPageBlob close the"
                            + " input stream of the message body after the upload. A stream that they open themselves, such"
                            + " as for a file body, is always closed.")
    private boolean closeStreamAfterWrite = true;
    @UriParam(label = "producer",
              description = "How long, in milliseconds, the link that downloadLink generates stays valid. It is rounded"
                            + " down to whole seconds. If not set, the link is valid for 1 hour. The"
                            + " CamelAzureStorageBlobDownloadLinkExpiration header replaces this option.")
    private Long downloadLinkExpiration;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether stageBlockBlobList only stages the blocks, to be committed later with"
                            + " commitBlobBlockList. If false, stageBlockBlobList commits the staged blocks right away, so"
                            + " the blob then consists of these blocks only. The"
                            + " CamelAzureStorageBlobCommitBlobBlockListLater header replaces this option.")
    private boolean commitBlockListLater = true;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether commitAppendBlob first creates the append blob if it does not exist. The"
                            + " CamelAzureStorageBlobCreateAppendBlob header replaces this option.")
    private boolean createAppendBlob = true;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether uploadPageBlob first creates the page blob if it does not exist, as createPageBlob"
                            + " does. The CamelAzureStorageBlobCreatePageBlob header replaces this option.")
    private boolean createPageBlob = true;
    @UriParam(label = "producer", defaultValue = "0",
              description = "The sequence number of the page blob that createPageBlob creates, a value of 0 or more"
                            + " that the application can use to track requests. The service uses 0 if not set. The"
                            + " CamelAzureStorageBlobSequenceNumber header replaces this option.")
    private Long blobSequenceNumber;
    @UriParam(label = "producer", defaultValue = "512",
              description = "The size in bytes of the page blob that createPageBlob creates, or that resizePageBlob sets: a"
                            + " multiple of 512, up to 8 TiB. When the CamelAzureStorageBlobPageBlobRange header is set,"
                            + " the end of that range plus 1 is the size instead. The CamelAzureStorageBlobPageBlobSize header"
                            + " replaces this option.")
    private Long pageBlobSize = BlobConstants.PAGE_BLOB_DEFAULT_SIZE;
    @UriParam(label = "producer", defaultValue = "committed",
              description = "Which blocks of the block blob getBlobBlockList returns: COMMITTED, UNCOMMITTED or ALL. The"
                            + " CamelAzureStorageBlobBlockListType header replaces this option.")
    private BlockListType blockListType = BlockListType.COMMITTED;
    @UriParam(label = "producer",
              description = "The time from which getChangeFeed returns the events of the change feed. The change feed is"
                            + " stored by the hour, so events of the previous hour can also be returned, and events of this"
                            + " hour can be missing: round the start time down to the hour to get all of them. If neither"
                            + " this option nor changeFeedEndTime is set, getChangeFeed returns all events. The"
                            + " CamelAzureStorageBlobChangeFeedStartTime header replaces this option.")
    private OffsetDateTime changeFeedStartTime;
    @UriParam(label = "producer",
              description = "The time until which getChangeFeed returns the events of the change feed. The change feed is"
                            + " stored by the hour, so events of the next hour can also be returned, and events of this"
                            + " hour can be missing: round the end time up to the hour to get all of them. The"
                            + " CamelAzureStorageBlobChangeFeedEndTime header replaces this option.")
    private OffsetDateTime changeFeedEndTime;
    @UriParam(label = "producer",
              description = "A com.azure.core.util.Context that getChangeFeed passes through the HTTP pipeline of the Azure"
                            + " SDK. Only used when changeFeedStartTime or changeFeedEndTime is set. The"
                            + " CamelAzureStorageBlobContext header replaces this option.")
    private Context changeFeedContext;
    @UriParam(label = "producer",
              description = "The size in bytes of each block that uploadBlockBlobChunked stages, from 1 byte to 4000 MiB,"
                            + " when the data is larger than maxSingleUploadSize. If not set, the Azure SDK uses 4 MiB, or 8"
                            + " MiB for a file larger than 100 MiB. Not used when the"
                            + " CamelAzureStorageBlobParallelTransferOptions header is set. The"
                            + " CamelAzureStorageBlobBlockSize header replaces this option.")
    private Long blockSize;
    @UriParam(label = "producer",
              description = "The maximum number of requests that uploadBlockBlobChunked sends in parallel, 1 or more. If"
                            + " not set, the Azure SDK uses 8. Not used when the CamelAzureStorageBlobParallelTransferOptions"
                            + " header is set. The CamelAzureStorageBlobMaxConcurrency header replaces this option.")
    private Integer maxConcurrency;
    @UriParam(label = "producer",
              description = "The size in bytes, from 1 byte to 5000 MiB, up to which uploadBlockBlobChunked uploads the"
                            + " data in a single request. Larger data is uploaded in blocks of blockSize. If not set, the"
                            + " Azure SDK uses 256 MiB. Not used when the CamelAzureStorageBlobParallelTransferOptions"
                            + " header is set. The CamelAzureStorageBlobMaxSingleUploadSize header replaces this option.")
    private Long maxSingleUploadSize;
    @UriParam(label = "common",
              description = "List only the blobs whose whole names match this Java regular expression: the consumer,"
                            + " listBlobs and listBlobVersions. The blobs are listed and then filtered on the client. When"
                            + " it is set, the prefix option is not used. The CamelAzureStorageBlobRegex header replaces"
                            + " this option for the producer.")
    private String regex;
    @UriParam(label = "security", security = "secret",
              description = "The account key of the storage account of the source blob of copyBlob, which signs a"
                            + " short-lived read-only SAS for the source blob.")
    private String sourceBlobAccessKey;
    @UriParam(label = "common", enums = "SHARED_ACCOUNT_KEY,SHARED_KEY_CREDENTIAL,AZURE_IDENTITY,AZURE_SAS",
              defaultValue = "AZURE_IDENTITY",
              description = "How the client authenticates when serviceClient is not set. SHARED_ACCOUNT_KEY uses"
                            + " accountName and accessKey, or the credentials option if it is set. SHARED_KEY_CREDENTIAL"
                            + " uses the credentials option. AZURE_SAS uses sasToken. AZURE_IDENTITY uses azureClientId,"
                            + " azureClientSecret and azureTenantId when all three are set, and otherwise the"
                            + " DefaultAzureCredential of azure-identity, which takes the identity from environment"
                            + " variables, a managed identity or a developer tool login. If credentialType is not set,"
                            + " AZURE_IDENTITY is inferred when all three client identity options are set; otherwise"
                            + " SHARED_KEY_CREDENTIAL is inferred when credentials is set, otherwise SHARED_ACCOUNT_KEY"
                            + " when accessKey is not empty, otherwise AZURE_SAS when sasToken is not empty, and otherwise"
                            + " AZURE_IDENTITY. If both accessKey and sasToken are set, accessKey takes precedence."
                            + " The endpoint fails to start with any other credentialType value.")
    private CredentialType credentialType;
    @UriParam(label = "common",
              description = "Whether the producer acquires a lease on the blob before uploadBlockBlob,"
                            + " uploadBlockBlobChunked, commitAppendBlob, createPageBlob, uploadPageBlob, resizePageBlob and"
                            + " clearPageBlob, and releases it afterwards, so that no other client writes the blob in the"
                            + " meantime. No lease is acquired when the CamelAzureStorageBlobRequestCondition header holds"
                            + " a lease ID. A blob that does not exist yet is written without a lease. The"
                            + " CamelAzureStorageBlobLeaseBlob header replaces this option.")
    private boolean leaseBlob;
    @UriParam(label = "common", defaultValue = "60",
              description = "The duration in seconds of the lease that leaseBlob acquires: from 15 to 60, or -1 for a lease"
                            + " that does not expire. The CamelAzureStorageBlobLeaseDurationInSeconds header replaces this"
                            + " option.")
    private Integer leaseDurationInSeconds = 60;
    @UriParam(label = "security", security = "secret",
              description = "The client ID of the Microsoft Entra application that authenticates the client when"
                            + " credentialType is AZURE_IDENTITY, together with azureClientSecret and azureTenantId: set all"
                            + " three, or none to use the DefaultAzureCredential.")
    private String azureClientId;
    @UriParam(label = "security", security = "secret",
              description = "The client secret of the Microsoft Entra application that authenticates the client when"
                            + " credentialType is AZURE_IDENTITY, together with azureClientId and azureTenantId: set all"
                            + " three, or none to use the DefaultAzureCredential.")
    private String azureClientSecret;
    @UriParam(label = "security",
              description = "The ID of the Microsoft Entra tenant of the application that authenticates the client when"
                            + " credentialType is AZURE_IDENTITY, together with azureClientId and azureClientSecret: set"
                            + " all three, or none to use the DefaultAzureCredential.")
    private String azureTenantId;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Delete each blob from the container once its exchange is complete. If the exchange fails, the"
                            + " blob is not deleted. If false and moveAfterRead is false, the consumer reads the same"
                            + " blobs again in each poll, so use the Idempotent Consumer EIP to filter out duplicates, for"
                            + " example on the CamelAzureStorageBlobBlobName header.")
    private boolean deleteAfterRead;
    @UriParam(label = "consumer",
              description = "Move each blob to destinationContainer, in the same storage account, once its exchange is"
                            + " complete: the blob is copied and then deleted from the container, also when deleteAfterRead"
                            + " is false. If the exchange or the copy fails, the blob stays where it is and is read again.")
    private boolean moveAfterRead;
    @UriParam(label = "consumer",
              description = "The container that moveAfterRead moves the blobs to. Required when moveAfterRead is true.")
    private String destinationContainer;
    @UriParam(label = "consumer",
              description = "The text that moveAfterRead puts before the name of the blob, to name the moved blob.")
    private String destinationBlobPrefix;
    @UriParam(label = "consumer",
              description = "The text that moveAfterRead appends to the name of the blob, to name the moved blob.")
    private String destinationBlobSuffix;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Remove the contents of the prefix configuration string from the new blob name before moving."
                            + " For example, if prefix is set to 'notify/' and the destinationBlobPrefix is set to"
                            + " 'archive/', a blob with a name of 'notify/example.txt' will be moved to"
                            + " 'archive/example.txt', rather than the default behavior where the new name is"
                            + " 'archive/notify/example.txt'. Only applicable when moveAfterRead is true.")
    private boolean removePrefixOnMove;

    public String getAccountName() {
        return accountName;
    }

    /**
     * The name of the Azure Storage account, which gives the address https://accountName.blob.core.windows.net of its
     * Blob Storage service. If the credentials option is set, the account name of those credentials gives the address
     * instead. Not used when serviceClient is set.
     */
    public void setAccountName(String accountName) {
        this.accountName = accountName;
    }

    public String getContainerName() {
        return containerName;
    }

    /**
     * The name of the blob container. Required for the consumer and for each producer operation on a container or a
     * blob. The CamelAzureStorageBlobBlobContainerName header replaces this option for the producer.
     */
    public void setContainerName(String containerName) {
        this.containerName = containerName;
    }

    public StorageSharedKeyCredential getCredentials() {
        return credentials;
    }

    /**
     * To use a com.azure.storage.common.StorageSharedKeyCredential, which holds the account name and an account key of
     * the storage account, when credentialType is SHARED_KEY_CREDENTIAL or SHARED_ACCOUNT_KEY. When it is set, its
     * account name gives the address of the service, and the accountName and accessKey options are not used to
     * authenticate. Not used when serviceClient is set.
     */
    public void setCredentials(StorageSharedKeyCredential credentials) {
        this.credentials = credentials;
    }

    public BlobServiceClient getServiceClient() {
        return serviceClient;
    }

    /**
     * To use a custom com.azure.storage.blob.BlobServiceClient for the requests to the Blob Storage service. When this
     * option is set or autowired, the client brings the address and the authentication, and the accountName,
     * credentialType, accessKey, credentials, sasToken, azureClientId, azureClientSecret and azureTenantId options are
     * not used to connect.
     */
    public void setServiceClient(BlobServiceClient serviceClient) {
        this.serviceClient = serviceClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The account key of the storage account, which authenticates the client together with accountName when
     * credentialType is SHARED_ACCOUNT_KEY, for which it is required. If credentialType is not set, SHARED_ACCOUNT_KEY
     * is inferred when this option is non-empty. Not used when the credentials option or the serviceClient option is
     * set.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public BlobOperationsDefinition getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAzureStorageBlobOperation header replaces this option. If
     * neither is set, the producer performs listBlobContainers.
     */
    public void setOperation(BlobOperationsDefinition operation) {
        this.operation = operation;
    }

    public String getBlobName() {
        return blobName;
    }

    /**
     * The name of the blob. With it, the consumer reads only this blob, in each poll, and without it the consumer reads
     * all the blobs of the container. The producer requires it for each operation on a blob, and the
     * CamelAzureStorageBlobBlobName header replaces it. For copyBlob it is the name of both the source blob and the
     * blob that the copy creates.
     */
    public void setBlobName(String blobName) {
        this.blobName = blobName;
    }

    public String getSnapshotId() {
        return snapshotId;
    }

    /**
     * The ID of the blob snapshot to read instead of the blob itself, for the consumer and for getBlob,
     * downloadBlobToFile and downloadLink. The CamelAzureStorageBlobSnapshotId header replaces this option for the
     * producer.
     */
    public void setSnapshotId(String snapshotId) {
        this.snapshotId = snapshotId;
    }

    public String getVersionId() {
        return versionId;
    }

    /**
     * The ID of the blob version to read instead of the current version, for the consumer and for getBlob,
     * downloadBlobToFile and downloadLink. The storage account must have blob versioning enabled. The
     * CamelAzureStorageBlobVersionId header replaces this option for the producer.
     */
    public void setVersionId(String versionId) {
        this.versionId = versionId;
    }

    public BlobType getBlobType() {
        return blobType;
    }

    /**
     * The type of blob, which only changes the range that getBlob, downloadBlobToFile and getPageBlobRanges read: with
     * pageblob, the CamelAzureStorageBlobPageBlobRange header, if set, gives the range instead of blobOffset and
     * dataCount. The operation decides which type of blob it creates or writes.
     */
    public void setBlobType(BlobType blobType) {
        this.blobType = blobType;
    }

    public String getFileDir() {
        return fileDir;
    }

    /**
     * The directory to download blobs into. When it is set, the consumer downloads each blob into a file of this
     * directory, named after the blob, and the body is that java.io.File instead of a stream. downloadBlobToFile
     * requires it, and the CamelAzureStorageBlobFileDir header replaces it. A file that already exists is replaced.
     */
    public void setFileDir(String fileDir) {
        this.fileDir = fileDir;
    }

    public long getBlobOffset() {
        return blobOffset;
    }

    /**
     * The position in bytes of the first byte to read from the blob, for the consumer and for getBlob,
     * downloadBlobToFile and getPageBlobRanges. Must be 0 or more.
     */
    public void setBlobOffset(long blobOffset) {
        this.blobOffset = blobOffset;
    }

    public Long getDataCount() {
        return dataCount;
    }

    /**
     * The number of bytes to read from the blob, from blobOffset, for the consumer and for getBlob, downloadBlobToFile
     * and getPageBlobRanges. If not set, the range goes to the end of the blob. Must be 0 or more.
     */
    public void setDataCount(Long dataCount) {
        this.dataCount = dataCount;
    }

    public int getMaxRetryRequests() {
        return maxRetryRequests;
    }

    /**
     * How many more times the Azure SDK requests the rest of the blob, from where it stopped, when reading the content
     * of a download fails: for getBlob with an OutputStream body, downloadBlobToFile and the consumer with fileDir. The
     * default 0 turns these retries off, rather than the 5 retries of the SDK. Must be 0 or more.
     */
    public void setMaxRetryRequests(int maxRetryRequests) {
        this.maxRetryRequests = maxRetryRequests;
    }

    public Duration getTimeout() {
        return timeout;
    }

    /**
     * The time, for example PT30S or 30s, within which each request to the Blob Storage service must complete, or it
     * fails with an exception. If not set, only the timeouts of the HTTP client apply. It does not apply to reading the
     * blob as a stream (getBlob without an OutputStream body, and the consumer without fileDir), to copyBlob and to
     * getChangeFeed, nor to the delete of deleteAfterRead. For moveAfterRead it is how long the consumer waits for the
     * copy, 5 minutes if not set. The CamelAzureStorageBlobTimeout header replaces this option for the producer.
     */
    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public String getPrefix() {
        return prefix;
    }

    /**
     * List only the blobs whose names start with this prefix: the consumer, listBlobs and listBlobVersions. Not used
     * when regex is set. With removePrefixOnMove, it is also the prefix that moveAfterRead removes. The
     * CamelAzureStorageBlobPrefix header replaces this option for the producer.
     */
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public Integer getMaxResultsPerPage() {
        return maxResultsPerPage;
    }

    /**
     * The number of blobs per page, at most 5000, that the service returns when the consumer, listBlobs,
     * listBlobVersions or findBlobsByTags list blobs. The producer still returns the blobs of all pages. If not set,
     * the service returns up to 5000 per page, and the consumer asks for maxMessagesPerPoll blobs per page when
     * maxMessagesPerPoll is set and regex is not. The CamelAzureStorageBlobMaxResultsPerPage header replaces this
     * option for the producer.
     */
    public void setMaxResultsPerPage(Integer maxResultsPerPage) {
        this.maxResultsPerPage = maxResultsPerPage;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * Maximum number of blobs to retrieve during one consumer polling cycle. A value of 0 or less means unlimited.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public boolean isCloseStreamAfterRead() {
        return closeStreamAfterRead;
    }

    /**
     * Whether the consumer and getBlob close the stream of the blob content: the InputStream body when the exchange
     * completes, or the OutputStream body that getBlob writes into once the download is done. If false, the route must
     * close it.
     */
    public void setCloseStreamAfterRead(boolean closeStreamAfterRead) {
        this.closeStreamAfterRead = closeStreamAfterRead;
    }

    public boolean isCloseStreamAfterWrite() {
        return closeStreamAfterWrite;
    }

    /**
     * Whether uploadBlockBlob, uploadBlockBlobChunked, commitAppendBlob and uploadPageBlob close the input stream of
     * the message body after the upload. A stream that they open themselves, such as for a file body, is always closed.
     */
    public void setCloseStreamAfterWrite(boolean closeStreamAfterWrite) {
        this.closeStreamAfterWrite = closeStreamAfterWrite;
    }

    public Long getPageBlobSize() {
        return pageBlobSize;
    }

    /**
     * The size in bytes of the page blob that createPageBlob creates, or that resizePageBlob sets: a multiple of 512,
     * up to 8 TiB. When the CamelAzureStorageBlobPageBlobRange header is set, the end of that range plus 1 is the size
     * instead. The CamelAzureStorageBlobPageBlobSize header replaces this option.
     */
    public void setPageBlobSize(Long pageBlobSize) {
        this.pageBlobSize = pageBlobSize;
    }

    public Long getDownloadLinkExpiration() {
        return downloadLinkExpiration;
    }

    /**
     * How long, in milliseconds, the link that downloadLink generates stays valid. It is rounded down to whole seconds.
     * If not set, the link is valid for 1 hour. The CamelAzureStorageBlobDownloadLinkExpiration header replaces this
     * option.
     */
    public void setDownloadLinkExpiration(Long downloadLinkExpiration) {
        this.downloadLinkExpiration = downloadLinkExpiration;
    }

    public boolean isCommitBlockListLater() {
        return commitBlockListLater;
    }

    /**
     * Whether stageBlockBlobList only stages the blocks, to be committed later with commitBlobBlockList. If false,
     * stageBlockBlobList commits the staged blocks right away, so the blob then consists of these blocks only. The
     * CamelAzureStorageBlobCommitBlobBlockListLater header replaces this option.
     */
    public void setCommitBlockListLater(boolean commitBlockListLater) {
        this.commitBlockListLater = commitBlockListLater;
    }

    public boolean isCreateAppendBlob() {
        return createAppendBlob;
    }

    /**
     * Whether commitAppendBlob first creates the append blob if it does not exist. The
     * CamelAzureStorageBlobCreateAppendBlob header replaces this option.
     */
    public void setCreateAppendBlob(boolean createAppendBlob) {
        this.createAppendBlob = createAppendBlob;
    }

    public boolean isCreatePageBlob() {
        return createPageBlob;
    }

    /**
     * Whether uploadPageBlob first creates the page blob if it does not exist, as createPageBlob does. The
     * CamelAzureStorageBlobCreatePageBlob header replaces this option.
     */
    public void setCreatePageBlob(boolean createPageBlob) {
        this.createPageBlob = createPageBlob;
    }

    public Long getBlobSequenceNumber() {
        return blobSequenceNumber;
    }

    /**
     * The sequence number of the page blob that createPageBlob creates, a value of 0 or more that the application can
     * use to track requests. The service uses 0 if not set. The CamelAzureStorageBlobSequenceNumber header replaces
     * this option.
     */
    public void setBlobSequenceNumber(Long blobSequenceNumber) {
        this.blobSequenceNumber = blobSequenceNumber;
    }

    public BlockListType getBlockListType() {
        return blockListType;
    }

    /**
     * Which blocks of the block blob getBlobBlockList returns: COMMITTED, UNCOMMITTED or ALL. The
     * CamelAzureStorageBlobBlockListType header replaces this option.
     */
    public void setBlockListType(BlockListType blockListType) {
        this.blockListType = blockListType;
    }

    public OffsetDateTime getChangeFeedStartTime() {
        return changeFeedStartTime;
    }

    /**
     * The time from which getChangeFeed returns the events of the change feed. The change feed is stored by the hour,
     * so events of the previous hour can also be returned, and events of this hour can be missing: round the start time
     * down to the hour to get all of them. If neither this option nor changeFeedEndTime is set, getChangeFeed returns
     * all events. The CamelAzureStorageBlobChangeFeedStartTime header replaces this option.
     */
    public void setChangeFeedStartTime(OffsetDateTime changeFeedStartTime) {
        this.changeFeedStartTime = changeFeedStartTime;
    }

    public OffsetDateTime getChangeFeedEndTime() {
        return changeFeedEndTime;
    }

    /**
     * The time until which getChangeFeed returns the events of the change feed. The change feed is stored by the hour,
     * so events of the next hour can also be returned, and events of this hour can be missing: round the end time up to
     * the hour to get all of them. The CamelAzureStorageBlobChangeFeedEndTime header replaces this option.
     */
    public void setChangeFeedEndTime(OffsetDateTime changeFeedEndTime) {
        this.changeFeedEndTime = changeFeedEndTime;
    }

    public Context getChangeFeedContext() {
        return changeFeedContext;
    }

    /**
     * A com.azure.core.util.Context that getChangeFeed passes through the HTTP pipeline of the Azure SDK. Only used
     * when changeFeedStartTime or changeFeedEndTime is set. The CamelAzureStorageBlobContext header replaces this
     * option.
     */
    public void setChangeFeedContext(Context changeFeedContext) {
        this.changeFeedContext = changeFeedContext;
    }

    public Long getBlockSize() {
        return blockSize;
    }

    /**
     * The size in bytes of each block that uploadBlockBlobChunked stages, from 1 byte to 4000 MiB, when the data is
     * larger than maxSingleUploadSize. If not set, the Azure SDK uses 4 MiB, or 8 MiB for a file larger than 100 MiB.
     * Not used when the CamelAzureStorageBlobParallelTransferOptions header is set. The CamelAzureStorageBlobBlockSize
     * header replaces this option.
     */
    public void setBlockSize(Long blockSize) {
        this.blockSize = blockSize;
    }

    public Integer getMaxConcurrency() {
        return maxConcurrency;
    }

    /**
     * The maximum number of requests that uploadBlockBlobChunked sends in parallel, 1 or more. If not set, the Azure
     * SDK uses 8. Not used when the CamelAzureStorageBlobParallelTransferOptions header is set. The
     * CamelAzureStorageBlobMaxConcurrency header replaces this option.
     */
    public void setMaxConcurrency(Integer maxConcurrency) {
        this.maxConcurrency = maxConcurrency;
    }

    public Long getMaxSingleUploadSize() {
        return maxSingleUploadSize;
    }

    /**
     * The size in bytes, from 1 byte to 5000 MiB, up to which uploadBlockBlobChunked uploads the data in a single
     * request. Larger data is uploaded in blocks of blockSize. If not set, the Azure SDK uses 256 MiB. Not used when
     * the CamelAzureStorageBlobParallelTransferOptions header is set. The CamelAzureStorageBlobMaxSingleUploadSize
     * header replaces this option.
     */
    public void setMaxSingleUploadSize(Long maxSingleUploadSize) {
        this.maxSingleUploadSize = maxSingleUploadSize;
    }

    public String getRegex() {
        return regex;
    }

    /**
     * List only the blobs whose whole names match this Java regular expression: the consumer, listBlobs and
     * listBlobVersions. The blobs are listed and then filtered on the client. When it is set, the prefix option is not
     * used. The CamelAzureStorageBlobRegex header replaces this option for the producer.
     */
    public void setRegex(String regex) {
        this.regex = regex;
    }

    public String getSourceBlobAccessKey() {
        return sourceBlobAccessKey;
    }

    public CredentialType getCredentialType() {
        return credentialType;
    }

    /**
     * How the client authenticates when serviceClient is not set. SHARED_ACCOUNT_KEY uses accountName and accessKey, or
     * the credentials option if it is set. SHARED_KEY_CREDENTIAL uses the credentials option. AZURE_SAS uses sasToken.
     * AZURE_IDENTITY uses azureClientId, azureClientSecret and azureTenantId when all three are set, and otherwise the
     * DefaultAzureCredential of azure-identity, which takes the identity from environment variables, a managed identity
     * or a developer tool login. If credentialType is not set, AZURE_IDENTITY is inferred when all three client
     * identity options are set; otherwise SHARED_KEY_CREDENTIAL is inferred when credentials is set, otherwise
     * SHARED_ACCOUNT_KEY when accessKey is not empty, otherwise AZURE_SAS when sasToken is not empty, and otherwise
     * AZURE_IDENTITY. If both accessKey and sasToken are set, accessKey takes precedence. The endpoint fails to start
     * with any other credentialType value.
     */
    public void setCredentialType(CredentialType credentialType) {
        this.credentialType = credentialType;
    }

    /**
     * The account key of the storage account of the source blob of copyBlob, which signs a short-lived read-only SAS
     * for the source blob.
     */
    public void setSourceBlobAccessKey(String sourceBlobAccessKey) {
        this.sourceBlobAccessKey = sourceBlobAccessKey;
    }

    public String getSasToken() {
        return sasToken;
    }

    /**
     * The shared access signature (SAS) token that authenticates the client when credentialType is AZURE_SAS. If
     * credentialType is not set, AZURE_SAS is inferred when this option is non-empty. Not used when serviceClient is
     * set.
     */
    public void setSasToken(String sasToken) {
        this.sasToken = sasToken;
    }

    public boolean isLeaseBlob() {
        return leaseBlob;
    }

    /**
     * Whether the producer acquires a lease on the blob before uploadBlockBlob, uploadBlockBlobChunked,
     * commitAppendBlob, createPageBlob, uploadPageBlob, resizePageBlob and clearPageBlob, and releases it afterwards,
     * so that no other client writes the blob in the meantime. No lease is acquired when the
     * CamelAzureStorageBlobRequestCondition header holds a lease ID. A blob that does not exist yet is written without
     * a lease. The CamelAzureStorageBlobLeaseBlob header replaces this option.
     */
    public void setLeaseBlob(boolean leaseBlob) {
        this.leaseBlob = leaseBlob;
    }

    public Integer getLeaseDurationInSeconds() {
        return leaseDurationInSeconds;
    }

    /**
     * The duration in seconds of the lease that leaseBlob acquires: from 15 to 60, or -1 for a lease that does not
     * expire. The CamelAzureStorageBlobLeaseDurationInSeconds header replaces this option.
     */
    public void setLeaseDurationInSeconds(Integer leaseDurationInSeconds) {
        this.leaseDurationInSeconds = leaseDurationInSeconds;
    }

    public String getAzureClientId() {
        return azureClientId;
    }

    /**
     * The client ID of the Microsoft Entra application that authenticates the client when credentialType is
     * AZURE_IDENTITY, together with azureClientSecret and azureTenantId: set all three, or none to use the
     * DefaultAzureCredential.
     */
    public void setAzureClientId(String azureClientId) {
        this.azureClientId = azureClientId;
    }

    public String getAzureClientSecret() {
        return azureClientSecret;
    }

    /**
     * The client secret of the Microsoft Entra application that authenticates the client when credentialType is
     * AZURE_IDENTITY, together with azureClientId and azureTenantId: set all three, or none to use the
     * DefaultAzureCredential.
     */
    public void setAzureClientSecret(String azureClientSecret) {
        this.azureClientSecret = azureClientSecret;
    }

    public String getAzureTenantId() {
        return azureTenantId;
    }

    /**
     * The ID of the Microsoft Entra tenant of the application that authenticates the client when credentialType is
     * AZURE_IDENTITY, together with azureClientId and azureClientSecret: set all three, or none to use the
     * DefaultAzureCredential.
     */
    public void setAzureTenantId(String azureTenantId) {
        this.azureTenantId = azureTenantId;
    }

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Delete each blob from the container once its exchange is complete. If the exchange fails, the blob is not
     * deleted. If false and moveAfterRead is false, the consumer reads the same blobs again in each poll, so use the
     * Idempotent Consumer EIP to filter out duplicates, for example on the CamelAzureStorageBlobBlobName header.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    public boolean isMoveAfterRead() {
        return moveAfterRead;
    }

    /**
     * Move each blob to destinationContainer, in the same storage account, once its exchange is complete: the blob is
     * copied and then deleted from the container, also when deleteAfterRead is false. If the exchange or the copy
     * fails, the blob stays where it is and is read again.
     */
    public void setMoveAfterRead(boolean moveAfterRead) {
        this.moveAfterRead = moveAfterRead;
    }

    public String getDestinationContainer() {
        return destinationContainer;
    }

    /**
     * The container that moveAfterRead moves the blobs to. Required when moveAfterRead is true.
     */
    public void setDestinationContainer(String destinationContainer) {
        this.destinationContainer = destinationContainer;
    }

    public String getDestinationBlobPrefix() {
        return destinationBlobPrefix;
    }

    /**
     * The text that moveAfterRead puts before the name of the blob, to name the moved blob.
     */
    public void setDestinationBlobPrefix(String destinationBlobPrefix) {
        this.destinationBlobPrefix = destinationBlobPrefix;
    }

    public String getDestinationBlobSuffix() {
        return destinationBlobSuffix;
    }

    /**
     * The text that moveAfterRead appends to the name of the blob, to name the moved blob.
     */
    public void setDestinationBlobSuffix(String destinationBlobSuffix) {
        this.destinationBlobSuffix = destinationBlobSuffix;
    }

    public boolean isRemovePrefixOnMove() {
        return removePrefixOnMove;
    }

    /**
     * Remove the contents of the prefix configuration string from the new blob name before moving. For example, if
     * prefix is set to 'notify/' and the destinationBlobPrefix is set to 'archive/', a blob with a name of
     * 'notify/example.txt' will be moved to 'archive/example.txt', rather than the default behavior where the new name
     * is 'archive/notify/example.txt'. Only applicable when moveAfterRead is true.
     */
    public void setRemovePrefixOnMove(boolean removePrefixOnMove) {
        this.removePrefixOnMove = removePrefixOnMove;
    }

    // *************************************************
    //
    // *************************************************

    public BlobConfiguration copy() {
        try {
            return (BlobConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
