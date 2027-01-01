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

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import com.azure.core.exception.HttpResponseException;
import com.azure.storage.blob.models.BlobStorageException;
import com.azure.storage.file.datalake.DataLakeFileSystemClient;
import com.azure.storage.file.datalake.models.DataLakeStorageException;
import com.azure.storage.file.datalake.models.PathItem;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.component.azure.storage.datalake.client.DataLakeFileClientWrapper;
import org.apache.camel.component.azure.storage.datalake.client.DataLakeFileSystemClientWrapper;
import org.apache.camel.component.azure.storage.datalake.operations.DataLakeFileOperations;
import org.apache.camel.component.azure.storage.datalake.operations.DataLakeFileSystemOperations;
import org.apache.camel.component.azure.storage.datalake.operations.DataLakeOperationResponse;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DataLakeConsumer extends ScheduledBatchPollingConsumer {

    public static final int NOT_FOUND = 404;
    private static final Logger LOG = LoggerFactory.getLogger(DataLakeConsumer.class);

    public DataLakeConsumer(Endpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    @Override
    protected int poll() throws Exception {
        final String fileSystemName = getEndpoint().getConfiguration().getFileSystemName();
        final String fileName = getEndpoint().getConfiguration().getFileName();
        final DataLakeFileSystemClient dataLakeFileSystemClient
                = getEndpoint().getDataLakeServiceClient().getFileSystemClient(fileSystemName);
        int result;

        try {
            Queue<Exchange> exchanges;
            if (ObjectHelper.isNotEmpty(fileName)) {
                final Exchange exchange = createExchangeFromFile(fileName, null, dataLakeFileSystemClient);
                exchanges = new LinkedList<>();
                exchanges.add(exchange);
            } else {
                exchanges = createBatchExchangesFromPath(dataLakeFileSystemClient);
            }
            result = processBatch(CastUtils.cast(exchanges));
        } catch (DataLakeStorageException | BlobStorageException e) {
            if (isNotFound(e)) {
                // the file of the fileName option does not exist (yet)
                result = 0;
            } else {
                throw e;
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Queue<Exchange> createBatchExchangesFromPath(final DataLakeFileSystemClient dataLakeFileSystemClient)
            throws IOException {
        final DataLakeFileSystemClientWrapper fileSystemClientWrapper
                = new DataLakeFileSystemClientWrapper(dataLakeFileSystemClient);
        final DataLakeFileSystemOperations fileSystemOperations
                = new DataLakeFileSystemOperations(getEndpoint().getConfiguration(), fileSystemClientWrapper);

        final List<PathItem> items = (List<PathItem>) fileSystemOperations.listPaths(null).getBody();

        // okay we have some response from azure so lets mark the consumer as ready
        forceConsumerAsReady();

        // only a recursive listing can have files of the same name, which need subdirectories in fileDir
        final boolean recursive = Boolean.TRUE.equals(getEndpoint().getConfiguration().getRecursive());
        final Queue<Exchange> exchanges = new LinkedList<>();
        // the listed files that could not be got, other than those that no longer exist, by name
        final Map<String, Exception> failures = new LinkedHashMap<>();
        for (PathItem pathItem : items) {
            if (!pathItem.isDirectory()) {
                // a failure to get one listed file (access denied by its ACL, a key that cannot decrypt it) does not
                // fail the poll as long as another listed file could be got: the file is skipped, the other listed
                // files are consumed, and a later poll tries it again
                try {
                    final String localName = recursive ? relativeToPath(pathItem.getName()) : null;
                    exchanges.add(createExchangeFromFile(pathItem.getName(), localName, dataLakeFileSystemClient));
                } catch (DataLakeStorageException | BlobStorageException e) {
                    if (isNotFound(e)) {
                        // deleted (for example by another consumer) after it was listed
                        LOG.debug("Skipping file {} as it no longer exists", pathItem.getName());
                    } else {
                        failures.put(pathItem.getName(), e);
                    }
                } catch (Exception e) {
                    failures.put(pathItem.getName(), e);
                }
            }
        }

        if (!failures.isEmpty()) {
            if (exchanges.isEmpty()) {
                // none of the listed files could be got, so this is not about one file (expired credentials, no
                // permission to read files, no connection): the poll fails, and the backoff of the scheduled consumer
                // applies
                final Map.Entry<String, Exception> first = failures.entrySet().iterator().next();
                LOG.warn("None of the listed files of file system {} could be got ({} failed, the first is {}): the poll fails",
                        getEndpoint().getConfiguration().getFileSystemName(), failures.size(), first.getKey());
                rethrow(first.getValue());
            }
            for (Map.Entry<String, Exception> failure : failures.entrySet()) {
                getExceptionHandler().handleException("Error getting file " + failure.getKey() + " from file system "
                                                      + getEndpoint().getConfiguration().getFileSystemName()
                                                      + ". The file is skipped for this poll.",
                        failure.getValue());
            }
        }
        return exchanges;
    }

    /**
     * Whether the exception is the answer of the service to a file that does not exist. Reading a file goes through the
     * blob endpoint ({@code DataLakeFileClient.openInputStream} reads with a {@code BlockBlobClient} and does not
     * translate its exception), so a missing file is a {@link BlobStorageException}, not a
     * {@link DataLakeStorageException}.
     */
    private static boolean isNotFound(final HttpResponseException e) {
        return e instanceof DataLakeStorageException d && NOT_FOUND == d.getStatusCode()
                || e instanceof BlobStorageException b && NOT_FOUND == b.getStatusCode();
    }

    private static void rethrow(final Exception e) throws IOException {
        if (e instanceof IOException ioe) {
            throw ioe;
        }
        if (e instanceof RuntimeException re) {
            throw re;
        }
        throw new IOException(e);
    }

    /**
     * The name of a listed file relative to the path option, or the full name when the path option is not set.
     */
    private String relativeToPath(final String fileName) {
        final String path = FileUtil
                .stripTrailingSeparator(FileUtil.stripLeadingSeparator(getEndpoint().getConfiguration().getPath()));
        return ObjectHelper.isNotEmpty(path) && fileName.startsWith(path + "/")
                ? fileName.substring(path.length() + 1) : fileName;
    }

    /**
     * @param fileName  the path of the file in the file system
     * @param localName the name of the local file relative to fileDir, or null to use the last segment of fileName
     */
    private Exchange createExchangeFromFile(
            final String fileName, final String localName, final DataLakeFileSystemClient dataLakeFileSystemClient)
            throws IOException {
        final DataLakeFileClientWrapper clientWrapper
                = new DataLakeFileClientWrapper(dataLakeFileSystemClient.getFileClient(fileName));
        final DataLakeFileOperations operations = new DataLakeFileOperations(getEndpoint().getConfiguration(), clientWrapper);
        final Exchange exchange = createExchange(true);

        DataLakeOperationResponse response;

        if (ObjectHelper.isNotEmpty(getEndpoint().getConfiguration().getFileDir())) {
            response = localName != null
                    ? operations.downloadToFile(exchange, localName) : operations.downloadToFile(exchange);
        } else {
            response = operations.getFile(exchange);
        }

        getEndpoint().setResponseOnExchange(response, exchange);

        exchange.getIn().setHeader(DataLakeConstants.FILE_NAME, fileName);
        // the file system the file comes from, which names the CloudEvent source. It is not the FILESYSTEM_NAME header,
        // as that header overrides the file system of a producer, which would then write to this file system
        exchange.getIn().setHeader(DataLakeConstants.CONSUMED_FILE_SYSTEM_NAME,
                getEndpoint().getConfiguration().getFileSystemName());
        return exchange;
    }

    @Override
    public DataLakeEndpoint getEndpoint() {
        return (DataLakeEndpoint) super.getEndpoint();
    }

    @Override
    public int processBatch(Queue<Object> exchanges) {
        final int total = exchanges.size();

        for (int i = 0; i < total && isBatchAllowed(); i++) {
            final Exchange exchange = ObjectHelper.cast(Exchange.class, exchanges.poll());

            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, i);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, i == total - 1);

            pendingExchanges = total - i - 1;

            // the file the exchange was created from, as the route may change the header
            final String fileName = exchange.getIn().getHeader(DataLakeConstants.FILE_NAME, String.class);

            exchange.getExchangeExtension().addOnCompletion(new Synchronization() {
                @Override
                public void onComplete(Exchange exchange) {
                    processCommit(exchange, fileName);
                }

                @Override
                public void onFailure(Exchange exchange) {
                    processRollback(exchange);
                }
            });
            // use default consumer callback
            AsyncCallback cb = defaultConsumerCallback(exchange, true);
            getAsyncProcessor().process(exchange, cb);
        }

        return total;
    }

    /**
     * Deletes the file the exchange was created from, when deleteAfterRead is enabled.
     *
     * @param exchange the completed exchange
     * @param fileName the name of the file in the file system, the exchange was created from
     */
    protected void processCommit(Exchange exchange, String fileName) {
        if (!getEndpoint().getConfiguration().isDeleteAfterRead() || fileName == null) {
            return;
        }
        final String fileSystemName = getEndpoint().getConfiguration().getFileSystemName();
        try {
            LOG.trace("Deleting file {} from file system {}...", fileName, fileSystemName);
            final DataLakeFileClientWrapper clientWrapper = new DataLakeFileClientWrapper(
                    getEndpoint().getDataLakeServiceClient().getFileSystemClient(fileSystemName).getFileClient(fileName));
            clientWrapper.delete(null, null);
            LOG.trace("Deleted file {} from file system {}", fileName, fileSystemName);
        } catch (DataLakeStorageException e) {
            if (NOT_FOUND == e.getStatusCode()) {
                // already deleted, for example by another consumer
                LOG.debug("File {} to delete no longer exists in file system {}", fileName, fileSystemName);
            } else {
                getExceptionHandler().handleException(
                        "Error deleting file " + fileName + " from file system " + fileSystemName, exchange, e);
            }
        } catch (Exception e) {
            getExceptionHandler().handleException(
                    "Error deleting file " + fileName + " from file system " + fileSystemName, exchange, e);
        }
    }

    protected void processRollback(Exchange exchange) {
        final Exception cause = exchange.getException();
        if (cause != null) {
            getExceptionHandler().handleException(
                    "Error during processing exchange. Will attempt to process the message on next poll.", exchange, cause);
        }
    }
}
