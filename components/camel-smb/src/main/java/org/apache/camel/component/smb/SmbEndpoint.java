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
package org.apache.camel.component.smb;

import java.util.Arrays;
import java.util.Map;

import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import org.apache.camel.Category;
import org.apache.camel.Exchange;
import org.apache.camel.FailedToCreateProducerException;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.component.file.GenericFileConfiguration;
import org.apache.camel.component.file.GenericFileConsumer;
import org.apache.camel.component.file.GenericFileEndpoint;
import org.apache.camel.component.file.GenericFileOperations;
import org.apache.camel.component.file.GenericFilePollingConsumer;
import org.apache.camel.component.file.GenericFileProcessStrategy;
import org.apache.camel.component.file.GenericFileProducer;
import org.apache.camel.component.file.strategy.FileMoveExistingStrategy;
import org.apache.camel.component.smb.strategy.SmbProcessStrategyFactory;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Read and write files to Server Message Block (SMB) file shares.
 */
@UriEndpoint(firstVersion = "4.3.0", scheme = "smb", title = "SMB", syntax = "smb:hostname:port/shareName/path",
             headersClass = SmbConstants.class, category = { Category.FILE })
@Metadata(excludeProperties = "appendChars,readLockMarkerFile,readLockIdempotentReleaseAsync,readLockIdempotentReleaseAsyncPoolSize,"
                              + "readLockIdempotentReleaseDelay,readLockIdempotentReleaseExecutorService,"
                              + "readLockDeleteOrphanLockFiles,readLockRemoveOnCommit,readLockRemoveOnRollback,"
                              + "directoryMustExist,extendedAttributes,probeContentType,"
                              + "startingDirectoryMustHaveAccess,chmodDirectory,forceWrites,"
                              + "synchronous")
@BodyTypes(consumerOut = @BodyType(value = Carrier.FILE, dependsOn = "preMove",
                                   byOption = {
                                           @BodyType.When(option = "streamDownload", value = "true", carriers = Carrier.STREAM),
                                           @BodyType.When(option = "download", value = "false", carriers = Carrier.NULL) },
                                   description = "The file as read: an SmbFile, which converts to text, bytes or a stream; a"
                                                 + " stream with streamDownload; with preMove its content, a byte array (a stream with"
                                                 + " streamDownload)"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  byOption = @BodyType.When(option = "allowNullBody", value = "true",
                                                            carriers = {
                                                                    Carrier.NULL, Carrier.TEXT, Carrier.BYTES,
                                                                    Carrier.STREAM, Carrier.FILE }),
                                  description = "What converts to an InputStream: text, bytes, a stream or a file. A Map or"
                                                + " a List fails: marshal it first"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class SmbEndpoint extends GenericFileEndpoint<FileIdBothDirectoryInformation> implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(SmbEndpoint.class);
    private static final String VALID_READ_LOCKS = "none,rename,changed";

    @UriParam
    private SmbConfiguration configuration;
    // re-declares the readLock option of GenericFileEndpoint, to list only the read locks implemented by smb
    @UriParam(label = "consumer,lock", defaultValue = "none", enums = VALID_READ_LOCKS,
              description = "Used by the consumer to only pick up a file that is not being written, by first getting an"
                            + " exclusive read lock on it. The supported read locks are:<p>"
                            + " - none - No read lock is used.<p>"
                            + " - changed - Lists the file every readLockCheckInterval, and gets the lock once its length and"
                            + " change time are the same as at the previous check (or, with readLockMinAge, once the file is"
                            + " older than that) and it has at least readLockMinLength bytes. It waits up to readLockTimeout,"
                            + " so it cannot consume files as fast as the others.<p>"
                            + " - rename - Renames the file, and back, to test whether it can get the lock. When the server"
                            + " refuses the rename (for example a sharing violation, as the file is still open by its writer),"
                            + " it tries again every readLockCheckInterval, up to readLockTimeout; then the file is skipped and"
                            + " tried again on the next poll.<p>"
                            + " The other read locks of the file component (markerFile, fileLock and the idempotent read"
                            + " locks) are not supported, and fail when the consumer is created.")
    private String readLock = "none";

    protected SmbEndpoint(String uri, SmbComponent component, SmbConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public boolean isSingletonProducer() {
        // this producer is stateful because the smb file operations is not
        // thread safe
        return false;
    }

    @Override
    public String getScheme() {
        return "smb";
    }

    @Override
    public char getFileSeparator() {
        return '/';
    }

    @Override
    public boolean isAbsolute(String name) {
        return name.startsWith("/");
    }

    @Override
    protected GenericFileProcessStrategy<FileIdBothDirectoryInformation> createGenericFileStrategy() {
        return new SmbProcessStrategyFactory().createGenericFileProcessStrategy(getCamelContext(), getParamsAsMap());
    }

    @Override
    public GenericFileProducer<FileIdBothDirectoryInformation> createProducer() throws Exception {
        try {
            if (this.getMoveExistingFileStrategy() == null) {
                this.setMoveExistingFileStrategy(createDefaultFtpMoveExistingFileStrategy());
            }
            return new SmbProducer(this, createOperations());
        } catch (Exception e) {
            throw new FailedToCreateProducerException(this, e);
        }
    }

    @Override
    public String getServiceUrl() {
        return configuration.getProtocol() + ":" + configuration.getHostname() + ":" + configuration.getPort();
    }

    @Override
    public String getServiceProtocol() {
        return configuration.getProtocol();
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (configuration.getUsername() != null) {
            return Map.of("username", configuration.getUsername());
        }
        return null;
    }

    @Override
    public SmbConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Default Existing File Move Strategy
     *
     * @return the default implementation for SMB components
     */
    private FileMoveExistingStrategy createDefaultFtpMoveExistingFileStrategy() {
        return new SmbDefaultMoveExistingFileStrategy();
    }

    @Override
    public GenericFileConsumer<FileIdBothDirectoryInformation> createConsumer(Processor processor) throws Exception {
        if (isDelete() && getMove() != null) {
            throw new IllegalArgumentException("You cannot set both delete=true and move options");
        }

        // if noop=true then idempotent should also be configured
        if (isNoop() && !isIdempotentSet()) {
            LOG.info("Endpoint is configured with noop=true so forcing endpoint to be idempotent as well");
            setIdempotent(true);
        }

        // if idempotent and no repository set then create a default one
        if (isIdempotentSet() && Boolean.TRUE.equals(isIdempotent()) && idempotentRepository == null) {
            LOG.info("Using default memory based idempotent repository with cache max size: {}", DEFAULT_IDEMPOTENT_CACHE_SIZE);
            idempotentRepository = MemoryIdempotentRepository.memoryIdempotentRepository(DEFAULT_IDEMPOTENT_CACHE_SIZE);
        }
        warnIfIdempotentOptionsUnused();
        warnIfConsumerOptionsConflict();

        if (ObjectHelper.isNotEmpty(getReadLock())) {
            readLockCheck();
        }

        SmbConsumer consumer = new SmbConsumer(
                this, processor, createOperations(),
                processStrategy != null ? processStrategy : createGenericFileStrategy());
        // set max messages per poll
        consumer.setMaxMessagesPerPoll(this.getMaxMessagesPerPoll());
        consumer.setEagerLimitMaxMessagesPerPoll(this.isEagerMaxMessagesPerPoll());

        configureConsumer(consumer);
        return consumer;
    }

    private void readLockCheck() {
        // check if it's valid
        String[] arr = VALID_READ_LOCKS.split(",");
        boolean matched = Arrays.stream(arr).anyMatch(n -> n.equals(getReadLock()));
        if (!matched) {
            throw new IllegalArgumentException("ReadLock invalid: " + getReadLock() + ", must be one of: " + VALID_READ_LOCKS);
        }
    }

    public GenericFileOperations<FileIdBothDirectoryInformation> createOperations() {
        SmbOperations operations = new SmbOperations(configuration);
        operations.setEndpoint(this);
        return operations;
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        if (maxMessagesPerPoll > 1) {
            throw new IllegalArgumentException(
                    "The option maxMessagesPerPoll is not supported for polling consumer (such as when using poll or pollEnrich EIP)");
        }

        if (LOG.isDebugEnabled()) {
            LOG.debug("Creating GenericFilePollingConsumer with queueSize: {} blockWhenFull: {} blockTimeout: {}",
                    getPollingConsumerQueueSize(), isPollingConsumerBlockWhenFull(),
                    getPollingConsumerBlockTimeout());
        }
        GenericFilePollingConsumer result = new GenericFilePollingConsumer(this);
        result.setBlockWhenFull(isPollingConsumerBlockWhenFull());
        result.setBlockTimeout(getPollingConsumerBlockTimeout());
        return result;
    }

    @Override
    public void setConfiguration(GenericFileConfiguration configuration) {
        if (configuration == null) {
            throw new IllegalArgumentException("SmbConfiguration expected");
        }
        this.configuration = (SmbConfiguration) configuration;
        super.setConfiguration(configuration);
    }

    @Override
    public Exchange createExchange(GenericFile<FileIdBothDirectoryInformation> file) {
        Exchange answer = super.createExchange();
        if (file != null) {
            file.bindToExchange(answer);
        }
        return answer;
    }

    /**
     * Used by the consumer to only pick up a file that is not being written, by first getting an exclusive read lock on
     * it. The supported read locks are:&lt;p&gt; - none - No read lock is used.&lt;p&gt; - changed - Lists the file
     * every readLockCheckInterval, and gets the lock once its length and change time are the same as at the previous
     * check (or, with readLockMinAge, once the file is older than that) and it has at least readLockMinLength bytes. It
     * waits up to readLockTimeout, so it cannot consume files as fast as the others.&lt;p&gt; - rename - Renames the
     * file, and back, to test whether it can get the lock. When the server refuses the rename (for example a sharing
     * violation, as the file is still open by its writer), it tries again every readLockCheckInterval, up to
     * readLockTimeout; then the file is skipped and tried again on the next poll.&lt;p&gt; The other read locks of the
     * file component (markerFile, fileLock and the idempotent read locks) are not supported, and fail when the consumer
     * is created.
     */
    @Override
    public void setReadLock(String readLock) {
        super.setReadLock(readLock);
        // the field holds the metadata of the option, the value is read from GenericFileEndpoint
        this.readLock = readLock;
    }
}
