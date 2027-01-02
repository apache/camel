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
package org.apache.camel.component.file;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.RollbackExchangeException;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * On completion strategy that performs the required work after the {@link Exchange} has been processed.
 * <p>
 * The work is for example to move the processed file into a backup folder, delete the file or in case of processing
 * failure do a rollback.
 */
public class GenericFileOnCompletion<T> implements Synchronization {

    private static final Logger LOG = LoggerFactory.getLogger(GenericFileOnCompletion.class);
    // the headers that the remote file components set when they retrieve a file, and that are needed to release it: the
    // local work file (localWorkDirectory), and the download stream (streamDownload), where camel-smb has its own header.
    // The names of the stream headers are RemoteFileComponent.REMOTE_FILE_INPUT_STREAM (camel-ftp-common) and
    // SmbComponent.SMB_FILE_INPUT_STREAM (camel-smb), which this module cannot depend on: a component with another header
    // for its stream must be added here
    private static final List<String> RETRIEVED_FILE_HEADERS = List.of(
            FileConstants.FILE_LOCAL_WORK_PATH, "CamelRemoteFileInputStream", "CamelSmbFileInputStream");
    private final GenericFileEndpoint<T> endpoint;
    private final GenericFileOperations<T> operations;
    private final GenericFileProcessStrategy<T> processStrategy;
    private ExceptionHandler exceptionHandler;
    private final GenericFile<T> file;
    private final String absoluteFileName;
    private GenericFileKeptDoneFiles.Batch keptDoneFiles;
    private boolean lastOfDoneFile;
    private Map<String, Object> readLockProperties = Map.of();
    private String idempotentKey;
    // null when created by a custom consumer, and then the headers of the message are used as they are
    private Map<String, Object> retrievedFileHeaders;

    public GenericFileOnCompletion(GenericFileEndpoint<T> endpoint, GenericFileOperations<T> operations,
                                   GenericFileProcessStrategy processStrategy, GenericFile<T> file,
                                   String absoluteFileName) {
        this.endpoint = endpoint;
        this.operations = operations;
        this.processStrategy = processStrategy;
        this.file = file;
        this.absoluteFileName = absoluteFileName;
        this.idempotentKey = absoluteFileName;
        this.exceptionHandler = endpoint.getOnCompletionExceptionHandler();
        if (this.exceptionHandler == null) {
            this.exceptionHandler = new LoggingExceptionHandler(endpoint.getCamelContext(), getClass());
        }
    }

    @Override
    public void onComplete(Exchange exchange) {
        onCompletion(exchange);
    }

    @Override
    public void onFailure(Exchange exchange) {
        onCompletion(exchange);
    }

    /**
     * The done files kept for the files the poll left, as the files of the poll of this file see them, when the
     * endpoint uses a done file with a fixed name; <code>null</code> otherwise.
     */
    void setKeptDoneFiles(GenericFileKeptDoneFiles.Batch keptDoneFiles) {
        this.keptDoneFiles = keptDoneFiles;
    }

    /**
     * Whether the file is the last of its done file with a fixed name among the files of its poll (with
     * {@code recursive=true} one per directory), which then deletes the done file, unless it is kept.
     */
    void setLastOfDoneFile(boolean lastOfDoneFile) {
        this.lastOfDoneFile = lastOfDoneFile;
    }

    /**
     * The properties of the read lock that the polled exchange acquired for the file.
     */
    void setReadLockProperties(Map<String, Object> readLockProperties) {
        this.readLockProperties = readLockProperties;
    }

    /**
     * The idempotent key of the file, evaluated when it was polled. It is kept here and not read from the exchange, as
     * the completion can be handed over to another exchange (such as by pollEnrich), which does not have the key, or
     * has the key of another file. The default is the absolute path of the file.
     */
    void setIdempotentKey(String idempotentKey) {
        this.idempotentKey = idempotentKey;
    }

    /**
     * Keeps the headers of the polled message that are needed to release the retrieved file. They are not read from the
     * message when the file is completed, as the route can remove them, and the completion can be handed over to
     * another exchange (such as by pollEnrich), which does not have them, or has those of another file.
     */
    void setRetrievedFileHeaders(Message message) {
        this.retrievedFileHeaders = retrievedFileHeaders(message);
    }

    public ExceptionHandler getExceptionHandler() {
        return exceptionHandler;
    }

    public void setExceptionHandler(ExceptionHandler exceptionHandler) {
        this.exceptionHandler = exceptionHandler;
    }

    protected void onCompletion(Exchange exchange) {
        LOG.debug("Done processing file: {} using exchange: {}", file, exchange);

        // the completion can be handed over to another exchange (such as by pollEnrich) without the properties of the
        // read lock, which are needed to release it; the exchange can also have those of an earlier file with the same path
        readLockProperties.forEach(exchange::setProperty);

        if (retrievedFileHeaders == null) {
            completeFile(exchange);
            return;
        }
        Message message = exchange.getIn();
        Map<String, Object> previous = null;
        try {
            previous = retrievedFileHeaders(message);
            Map<String, Object> headers = new HashMap<>(retrievedFileHeaders);
            if (previous.containsKey(FileConstants.FILE_LOCAL_WORK_PATH)
                    && previous.get(FileConstants.FILE_LOCAL_WORK_PATH) == null) {
                // a file producer has moved the local work file, so a file with that path is no longer ours to delete.
                // The header does not tell which file was moved: when it was the one of another file (such as of a
                // pollEnrich in the route), our local work file is left behind, which is better than to delete a file
                // that the route has written to the same path
                headers.remove(FileConstants.FILE_LOCAL_WORK_PATH);
            }
            replaceRetrievedFileHeaders(message, headers);
        } catch (Exception e) {
            // a message can load its headers when they are read, and fail: the file must be completed anyway
            handleException("Error preparing to release the retrieved file: " + file, exchange, e);
        }
        try {
            completeFile(exchange);
        } finally {
            // the result of the route keeps its own headers
            if (previous != null) {
                replaceRetrievedFileHeaders(message, previous);
            }
        }
    }

    private static Map<String, Object> retrievedFileHeaders(Message message) {
        Map<String, Object> answer = new HashMap<>();
        for (String name : RETRIEVED_FILE_HEADERS) {
            if (message.getHeaders().containsKey(name)) {
                answer.put(name, message.getHeader(name));
            }
        }
        return answer;
    }

    /**
     * Sets the headers, and removes those without a value, so the resources of another file are not released.
     */
    private static void replaceRetrievedFileHeaders(Message message, Map<String, Object> headers) {
        for (String name : RETRIEVED_FILE_HEADERS) {
            if (headers.containsKey(name)) {
                message.setHeader(name, headers.get(name));
            } else {
                message.removeHeader(name);
            }
        }
    }

    private void completeFile(Exchange exchange) {
        // with preMove the file is no longer where it is polled from, so roll back, as moveFailed can move it back
        if (endpoint.getPreMove() == null && exchange.getException() != null
                && isCutOffByRouteStop(exchange, exchange.getException(), Collections.newSetFromMap(new IdentityHashMap<>()))) {
            releaseCutOff(exchange);
            return;
        }

        // commit or rollback
        boolean committed = false;
        try {
            boolean failed = exchange.isFailed();
            if (!failed) {
                // commit the file strategy if there was no failure or already
                // handled by the DeadLetterChannel
                processStrategyCommit(processStrategy, exchange, file);
                committed = true;
            }
            // if we failed, then it will be handled by the rollback in the
            // finally block below
        } finally {
            if (!committed) {
                processStrategyRollback(processStrategy, exchange, file);
            }

            // remove file from the in progress list as its no longer in
            // progress
            // use the original file name that was used to add it to the
            // repository
            // as the name can be different when using preMove option
            endpoint.getInProgressRepository().remove(absoluteFileName);
        }
    }

    /**
     * Releases the file of an exchange that was cut off by a route stop, so it stays in place to be polled again.
     */
    private void releaseCutOff(Exchange exchange) {
        // the error handler does not always log a cut-off, and does not know the file
        LOG.warn("File: {} is not moved or deleted, as its exchange was cut off by a route stop: {}", file,
                exchange.getException().toString());
        if (keptDoneFiles != null) {
            // the last file of the poll may complete after this one, and must not delete the done file this one needs
            keptDoneFiles.keep(endpoint.createDoneFileName(absoluteFileName));
        }
        abort(exchange);
    }

    /**
     * Whether the exchange was cut off as its route, or the CamelContext, is being stopped, and nothing else failed: a
     * suppressed exception that is not a cut-off is a failure, such as of another branch of a parallel multicast. A
     * step that is interrupted while the route is being stopped is cut off too, otherwise an interruption is a failure.
     *
     * @param seen the exceptions checked so far, as a suppressed exception can have the exception it is added to as its
     *             cause
     */
    private static boolean isCutOffByRouteStop(Exchange exchange, Throwable exception, Set<Throwable> seen) {
        boolean cutOff = false;
        for (Throwable cause : ObjectHelper.createExceptionIterable(exception)) {
            cutOff |= cause instanceof RouteStoppingException
                    || cause instanceof InterruptedException && ExchangeHelper.isRouteStopping(exchange);
            if (seen.add(cause)) {
                for (Throwable suppressed : cause.getSuppressed()) {
                    if (!isCutOffByRouteStop(exchange, suppressed, seen)) {
                        return false;
                    }
                }
            }
        }
        return cutOff;
    }

    /**
     * Gives up the file without a commit or rollback, and makes it available to be polled again, as
     * {@link GenericFileConsumer} does for a file it cannot begin to process: either the file was polled but cannot be
     * handed to anyone, so it was never started, or a route stop cut off its exchange. Unlike a rollback, the file is
     * not moved by the moveFailed option.
     *
     * @param exchange the exchange of the file
     */
    void abort(Exchange exchange) {
        LOG.debug("Aborting file: {} using exchange: {}", file, exchange);
        try {
            processStrategy.abort(operations, endpoint, exchange, file);
        } catch (Exception e) {
            handleException("Error during abort", exchange, e);
        } finally {
            endpoint.getInProgressRepository().remove(absoluteFileName);
            if (Boolean.TRUE.equals(endpoint.isIdempotent()) && endpoint.isIdempotentEager()
                    && endpoint.getIdempotentRepository() != null) {
                endpoint.getIdempotentRepository().remove(idempotentKey);
            }
        }
    }

    /**
     * Strategy when the file was processed and a commit should be executed.
     *
     * @param processStrategy the strategy to perform the commit
     * @param exchange        the exchange
     * @param file            the file processed
     */
    protected void processStrategyCommit(
            GenericFileProcessStrategy<T> processStrategy, Exchange exchange, GenericFile<T> file) {
        if (Boolean.TRUE.equals(endpoint.isIdempotent())) {
            // only add to idempotent repository if we could process the file
            // eager = confirm, non-eager = add
            if (endpoint.isIdempotentEager()) {
                endpoint.getIdempotentRepository().confirm(idempotentKey);
            } else {
                endpoint.getIdempotentRepository().add(idempotentKey);
            }
        }

        if (!releaseBeforeDoneFile(processStrategy, exchange, file, "Error during commit")) {
            return;
        }
        handleDoneFile(exchange);

        try {
            LOG.trace("Commit file strategy: {} for file: {}", processStrategy, file);
            processStrategy.commit(operations, endpoint, exchange, file);
        } catch (Exception e) {
            handleException("Error during commit", exchange, e);
        }
    }

    /**
     * Strategy when the file was not processed and a rollback should be executed.
     *
     * @param processStrategy the strategy to perform the commit
     * @param exchange        the exchange
     * @param file            the file processed
     */
    protected void processStrategyRollback(
            GenericFileProcessStrategy<T> processStrategy, Exchange exchange, GenericFile<T> file) {

        if (LOG.isWarnEnabled()) {
            // say why the file is rolled back: the error handler has not always logged the exception
            // (such as an exception from a doTry that no doCatch matches, or with noErrorHandler)
            Exception cause = exchange.getException();
            if (cause == null) {
                LOG.warn("Rollback file strategy: {} for file: {}", processStrategy, file);
            } else if (ObjectHelper.getException(RollbackExchangeException.class, cause) != null) {
                // do not log stack trace for intended rollbacks
                LOG.warn("Rollback file strategy: {} for file: {} due to: {}", processStrategy, file, cause.toString());
            } else {
                LOG.warn("Rollback file strategy: {} for file: {} due to: {}", processStrategy, file, cause.toString(),
                        cause);
            }
        }

        if (Boolean.TRUE.equals(endpoint.isIdempotent())) {
            endpoint.getIdempotentRepository().remove(idempotentKey);
        }

        // only delete done file if moveFailed option is enabled, as otherwise
        // on rollback,
        // we should leave the done file so we can retry
        if (endpoint.getMoveFailed() != null) {
            if (!releaseBeforeDoneFile(processStrategy, exchange, file, "Error during rollback")) {
                return;
            }
            handleDoneFile(exchange);
        }

        try {
            processStrategy.rollback(operations, endpoint, exchange, file);
        } catch (Exception e) {
            handleException("Error during rollback", exchange, e);
        }
    }

    /**
     * Releases the retrieved file before its done file is deleted, as the release of a streamed download can tell that
     * the download failed. The file and its done file then stay, to be polled again (with preMove only the file stays).
     *
     * @return <code>false</code> when the release failed: the failure is reported, and the file is given up, so it must
     *         not be committed or rolled back
     */
    private boolean releaseBeforeDoneFile(
            GenericFileProcessStrategy<T> processStrategy, Exchange exchange, GenericFile<T> file, String message) {
        if (endpoint.getDoneFileName() == null || endpoint.isNoop()) {
            return true;
        }
        // with preMove the file is no longer where it is polled from, so its done file is not needed any more
        boolean keep = endpoint.getPreMove() == null;
        try {
            operations.releaseRetrievedFileResources(exchange);
            return true;
        } catch (Exception e) {
            if (keep && keptDoneFiles != null) {
                // the last file of the poll may complete after this one, and must not delete the done file this one needs
                keptDoneFiles.keep(endpoint.createDoneFileName(absoluteFileName));
            }
            handleException(message + (keep ? ". The file and its done file are" : ". The file is") + " left in place: " + file,
                    exchange, e);
        }
        try {
            // a commit or rollback would release the file again, which can succeed as the stream is then already closed,
            // and so would move or delete the file
            processStrategy.abort(operations, endpoint, exchange, file);
        } catch (Exception e) {
            handleException("Error during abort", exchange, e);
        }
        if (!keep) {
            handleDoneFile(exchange);
        }
        return false;
    }

    protected void handleDoneFile(Exchange exchange) {
        // must be last in batch to delete the done file name, or with a done file with a fixed name the last file of that
        // done file in the batch (with recursive=true each directory has its own done file)
        // delete done file if used (and not noop=true)
        boolean complete = keptDoneFiles != null
                ? lastOfDoneFile : exchange.getProperty(ExchangePropertyKey.BATCH_COMPLETE, false, Boolean.class);
        if (endpoint.getDoneFileName() != null && !endpoint.isNoop()) {
            // done file must be in same path as the original input file
            String doneFileName = endpoint.createDoneFileName(absoluteFileName);
            StringHelper.notEmpty(doneFileName, "doneFileName", endpoint);
            // a done file with a fixed name is kept while the poll left files for the next one (beyond
            // maxMessagesPerPoll, or not started)
            if (complete && keptDoneFiles != null && keptDoneFiles.isKept(doneFileName)) {
                LOG.trace("Done file: {} is kept for the files left by this poll", doneFileName);
                complete = false;
            }
            // we should delete the dynamic done file
            if (endpoint.getDoneFileName().contains("{file:name") || complete) {
                try {
                    // delete done file
                    boolean deleted = operations.deleteFile(doneFileName);
                    LOG.trace("Done file: {} was deleted: {}", doneFileName, deleted);
                    if (!deleted) {
                        LOG.warn("Done file: {} could not be deleted", doneFileName);
                    }
                } catch (Exception e) {
                    handleException("Error deleting done file: " + doneFileName, exchange, e);
                }
            }
        }
    }

    protected void handleException(String message, Exchange exchange, Throwable t) {
        Throwable newt = (t == null) ? new IllegalArgumentException("Handling [null] exception") : t;
        getExceptionHandler().handleException(message, exchange, newt);
    }

    @Override
    public String toString() {
        return "GenericFileOnCompletion";
    }
}
