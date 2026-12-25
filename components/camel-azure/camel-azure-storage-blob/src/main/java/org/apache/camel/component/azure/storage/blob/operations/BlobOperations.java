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
package org.apache.camel.component.azure.storage.blob.operations;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.azure.core.http.rest.PagedIterable;
import com.azure.core.http.rest.Response;
import com.azure.core.http.rest.ResponseBase;
import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.models.AccessTier;
import com.azure.storage.blob.models.AppendBlobItem;
import com.azure.storage.blob.models.AppendBlobRequestConditions;
import com.azure.storage.blob.models.BlobDownloadHeaders;
import com.azure.storage.blob.models.BlobErrorCode;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.azure.storage.blob.models.BlobImmutabilityPolicy;
import com.azure.storage.blob.models.BlobImmutabilityPolicyMode;
import com.azure.storage.blob.models.BlobLegalHoldResult;
import com.azure.storage.blob.models.BlobProperties;
import com.azure.storage.blob.models.BlobRange;
import com.azure.storage.blob.models.BlobRequestConditions;
import com.azure.storage.blob.models.BlobStorageException;
import com.azure.storage.blob.models.Block;
import com.azure.storage.blob.models.BlockBlobItem;
import com.azure.storage.blob.models.BlockList;
import com.azure.storage.blob.models.BlockListType;
import com.azure.storage.blob.models.DeleteSnapshotsOptionType;
import com.azure.storage.blob.models.DownloadRetryOptions;
import com.azure.storage.blob.models.PageBlobItem;
import com.azure.storage.blob.models.PageBlobRequestConditions;
import com.azure.storage.blob.models.PageRange;
import com.azure.storage.blob.models.PageRangeItem;
import com.azure.storage.blob.models.ParallelTransferOptions;
import com.azure.storage.blob.models.RehydratePriority;
import com.azure.storage.blob.sas.BlobSasPermission;
import com.azure.storage.blob.sas.BlobServiceSasSignatureValues;
import com.azure.storage.blob.specialized.BlobClientBase;
import com.azure.storage.blob.specialized.BlobLeaseClient;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.azure.common.AzureFileNameHelper;
import org.apache.camel.component.azure.storage.blob.BlobBlock;
import org.apache.camel.component.azure.storage.blob.BlobCommonRequestOptions;
import org.apache.camel.component.azure.storage.blob.BlobConfiguration;
import org.apache.camel.component.azure.storage.blob.BlobConfigurationOptionsProxy;
import org.apache.camel.component.azure.storage.blob.BlobConstants;
import org.apache.camel.component.azure.storage.blob.BlobExchangeHeaders;
import org.apache.camel.component.azure.storage.blob.BlobStreamAndLength;
import org.apache.camel.component.azure.storage.blob.BlobUtils;
import org.apache.camel.component.azure.storage.blob.client.BlobClientWrapper;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * All operations related {@link BlobClient}. This is at the blob level.
 */
public class BlobOperations {

    private static final Logger LOG = LoggerFactory.getLogger(BlobOperations.class);
    // Azure naming rules for storage accounts and containers ($root and $web are the reserved containers)
    private static final Pattern ACCOUNT_NAME_PATTERN = Pattern.compile("[a-z0-9]{3,24}");
    private static final Pattern CONTAINER_NAME_PATTERN
            = Pattern.compile("\\$root|\\$web|(?=.{3,63}$)[a-z0-9]+(-[a-z0-9]+)*");
    public static final String MISSING_EXCHANGE = "exchange cannot be null";

    private final BlobClientWrapper client;
    private final BlobConfigurationOptionsProxy configurationProxy;

    public BlobOperations(final BlobConfiguration configuration, final BlobClientWrapper client) {
        ObjectHelper.notNull(client, "client can not be null.");

        this.client = client;
        this.configurationProxy = new BlobConfigurationOptionsProxy(configuration);
    }

    public BlobOperationResponse getBlob(final Exchange exchange) throws IOException {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Getting a blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }

        final Message message = BlobUtils.getInMessage(exchange);
        // only an OutputStream body is written to, not a body that converts to one (such as a File, which would be emptied)
        final OutputStream outputStream
                = message != null && message.getBody() instanceof OutputStream os ? os : null;
        final BlobRange blobRange = configurationProxy.getBlobRange(exchange);
        final BlobCommonRequestOptions blobCommonRequestOptions = getCommonRequestOptions(exchange);
        final BlobClientWrapper readClient = client.withSnapshot(configurationProxy.getSnapshotId(exchange))
                .withVersion(configurationProxy.getVersionId(exchange));

        if (outputStream == null) {
            // Then we create an input stream
            final Map<String, Object> blobInputStream
                    = readClient.openInputStream(blobRange, blobCommonRequestOptions.getBlobRequestConditions());
            final BlobExchangeHeaders blobExchangeHeaders = BlobExchangeHeaders
                    .createBlobExchangeHeadersFromBlobProperties((BlobProperties) blobInputStream.get("properties"));
            InputStream is = (InputStream) blobInputStream.get("inputStream");

            // Wrap to ensure closure when Exchange completes
            if (exchange != null && configurationProxy.getConfiguration().isCloseStreamAfterRead()) {
                // Register stream for auto-close on Exchange completion to avoid potential OOM during downloads
                exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                    @Override
                    public void onDone(Exchange exchange) {
                        IOHelper.close(is);
                    }
                });
            }

            return BlobOperationResponse.create(is, blobExchangeHeaders.toMap());
        }
        // we have an outputStream set, so we use it
        final DownloadRetryOptions downloadRetryOptions = getDownloadRetryOptions(configurationProxy);

        try {
            final ResponseBase<BlobDownloadHeaders, Void> response = readClient.downloadWithResponse(outputStream, blobRange,
                    downloadRetryOptions, blobCommonRequestOptions.getBlobRequestConditions(),
                    blobCommonRequestOptions.getContentMD5() != null, blobCommonRequestOptions.getTimeout());

            final BlobExchangeHeaders blobExchangeHeaders
                    = BlobExchangeHeaders.createBlobExchangeHeadersFromBlobDownloadHeaders(response.getDeserializedHeaders())
                            .httpHeaders(response.getHeaders());

            return BlobOperationResponse.create(outputStream, blobExchangeHeaders.toMap());
        } finally {
            if (configurationProxy.getConfiguration().isCloseStreamAfterRead()) {
                outputStream.close();
            }
        }
    }

    public BlobOperationResponse downloadBlobToFile(final Exchange exchange) {
        // check for fileDir
        final String fileDir = configurationProxy.getFileDir(exchange);
        if (ObjectHelper.isEmpty(fileDir)) {
            throw new IllegalArgumentException("In order to download a blob, you will need to specify the fileDir in the URI");
        }

        final File fileToDownload = AzureFileNameHelper.resolveWithinDirectory(fileDir, client.getBlobName());
        File parentDir = fileToDownload.getParentFile();
        if (parentDir != null) {
            parentDir.mkdirs();
        }
        fileToDownload.delete();
        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);
        final BlobRange blobRange = configurationProxy.getBlobRange(exchange);
        final ParallelTransferOptions parallelTransferOptions = configurationProxy.getParallelTransferOptions(exchange);
        final DownloadRetryOptions downloadRetryOptions = getDownloadRetryOptions(configurationProxy);
        final BlobClientWrapper readClient = client.withSnapshot(configurationProxy.getSnapshotId(exchange))
                .withVersion(configurationProxy.getVersionId(exchange));

        final Response<BlobProperties> response = readClient.downloadToFileWithResponse(fileToDownload.toString(), blobRange,
                parallelTransferOptions, downloadRetryOptions,
                commonRequestOptions.getBlobRequestConditions(), commonRequestOptions.getContentMD5() != null,
                commonRequestOptions.getTimeout());

        final BlobExchangeHeaders exchangeHeaders
                = BlobExchangeHeaders.createBlobExchangeHeadersFromBlobProperties(response.getValue())
                        .httpHeaders(response.getHeaders())
                        .fileName(fileToDownload.toString());

        return BlobOperationResponse.create(fileToDownload, exchangeHeaders.toMap());
    }

    public BlobOperationResponse deleteBlob(final Exchange exchange) {
        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);
        final DeleteSnapshotsOptionType deleteSnapshotsOptionType = configurationProxy.getDeleteSnapshotsOptionType(exchange);

        return BlobOperationResponse
                .createWithEmptyBody(client.delete(deleteSnapshotsOptionType, commonRequestOptions.getBlobRequestConditions(),
                        commonRequestOptions.getTimeout()));
    }

    public BlobOperationResponse downloadLink(final Exchange exchange) {
        final OffsetDateTime offsetDateTime = OffsetDateTime.now();
        final long defaultExpirationTime = 60L * 60L; // 1 hour
        final BlobSasPermission sasPermission = new BlobSasPermission().setReadPermission(true); // only read access
        final Long expirationMillis = configurationProxy.getDownloadLinkExpiration(exchange);

        OffsetDateTime offsetDateTimeToSet;
        if (expirationMillis != null) {
            offsetDateTimeToSet = offsetDateTime.plusSeconds(expirationMillis / 1000);
        } else {
            offsetDateTimeToSet = offsetDateTime.plusSeconds(defaultExpirationTime);
        }

        final BlobServiceSasSignatureValues serviceSasSignatureValues
                = new BlobServiceSasSignatureValues(offsetDateTimeToSet, sasPermission);
        final BlobClientWrapper readClient = client.withSnapshot(configurationProxy.getSnapshotId(exchange))
                .withVersion(configurationProxy.getVersionId(exchange));
        final String blobUrl = readClient.getBlobUrl();
        final String sasToken = readClient.generateSas(serviceSasSignatureValues);
        final String url = blobUrl + (blobUrl.contains("?") ? "&" : "?") + sasToken;

        final BlobExchangeHeaders headers = BlobExchangeHeaders.create().downloadLink(url);

        return BlobOperationResponse.createWithEmptyBody(headers.toMap());
    }

    public BlobOperationResponse uploadBlockBlob(final Exchange exchange) throws IOException, InvalidPayloadException {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        final Object body = exchange.getIn().getBody();
        final BlobStreamAndLength blobStreamAndLength = BlobStreamAndLength.createBlobStreamAndLengthFromExchangeBody(exchange);
        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        if (LOG.isTraceEnabled()) {
            LOG.trace("Putting a block blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }
        BlobLeaseClient leaseClient = null;
        try {
            leaseClient = acquireLeaseIfConfigured(commonRequestOptions.getBlobRequestConditions(), exchange);
            final Response<BlockBlobItem> response = client.uploadBlockBlob(blobStreamAndLength.getInputStream(),
                    blobStreamAndLength.getStreamLength(), commonRequestOptions.getBlobHttpHeaders(),
                    commonRequestOptions.getMetadata(), commonRequestOptions.getAccessTier(),
                    commonRequestOptions.getContentMD5(), commonRequestOptions.getBlobRequestConditions(),
                    commonRequestOptions.getTimeout());

            return BlobOperationResponse.createWithEmptyBody(response);
        } finally {
            closeInputStreamIfNeeded(blobStreamAndLength.getInputStream(), body);
            releaseLeaseIfAcquired(leaseClient, commonRequestOptions.getBlobRequestConditions());
        }
    }

    public BlobOperationResponse uploadBlockBlobChunked(final Exchange exchange) throws IOException, InvalidPayloadException {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);
        final ParallelTransferOptions parallelTransferOptions = configurationProxy.getUploadParallelTransferOptions(exchange);

        // Try to determine file path first (for file-based uploads which are most efficient)
        final String filePath = determineFilePath(exchange);

        BlobLeaseClient leaseClient = null;
        try {
            leaseClient = acquireLeaseIfConfigured(commonRequestOptions.getBlobRequestConditions(), exchange);

            Response<BlockBlobItem> response;

            if (filePath != null) {
                // File-based upload (uses memory-mapped I/O, most efficient)
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Uploading block blob from file [{}] to blob [{}] from exchange [{}]...",
                            filePath, configurationProxy.getBlobName(exchange), exchange);
                }

                response = client.uploadBlockBlobChunked(
                        filePath,
                        parallelTransferOptions,
                        commonRequestOptions.getBlobHttpHeaders(),
                        commonRequestOptions.getMetadata(),
                        commonRequestOptions.getAccessTier(),
                        commonRequestOptions.getBlobRequestConditions(),
                        commonRequestOptions.getTimeout());
            } else {
                // Stream-based upload with parallel options (for InputStream bodies)
                final Object body = exchange.getIn().getBody();
                final BlobStreamAndLength blobStreamAndLength
                        = BlobStreamAndLength.createBlobStreamAndLengthFromExchangeBody(exchange);

                if (LOG.isTraceEnabled()) {
                    LOG.trace("Uploading block blob from stream (length: {}) to blob [{}] from exchange [{}]...",
                            blobStreamAndLength.getStreamLength(), configurationProxy.getBlobName(exchange), exchange);
                }

                try {
                    response = client.uploadBlockBlobWithParallelOptions(
                            blobStreamAndLength.getInputStream(),
                            blobStreamAndLength.getStreamLength(),
                            parallelTransferOptions,
                            commonRequestOptions.getBlobHttpHeaders(),
                            commonRequestOptions.getMetadata(),
                            commonRequestOptions.getAccessTier(),
                            commonRequestOptions.getBlobRequestConditions(),
                            commonRequestOptions.getTimeout());
                } finally {
                    closeInputStreamIfNeeded(blobStreamAndLength.getInputStream(), body);
                }
            }

            final BlobExchangeHeaders blobExchangeHeaders
                    = BlobExchangeHeaders.createBlobExchangeHeadersFromBlockBlobItem(response.getValue())
                            .httpHeaders(response.getHeaders());

            return BlobOperationResponse.create(true, blobExchangeHeaders.toMap());
        } finally {
            releaseLeaseIfAcquired(leaseClient, commonRequestOptions.getBlobRequestConditions());
        }
    }

    private String determineFilePath(final Exchange exchange) {
        // First check header
        String filePath = configurationProxy.getFilePath(exchange);
        if (filePath != null) {
            return filePath;
        }

        // Then check body - only return file path if body is File/Path/String (not InputStream)
        Object body = exchange.getIn().getBody();

        if (body instanceof Path path) {
            return path.toAbsolutePath().toString();
        }
        if (body instanceof File file) {
            return file.getAbsolutePath();
        }
        if (body instanceof WrappedFile wrappedFile) {
            Object file = wrappedFile.getFile();
            if (file instanceof File f) {
                return f.getAbsolutePath();
            }
        }

        // For InputStream or other types, return null to trigger stream-based upload
        return null;
    }

    public BlobOperationResponse stageBlockBlobList(final Exchange exchange) throws Exception {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        final Object object = exchange.getIn().getMandatoryBody();

        List<BlobBlock> blobBlocks = null;
        if (object instanceof List) {
            // noinspection unchecked
            blobBlocks = (List<BlobBlock>) object;
        } else if (object instanceof BlobBlock) {
            blobBlocks = Collections.singletonList((BlobBlock) object);
        }
        if (blobBlocks == null || blobBlocks.isEmpty()) {
            throw new IllegalArgumentException("Illegal storageBlocks payload");
        }

        if (LOG.isTraceEnabled()) {
            LOG.trace("Putting a blob [{}] from blocks from exchange [{}]...", configurationProxy.getBlobName(exchange),
                    exchange);
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final List<Block> blockEntries = new LinkedList<>();
        // the MD5 hash is of one content, so it can only be checked when there is one block
        final byte[] contentMD5 = blobBlocks.size() == 1 ? commonRequestOptions.getContentMD5() : null;
        if (contentMD5 == null && commonRequestOptions.getContentMD5() != null) {
            LOG.debug("Not sending the MD5 hash of the content for each of the {} blocks", blobBlocks.size());
        }

        blobBlocks.forEach(blobBlock -> {
            blockEntries.add(blobBlock.getBlockEntry());
            client.stageBlockBlob(blobBlock.getBlockEntry().getName(),
                    blobBlock.getBlockStream(),
                    blobBlock.getBlockEntry().getSizeLong(),
                    contentMD5,
                    commonRequestOptions.leaseId(),
                    commonRequestOptions.getTimeout());
        });

        final boolean commitBlockListLater = configurationProxy.isCommitBlockListLater(exchange);

        if (!commitBlockListLater) {
            // let us commit now
            exchange.getIn().setBody(blockEntries);
            return commitBlobBlockList(exchange);
        }

        return BlobOperationResponse.createWithEmptyBody();
    }

    @SuppressWarnings("unchecked")
    public BlobOperationResponse commitBlobBlockList(final Exchange exchange) throws Exception {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        final Object object = exchange.getIn().getMandatoryBody();

        List<Block> blockEntries = null;
        if (object instanceof List) {
            blockEntries = (List<Block>) object;
        } else if (object instanceof Block) {
            blockEntries = Collections.singletonList((Block) object);
        }
        if (blockEntries == null || blockEntries.isEmpty()) {
            throw new IllegalArgumentException("Illegal commit block list payload");
        }

        if (LOG.isTraceEnabled()) {
            LOG.trace("Putting a blob [{}] block list from exchange [{}]...", configurationProxy.getBlobName(exchange),
                    exchange);
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final List<String> blockIds = blockEntries.stream()
                .map(Block::getName)
                .toList();

        final Response<BlockBlobItem> response = client.commitBlockBlob(blockIds, commonRequestOptions.getBlobHttpHeaders(),
                commonRequestOptions.getMetadata(),
                commonRequestOptions.getAccessTier(), commonRequestOptions.getBlobRequestConditions(),
                commonRequestOptions.getTimeout());

        return BlobOperationResponse.createWithEmptyBody(response);
    }

    public BlobOperationResponse getBlobBlockList(final Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Getting the blob block list [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange),
                    exchange);
        }

        final BlockListType blockListType = configurationProxy.getBlockListType(exchange);
        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<BlockList> response
                = client.listBlobBlocks(blockListType, commonRequestOptions.leaseId(), commonRequestOptions.getTimeout());

        return BlobOperationResponse.create(response);
    }

    public BlobOperationResponse createAppendBlob(final Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Creating an append blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<AppendBlobItem> response
                = client.createAppendBlob(commonRequestOptions.getBlobHttpHeaders(), commonRequestOptions.getMetadata(),
                        commonRequestOptions.getBlobRequestConditions(), commonRequestOptions.getTimeout());

        return BlobOperationResponse.createWithEmptyBody(response);
    }

    public BlobOperationResponse copyBlob(final Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Creating an append blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }

        String sourceBlobName = configurationProxy.getBlobName(exchange);
        String sourceAccountName = exchange.getMessage().getHeader(BlobConstants.SOURCE_BLOB_ACCOUNT_NAME, String.class);
        if (ObjectHelper.isEmpty(sourceAccountName)) {
            throw new IllegalArgumentException("Source Account Name must be specified for copyBlob Operation");
        }
        String sourceContainerName = exchange.getMessage().getHeader(BlobConstants.SOURCE_BLOB_CONTAINER_NAME, String.class);
        if (ObjectHelper.isEmpty(sourceContainerName)) {
            throw new IllegalArgumentException("Source Container Name must be specified for copyBlob Operation");
        }
        if (!ACCOUNT_NAME_PATTERN.matcher(sourceAccountName).matches()) {
            throw new IllegalArgumentException(
                    "Invalid Source Account Name for copyBlob Operation: it must have 3 to 24 lowercase letters or digits");
        }
        if (!CONTAINER_NAME_PATTERN.matcher(sourceContainerName).matches()) {
            throw new IllegalArgumentException(
                    "Invalid Source Container Name for copyBlob Operation: it must have 3 to 63 lowercase letters, digits"
                                               + " or single hyphens, and start and end with a letter or digit, or be $root or $web");
        }
        final String response
                = client.copyBlob(sourceBlobName, sourceAccountName, sourceContainerName,
                        configurationProxy.getConfiguration().getSourceBlobAccessKey());

        return BlobOperationResponse.create(response);
    }

    public BlobOperationResponse commitAppendBlob(final Exchange exchange) throws IOException, InvalidPayloadException {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        // read the body first, so an upload without a body does not leave an empty blob behind
        final Object body = exchange.getIn().getBody();
        final BlobStreamAndLength streamAndLength = BlobStreamAndLength.createBlobStreamAndLengthFromExchangeBody(exchange);
        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);
        final boolean createAppendBlob = configurationProxy.isCreateAppendBlob(exchange);

        // only if header is true and we don't have one exists
        if (createAppendBlob && !client.appendBlobExists()) {
            createAppendBlob(exchange);
        }

        BlobLeaseClient leaseClient = null;
        try {
            leaseClient = acquireLeaseIfConfigured(commonRequestOptions.getBlobRequestConditions(), exchange);
            final Response<AppendBlobItem> response
                    = client.appendBlobBlock(streamAndLength.getInputStream(), streamAndLength.getStreamLength(),
                            commonRequestOptions.getContentMD5(),
                            toAppendBlobRequestConditions(commonRequestOptions.getBlobRequestConditions()),
                            commonRequestOptions.getTimeout());

            return BlobOperationResponse.createWithEmptyBody(response);
        } finally {
            closeInputStreamIfNeeded(streamAndLength.getInputStream(), body);
            releaseLeaseIfAcquired(leaseClient, commonRequestOptions.getBlobRequestConditions());
        }
    }

    public BlobOperationResponse createPageBlob(final Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Creating a page blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }

        final Long pageSize = getPageBlobSize(exchange);
        final BlobCommonRequestOptions requestOptions = getCommonRequestOptions(exchange);
        final Long sequenceNumber = configurationProxy.getBlobSequenceNumber(exchange);
        BlobLeaseClient leaseClient = null;
        try {
            leaseClient = acquireLeaseIfConfigured(requestOptions.getBlobRequestConditions(), exchange);
            final Response<PageBlobItem> response
                    = client.createPageBlob(pageSize, sequenceNumber, requestOptions.getBlobHttpHeaders(),
                            requestOptions.getMetadata(), requestOptions.getBlobRequestConditions(),
                            requestOptions.getTimeout());

            return BlobOperationResponse.createWithEmptyBody(response);
        } finally {
            releaseLeaseIfAcquired(leaseClient, requestOptions.getBlobRequestConditions());
        }
    }

    public BlobOperationResponse uploadPageBlob(final Exchange exchange) throws Exception {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        // read the body first, so an upload without a body does not leave an empty blob behind
        final Object body = exchange.getMessage().getBody();
        final InputStream is = exchange.getMessage().getMandatoryBody(InputStream.class);
        final boolean createPageBlob = configurationProxy.isCreatePageBlob(exchange);

        // only if header is true and we don't have one exists
        if (createPageBlob && !client.pageBlobExists()) {
            createPageBlob(exchange);
        }

        final BlobCommonRequestOptions requestOptions = getCommonRequestOptions(exchange);
        final PageRange pageRange = configurationProxy.getPageRange(exchange);
        if (pageRange == null) {
            throw new IllegalArgumentException("You need to set page range in the exchange headers.");
        }
        BlobLeaseClient leaseClient = null;
        try {
            leaseClient = acquireLeaseIfConfigured(requestOptions.getBlobRequestConditions(), exchange);
            final Response<PageBlobItem> response
                    = client.uploadPageBlob(pageRange, is, requestOptions.getContentMD5(),
                            toPageBlobRequestConditions(requestOptions.getBlobRequestConditions()),
                            requestOptions.getTimeout());

            return BlobOperationResponse.createWithEmptyBody(response);
        } finally {
            closeInputStreamIfNeeded(is, body);
            releaseLeaseIfAcquired(leaseClient, requestOptions.getBlobRequestConditions());
        }
    }

    public BlobOperationResponse resizePageBlob(final Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Resizing a page blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }

        final Long pageSize = getPageBlobSize(exchange);
        final BlobCommonRequestOptions requestOptions = getCommonRequestOptions(exchange);
        BlobLeaseClient leaseClient = null;
        try {
            leaseClient = acquireLeaseIfConfigured(requestOptions.getBlobRequestConditions(), exchange);
            final Response<PageBlobItem> response
                    = client.resizePageBlob(pageSize, requestOptions.getBlobRequestConditions(), requestOptions.getTimeout());

            return BlobOperationResponse.createWithEmptyBody(response);
        } finally {
            releaseLeaseIfAcquired(leaseClient, requestOptions.getBlobRequestConditions());
        }
    }

    public BlobOperationResponse clearPageBlob(final Exchange exchange) {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        final PageRange pageRange = configurationProxy.getPageRange(exchange);
        final BlobCommonRequestOptions requestOptions = getCommonRequestOptions(exchange);

        if (pageRange == null) {
            throw new IllegalArgumentException("You need to set page range in the exchange headers.");
        }
        BlobLeaseClient leaseClient = null;
        try {
            leaseClient = acquireLeaseIfConfigured(requestOptions.getBlobRequestConditions(), exchange);
            final Response<PageBlobItem> response
                    = client.clearPagesBlob(pageRange,
                            toPageBlobRequestConditions(requestOptions.getBlobRequestConditions()),
                            requestOptions.getTimeout());

            return BlobOperationResponse.createWithEmptyBody(response);
        } finally {
            releaseLeaseIfAcquired(leaseClient, requestOptions.getBlobRequestConditions());
        }
    }

    public BlobOperationResponse getPageBlobRanges(final Exchange exchange) {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        final BlobRange blobRange = configurationProxy.getBlobRange(exchange);
        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        if (LOG.isTraceEnabled()) {
            LOG.trace("Getting the page blob ranges [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange),
                    exchange);
        }

        final PagedIterable<PageRangeItem> response
                = client.getPageBlobRanges(blobRange, commonRequestOptions.getBlobRequestConditions(),
                        commonRequestOptions.getTimeout());

        return BlobOperationResponse.create(response);
    }

    public BlobOperationResponse createBlobSnapshot(final Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Creating a snapshot of blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange),
                    exchange);
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<BlobClientBase> response = client.createSnapshot(
                commonRequestOptions.getMetadata(),
                commonRequestOptions.getBlobRequestConditions(),
                commonRequestOptions.getTimeout());

        final BlobClientBase snapshotClient = response.getValue();
        final BlobExchangeHeaders exchangeHeaders = BlobExchangeHeaders.create()
                .snapshotId(snapshotClient.getSnapshotId())
                .httpHeaders(response.getHeaders());

        return BlobOperationResponse.create(snapshotClient.getSnapshotId(), exchangeHeaders.toMap());
    }

    @SuppressWarnings("unchecked")
    public BlobOperationResponse setBlobTags(final Exchange exchange) {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        if (LOG.isTraceEnabled()) {
            LOG.trace("Setting tags on blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }

        Map<String, String> tags = configurationProxy.getBlobTags(exchange);
        if (tags == null) {
            tags = exchange.getIn().getBody(Map.class);
        }
        if (tags == null || tags.isEmpty()) {
            throw new IllegalArgumentException(
                    "Tags must be specified either as the message body (Map<String,String>) or via the "
                                               + BlobConstants.BLOB_TAGS + " header.");
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<Void> response = client.setTags(
                tags,
                commonRequestOptions.getBlobRequestConditions(),
                commonRequestOptions.getTimeout());

        final BlobExchangeHeaders exchangeHeaders = BlobExchangeHeaders.create()
                .httpHeaders(response.getHeaders());

        return BlobOperationResponse.createWithEmptyBody(exchangeHeaders.toMap());
    }

    public BlobOperationResponse getBlobTags(final Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Getting tags from blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<Map<String, String>> response = client.getTags(
                commonRequestOptions.getBlobRequestConditions(),
                commonRequestOptions.getTimeout());

        final Map<String, String> tags = response.getValue();
        final BlobExchangeHeaders exchangeHeaders = BlobExchangeHeaders.create()
                .blobTags(tags)
                .httpHeaders(response.getHeaders());

        return BlobOperationResponse.create(tags, exchangeHeaders.toMap());
    }

    public BlobOperationResponse setBlobLegalHold(final Exchange exchange) {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        if (LOG.isTraceEnabled()) {
            LOG.trace("Setting legal hold on blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange),
                    exchange);
        }

        Boolean legalHold = configurationProxy.getBlobLegalHold(exchange);
        if (legalHold == null) {
            legalHold = exchange.getIn().getBody(Boolean.class);
        }
        if (legalHold == null) {
            throw new IllegalArgumentException(
                    "Legal hold flag must be specified either as the message body (Boolean) or via the "
                                               + BlobConstants.BLOB_LEGAL_HOLD + " header.");
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<BlobLegalHoldResult> response = client.setLegalHold(legalHold, commonRequestOptions.getTimeout());

        final boolean hasLegalHold = response.getValue() != null && response.getValue().hasLegalHold();
        final BlobExchangeHeaders exchangeHeaders = BlobExchangeHeaders.create()
                .blobLegalHold(hasLegalHold)
                .httpHeaders(response.getHeaders());

        return BlobOperationResponse.create(hasLegalHold, exchangeHeaders.toMap());
    }

    public BlobOperationResponse setBlobImmutabilityPolicy(final Exchange exchange) {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        if (LOG.isTraceEnabled()) {
            LOG.trace("Setting immutability policy on blob [{}] from exchange [{}]...",
                    configurationProxy.getBlobName(exchange), exchange);
        }

        BlobImmutabilityPolicy policy = configurationProxy.getBlobImmutabilityPolicy(exchange);
        if (policy == null) {
            final Object body = exchange.getIn().getBody();
            if (body instanceof BlobImmutabilityPolicy) {
                policy = (BlobImmutabilityPolicy) body;
            }
        }
        if (policy == null) {
            final OffsetDateTime expiryTime = configurationProxy.getBlobImmutabilityPolicyExpiryTime(exchange);
            if (expiryTime == null) {
                throw new IllegalArgumentException(
                        "Immutability policy expiry time must be specified via the "
                                                   + BlobConstants.BLOB_IMMUTABILITY_POLICY_EXPIRY_TIME
                                                   + " header, or a pre-built BlobImmutabilityPolicy must be provided via the message body or "
                                                   + BlobConstants.BLOB_IMMUTABILITY_POLICY + " header.");
            }
            BlobImmutabilityPolicyMode policyMode = configurationProxy.getBlobImmutabilityPolicyMode(exchange);
            if (policyMode == null) {
                policyMode = BlobImmutabilityPolicyMode.UNLOCKED;
            }
            policy = new BlobImmutabilityPolicy().setExpiryTime(expiryTime).setPolicyMode(policyMode);
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<BlobImmutabilityPolicy> response = client.setImmutabilityPolicy(
                policy,
                commonRequestOptions.getBlobRequestConditions(),
                commonRequestOptions.getTimeout());

        final BlobImmutabilityPolicy result = response.getValue();
        final BlobExchangeHeaders exchangeHeaders = BlobExchangeHeaders.create()
                .httpHeaders(response.getHeaders());
        if (result != null) {
            exchangeHeaders.blobImmutabilityPolicyExpiryTime(result.getExpiryTime())
                    .blobImmutabilityPolicyMode(result.getPolicyMode());
        }

        return BlobOperationResponse.create(result, exchangeHeaders.toMap());
    }

    public BlobOperationResponse undeleteBlob(final Exchange exchange) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("Undeleting blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange), exchange);
        }

        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<Void> response = client.undelete(commonRequestOptions.getTimeout());

        final BlobExchangeHeaders exchangeHeaders = BlobExchangeHeaders.create()
                .httpHeaders(response.getHeaders());

        return BlobOperationResponse.createWithEmptyBody(exchangeHeaders.toMap());
    }

    public BlobOperationResponse setBlobTier(final Exchange exchange) {
        ObjectHelper.notNull(exchange, MISSING_EXCHANGE);

        if (LOG.isTraceEnabled()) {
            LOG.trace("Setting access tier on blob [{}] from exchange [{}]...", configurationProxy.getBlobName(exchange),
                    exchange);
        }

        AccessTier tier = configurationProxy.getAccessTier(exchange);
        if (tier == null) {
            tier = exchange.getIn().getBody(AccessTier.class);
        }
        if (tier == null) {
            throw new IllegalArgumentException(
                    "Access tier must be specified either as the message body (AccessTier) or via the "
                                               + BlobConstants.ACCESS_TIER + " header.");
        }

        final RehydratePriority priority = configurationProxy.getRehydratePriority(exchange);
        final BlobCommonRequestOptions commonRequestOptions = getCommonRequestOptions(exchange);

        final Response<Void> response = client.setAccessTier(tier, priority, commonRequestOptions.leaseId(),
                commonRequestOptions.getTimeout());

        final BlobExchangeHeaders exchangeHeaders = BlobExchangeHeaders.create()
                .accessTierHeader(tier)
                .httpHeaders(response.getHeaders());

        return BlobOperationResponse.create(tier, exchangeHeaders.toMap());
    }

    private DownloadRetryOptions getDownloadRetryOptions(final BlobConfigurationOptionsProxy configurationProxy) {
        return new DownloadRetryOptions().setMaxRetryRequests(configurationProxy.getMaxRetryRequests());
    }

    private BlobCommonRequestOptions getCommonRequestOptions(final Exchange exchange) {
        final BlobHttpHeaders blobHttpHeaders = configurationProxy.getBlobHttpHeaders(exchange);
        final Map<String, String> metadata = configurationProxy.getMetadata(exchange);
        final AccessTier accessTier = configurationProxy.getAccessTier(exchange);
        BlobRequestConditions blobRequestConditions = configurationProxy.getBlobRequestConditions(exchange);
        if (blobRequestConditions == null) {
            blobRequestConditions = new BlobRequestConditions();
        }
        final Duration timeout = configurationProxy.getTimeout(exchange);
        final byte[] contentMD5 = configurationProxy.getContentMd5(exchange);

        return new BlobCommonRequestOptions(blobHttpHeaders, metadata, accessTier, blobRequestConditions, contentMD5, timeout);
    }

    private Long getPageBlobSize(final Exchange exchange) {
        // we try to get the size from the page range if exists
        final PageRange pageRange = configurationProxy.getPageRange(exchange);
        if (pageRange != null) {
            // the blob must reach the end of the range, e.g. 512-1023 needs a blob of 1024 bytes
            return pageRange.getEnd() + 1;
        }
        // now we try the page size
        final Long pageSize = configurationProxy.getPageBlobSize(exchange);
        if (pageSize != null) {
            return pageSize;
        }
        return BlobConstants.PAGE_BLOB_DEFAULT_SIZE;
    }

    private void closeInputStreamIfNeeded(InputStream inputStream, Object body) throws IOException {
        // a stream that is opened for the body, such as for a File, is always closed: closeStreamAfterWrite is about
        // the stream that the message body is
        if (configurationProxy.getConfiguration().isCloseStreamAfterWrite() || isStreamOpenedForBody(inputStream, body)) {
            inputStream.close();
        }
    }

    private static boolean isStreamOpenedForBody(InputStream inputStream, Object body) {
        Object payload = body instanceof WrappedFile<?> wf ? wf.getFile() : body;
        return inputStream != payload && !(payload instanceof InputStream);
    }

    private BlobLeaseClient acquireLeaseIfConfigured(BlobRequestConditions requestConditions, Exchange exchange) {
        if (requestConditions.getLeaseId() == null && configurationProxy.getLeaseBlob(exchange)) {
            BlobLeaseClient leaseClient = client.getLeaseClient();
            Integer leaseDurationInSeconds = configurationProxy.getLeaseDurationInSeconds(exchange);
            String leaseId;
            try {
                leaseId = leaseClient.acquireLease(leaseDurationInSeconds);
            } catch (BlobStorageException e) {
                if (BlobErrorCode.BLOB_NOT_FOUND.equals(e.getErrorCode())) {
                    // a blob that does not exist yet cannot be leased, the operation creates it
                    LOG.debug("Blob {} does not exist: writing it without a lease", configurationProxy.getBlobName(exchange));
                    return null;
                }
                throw e;
            }
            requestConditions.setLeaseId(leaseId);
            return leaseClient;
        }
        return null;
    }

    private void releaseLeaseIfAcquired(BlobLeaseClient leaseClient, BlobRequestConditions requestConditions) {
        if (leaseClient != null) {
            try {
                leaseClient.releaseLease();
            } finally {
                // the conditions may come from a header, which must not keep the released lease for the next request
                requestConditions.setLeaseId(null);
            }
        }
    }

    private static AppendBlobRequestConditions toAppendBlobRequestConditions(BlobRequestConditions conditions) {
        if (conditions == null) {
            return null;
        }
        if (conditions instanceof AppendBlobRequestConditions abc) {
            return abc;
        }
        AppendBlobRequestConditions result = new AppendBlobRequestConditions();
        result.setLeaseId(conditions.getLeaseId());
        result.setIfMatch(conditions.getIfMatch());
        result.setIfNoneMatch(conditions.getIfNoneMatch());
        result.setIfModifiedSince(conditions.getIfModifiedSince());
        result.setIfUnmodifiedSince(conditions.getIfUnmodifiedSince());
        result.setTagsConditions(conditions.getTagsConditions());
        return result;
    }

    private static PageBlobRequestConditions toPageBlobRequestConditions(BlobRequestConditions conditions) {
        if (conditions == null) {
            return null;
        }
        if (conditions instanceof PageBlobRequestConditions pbc) {
            return pbc;
        }
        PageBlobRequestConditions result = new PageBlobRequestConditions();
        result.setLeaseId(conditions.getLeaseId());
        result.setIfMatch(conditions.getIfMatch());
        result.setIfNoneMatch(conditions.getIfNoneMatch());
        result.setIfModifiedSince(conditions.getIfModifiedSince());
        result.setIfUnmodifiedSince(conditions.getIfUnmodifiedSince());
        result.setTagsConditions(conditions.getTagsConditions());
        return result;
    }
}
