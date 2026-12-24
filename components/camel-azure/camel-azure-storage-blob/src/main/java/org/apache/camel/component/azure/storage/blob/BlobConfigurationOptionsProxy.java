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
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import com.azure.core.util.Context;
import com.azure.storage.blob.models.AccessTier;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.azure.storage.blob.models.BlobImmutabilityPolicy;
import com.azure.storage.blob.models.BlobImmutabilityPolicyMode;
import com.azure.storage.blob.models.BlobListDetails;
import com.azure.storage.blob.models.BlobRange;
import com.azure.storage.blob.models.BlobRequestConditions;
import com.azure.storage.blob.models.BlockListType;
import com.azure.storage.blob.models.DeleteSnapshotsOptionType;
import com.azure.storage.blob.models.ListBlobContainersOptions;
import com.azure.storage.blob.models.ListBlobsOptions;
import com.azure.storage.blob.models.PageRange;
import com.azure.storage.blob.models.ParallelTransferOptions;
import com.azure.storage.blob.models.PublicAccessType;
import com.azure.storage.blob.models.RehydratePriority;
import org.apache.camel.Exchange;
import org.apache.camel.util.ObjectHelper;

/**
 * A proxy class for {@link BlobConfigurationOptionsProxy} and {@link BlobExchangeHeaders}. Ideally this is responsible
 * to obtain the correct configurations options either from configs or exchange headers
 */
public class BlobConfigurationOptionsProxy {

    private final BlobConfiguration configuration;

    public BlobConfigurationOptionsProxy(final BlobConfiguration configuration) {
        this.configuration = configuration;
    }

    public ListBlobContainersOptions getListBlobContainersOptions(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getListBlobContainersOptionsFromHeaders, () -> null, exchange);
    }

    public Duration getTimeout(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getTimeoutFromHeaders, configuration::getTimeout, exchange);
    }

    public ListBlobsOptions getListBlobsOptions(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getListBlobsOptionsFromHeaders, () -> null, exchange);
    }

    public BlobListDetails getBlobListDetails(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getBlobListDetailsFromHeaders, BlobListDetails::new, exchange);
    }

    public String getPrefix(final Exchange exchange) {
        //if regex is set, prefix will not take effect
        if (ObjectHelper.isNotEmpty(getRegex(exchange))) {
            return null;
        }
        return getOption(BlobExchangeHeaders::getPrefixFromHeaders, configuration::getPrefix, exchange);
    }

    public String getRegex(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getRegexFromHeaders, configuration::getRegex, exchange);
    }

    public Integer getMaxResultsPerPage(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getMaxResultsPerPageFromHeaders, configuration::getMaxResultsPerPage, exchange);
    }

    public ListBlobsOptions getListBlobOptions(final Exchange exchange) {
        // a copy, so the ListBlobsOptions of the header is not changed, and the values of the header are kept
        // unless their own header or option is set
        final ListBlobsOptions headerOptions = getListBlobsOptions(exchange);
        final ListBlobsOptions blobsOptions = new ListBlobsOptions();

        final BlobListDetails blobListDetails
                = getOption(BlobExchangeHeaders::getBlobListDetailsFromHeaders, () -> null, exchange);
        if (blobListDetails != null) {
            blobsOptions.setDetails(blobListDetails);
        } else if (headerOptions != null && headerOptions.getDetails() != null) {
            blobsOptions.setDetails(headerOptions.getDetails());
        } else {
            blobsOptions.setDetails(new BlobListDetails());
        }

        // when a regex is set, no prefix is used
        if (ObjectHelper.isEmpty(getRegex(exchange))) {
            final String prefix = getPrefix(exchange);
            blobsOptions.setPrefix(prefix != null || headerOptions == null ? prefix : headerOptions.getPrefix());
        }

        final Integer maxResultsPerPage = getMaxResultsPerPage(exchange);
        blobsOptions.setMaxResultsPerPage(maxResultsPerPage != null || headerOptions == null
                ? maxResultsPerPage : headerOptions.getMaxResultsPerPage());

        return blobsOptions;
    }

    public Map<String, String> getMetadata(final Exchange exchange) {
        return BlobExchangeHeaders.getMetadataFromHeaders(exchange);
    }

    public PublicAccessType getPublicAccessType(final Exchange exchange) {
        return BlobExchangeHeaders.getPublicAccessTypeFromHeaders(exchange);
    }

    public BlobRequestConditions getBlobRequestConditions(final Exchange exchange) {
        return BlobExchangeHeaders.getBlobRequestConditionsFromHeaders(exchange);
    }

    public PageRange getPageRange(final Exchange exchange) {
        return BlobExchangeHeaders.getPageRangeFromHeaders(exchange);
    }

    public BlobRange getBlobRange(final Exchange exchange) {
        if (configuration.getBlobType() == BlobType.pageblob) {
            final PageRange pageRange = getPageRange(exchange);
            if (pageRange != null) {
                final long blobOffset = pageRange.getStart();
                final long dataCount = pageRange.getEnd() - pageRange.getStart() + 1;

                return new BlobRange(blobOffset, dataCount);
            }
        }
        return new BlobRange(configuration.getBlobOffset(), configuration.getDataCount());
    }

    public BlobHttpHeaders getBlobHttpHeaders(final Exchange exchange) {
        return BlobExchangeHeaders.getBlobHttpHeadersFromHeaders(exchange);
    }

    public AccessTier getAccessTier(final Exchange exchange) {
        return BlobExchangeHeaders.getAccessTierFromHeaders(exchange);
    }

    public byte[] getContentMd5(final Exchange exchange) {
        return BlobExchangeHeaders.getContentMd5FromHeaders(exchange);
    }

    public String getFileDir(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getFileDirFromHeaders, configuration::getFileDir, exchange);
    }

    public ParallelTransferOptions getParallelTransferOptions(final Exchange exchange) {
        return BlobExchangeHeaders.getParallelTransferOptionsFromHeaders(exchange);
    }

    public DeleteSnapshotsOptionType getDeleteSnapshotsOptionType(final Exchange exchange) {
        return BlobExchangeHeaders.getDeleteSnapshotsOptionTypeFromHeaders(exchange);
    }

    public Long getDownloadLinkExpiration(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getDownloadLinkExpirationFromHeaders, configuration::getDownloadLinkExpiration,
                exchange);
    }

    public boolean isCommitBlockListLater(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getCommitBlockListFlagFromHeaders, configuration::isCommitBlockListLater,
                exchange);
    }

    public BlockListType getBlockListType(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getBlockListTypeFromHeaders, configuration::getBlockListType, exchange);
    }

    public boolean isCreateAppendBlob(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getCreateAppendBlobFlagFromHeaders, configuration::isCreateAppendBlob, exchange);
    }

    public Long getPageBlobSize(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getPageBlobSize, configuration::getPageBlobSize, exchange);
    }

    public Long getBlobSequenceNumber(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getBlobSequenceNumberFromHeaders, configuration::getBlobSequenceNumber, exchange);
    }

    public boolean isCreatePageBlob(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getCreatePageBlobFlagFromHeaders, configuration::isCreatePageBlob, exchange);
    }

    public String getBlobName(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getBlobNameFromHeaders, configuration::getBlobName, exchange);
    }

    public String getSnapshotId(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getSnapshotIdFromHeaders, configuration::getSnapshotId, exchange);
    }

    public String getVersionId(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getVersionIdFromHeaders, configuration::getVersionId, exchange);
    }

    public String getContainerName(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getBlobContainerNameFromHeaders, configuration::getContainerName, exchange);
    }

    public BlobOperationsDefinition getOperation(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getBlobOperationsDefinitionFromHeaders, configuration::getOperation, exchange);
    }

    public int getMaxRetryRequests() {
        return configuration.getMaxRetryRequests();
    }

    public OffsetDateTime getChangeFeedStartTime(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getChangeFeedStartTimeFromHeaders, configuration::getChangeFeedStartTime,
                exchange);
    }

    public OffsetDateTime getChangeFeedEndTime(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getChangeFeedEndTimeFromHeaders, configuration::getChangeFeedEndTime, exchange);
    }

    public Context getChangeFeedContext(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getChangeFeedContextFromHeaders, configuration::getChangeFeedContext, exchange);
    }

    public boolean getLeaseBlob(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getLeaseBlobFromHeaders, configuration::isLeaseBlob, exchange);
    }

    public Integer getLeaseDurationInSeconds(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getLeaseDurationInSecondsFromHeaders, configuration::getLeaseDurationInSeconds,
                exchange);
    }

    public String getFilePath(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getFilePathFromHeaders, () -> null, exchange);
    }

    public Long getBlockSize(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getBlockSizeFromHeaders, configuration::getBlockSize, exchange);
    }

    public Integer getMaxConcurrency(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getMaxConcurrencyFromHeaders, configuration::getMaxConcurrency, exchange);
    }

    public Long getMaxSingleUploadSize(final Exchange exchange) {
        return getOption(BlobExchangeHeaders::getMaxSingleUploadSizeFromHeaders, configuration::getMaxSingleUploadSize,
                exchange);
    }

    /**
     * Creates ParallelTransferOptions from configuration and exchange headers. Used for upload operations that support
     * chunked parallel uploads.
     */
    public ParallelTransferOptions getUploadParallelTransferOptions(final Exchange exchange) {
        // First check if explicit ParallelTransferOptions was provided via header
        ParallelTransferOptions pto = getParallelTransferOptions(exchange);
        if (pto != null) {
            return pto;
        }

        // Build from individual settings
        Long blockSize = getBlockSize(exchange);
        Integer maxConcurrency = getMaxConcurrency(exchange);
        Long maxSingleUploadSize = getMaxSingleUploadSize(exchange);

        if (blockSize != null || maxConcurrency != null || maxSingleUploadSize != null) {
            pto = new ParallelTransferOptions();
            if (blockSize != null) {
                pto.setBlockSizeLong(blockSize);
            }
            if (maxConcurrency != null) {
                pto.setMaxConcurrency(maxConcurrency);
            }
            if (maxSingleUploadSize != null) {
                pto.setMaxSingleUploadSizeLong(maxSingleUploadSize);
            }
            return pto;
        }

        return null;
    }

    public Map<String, String> getBlobTags(final Exchange exchange) {
        return BlobExchangeHeaders.getBlobTagsFromHeaders(exchange);
    }

    public String getBlobTagFilter(final Exchange exchange) {
        return BlobExchangeHeaders.getBlobTagFilterFromHeaders(exchange);
    }

    public Boolean getBlobLegalHold(final Exchange exchange) {
        return BlobExchangeHeaders.getBlobLegalHoldFromHeaders(exchange);
    }

    public BlobImmutabilityPolicy getBlobImmutabilityPolicy(final Exchange exchange) {
        return BlobExchangeHeaders.getBlobImmutabilityPolicyFromHeaders(exchange);
    }

    public OffsetDateTime getBlobImmutabilityPolicyExpiryTime(final Exchange exchange) {
        return BlobExchangeHeaders.getBlobImmutabilityPolicyExpiryTimeFromHeaders(exchange);
    }

    public BlobImmutabilityPolicyMode getBlobImmutabilityPolicyMode(final Exchange exchange) {
        return BlobExchangeHeaders.getBlobImmutabilityPolicyModeFromHeaders(exchange);
    }

    public RehydratePriority getRehydratePriority(final Exchange exchange) {
        return BlobExchangeHeaders.getRehydratePriorityFromHeaders(exchange);
    }

    public BlobConfiguration getConfiguration() {
        return configuration;
    }

    private <R> R getOption(final Function<Exchange, R> exchangeFn, final Supplier<R> fallbackFn, final Exchange exchange) {
        // we first try to look if our value in exchange otherwise fallback to fallbackFn which could be either a function or constant
        return ObjectHelper.isEmpty(exchange) || ObjectHelper.isEmpty(exchangeFn.apply(exchange))
                ? fallbackFn.get()
                : exchangeFn.apply(exchange);
    }
}
