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
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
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
    private final GenericFileEndpoint<T> endpoint;
    private final GenericFileOperations<T> operations;
    private final GenericFileProcessStrategy<T> processStrategy;
    private ExceptionHandler exceptionHandler;
    private final GenericFile<T> file;
    private final String absoluteFileName;
    private GenericFileKeptDoneFiles.Batch keptDoneFiles;
    private boolean lastOfDoneFile;
    private Map<String, Object> readLockProperties = Map.of();

    public GenericFileOnCompletion(GenericFileEndpoint<T> endpoint, GenericFileOperations<T> operations,
                                   GenericFileProcessStrategy processStrategy, GenericFile<T> file,
                                   String absoluteFileName) {
        this.endpoint = endpoint;
        this.operations = operations;
        this.processStrategy = processStrategy;
        this.file = file;
        this.absoluteFileName = absoluteFileName;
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

    public ExceptionHandler getExceptionHandler() {
        return exceptionHandler;
    }

    public void setExceptionHandler(ExceptionHandler exceptionHandler) {
        this.exceptionHandler = exceptionHandler;
    }

    protected void onCompletion(Exchange exchange) {
        LOG.debug("Done processing file: {} using exchange: {}", file, exchange);

        restoreReadLockProperties(exchange);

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
     * Restores read lock properties captured at poll time when missing on the completing exchange.
     * <p>
     * A completion can be handed over to another exchange (for example by {@code pollEnrich} when the aggregation
     * strategy returns the original exchange) without the read lock properties of the polled exchange, and read lock
     * strategies only release the lock when those properties indicate it was acquired.
     */
    private void restoreReadLockProperties(Exchange exchange) {
        readLockProperties.forEach((k, v) -> {
            if (exchange.getProperty(k) == null) {
                exchange.setProperty(k, v);
            }
        });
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
                String key = absoluteFileName;
                if (endpoint.getIdempotentKey() != null) {
                    key = exchange.getProperty(Exchange.FILE_IDEMPOTENT_KEY, absoluteFileName, String.class);
                }
                if (key != null) {
                    endpoint.getIdempotentRepository().remove(key);
                }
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
            // use the poll-time snapshot so header mutations during routing don't cause key mismatch
            String key = absoluteFileName;
            if (endpoint.getIdempotentKey() != null) {
                key = exchange.getProperty(Exchange.FILE_IDEMPOTENT_KEY, absoluteFileName, String.class);
            }
            // only add to idempotent repository if we could process the file
            if (key != null) {
                // eager = confirm, non-eager = add
                if (endpoint.isIdempotentEager()) {
                    endpoint.getIdempotentRepository().confirm(key);
                } else {
                    endpoint.getIdempotentRepository().add(key);
                }
            }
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
            // use the poll-time snapshot so header mutations during routing don't cause key mismatch
            String key = absoluteFileName;
            if (endpoint.getIdempotentKey() != null) {
                key = exchange.getProperty(Exchange.FILE_IDEMPOTENT_KEY, absoluteFileName, String.class);
            }
            if (key != null) {
                endpoint.getIdempotentRepository().remove(key);
            }
        }

        // only delete done file if moveFailed option is enabled, as otherwise
        // on rollback,
        // we should leave the done file so we can retry
        if (endpoint.getMoveFailed() != null) {
            handleDoneFile(exchange);
        }

        try {
            processStrategy.rollback(operations, endpoint, exchange, file);
        } catch (Exception e) {
            handleException("Error during rollback", exchange, e);
        }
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
