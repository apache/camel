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
package org.apache.camel.component.file.remote;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.Exchange;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.component.file.GenericFileEndpoint;
import org.apache.camel.component.file.GenericFileExist;
import org.apache.camel.component.file.GenericFilePollingConsumer;
import org.apache.camel.component.file.GenericFileProducer;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Remote file endpoint.
 */
public abstract class RemoteFileEndpoint<T> extends GenericFileEndpoint<T> implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(RemoteFileEndpoint.class);
    private static final String VALID_READ_LOCKS = "none,rename,changed";
    // false and off mean none: the process strategy factories give no read lock for them
    private static final Set<String> ACCEPTED_READ_LOCKS = Set.of("none", "rename", "changed", "false", "off");

    @UriParam(label = "advanced", defaultValue = "3",
              description = "The maximum number of attempts to connect again to the remote server, reconnectDelay apart,"
                            + " after the first attempt failed, each time a connection is needed. So 3 means up to 4"
                            + " attempts, and 0 or less means a single attempt. A login that the server rejects is not"
                            + " retried. Used by the ftp, ftps, sftp and mina-sftp components; the azure-files component"
                            + " ignores it.")
    private int maximumReconnectAttempts = 3;
    @UriParam(label = "advanced", defaultValue = "1000",
              description = "The delay in milliseconds between two attempts to connect to the remote server.",
              javaType = "java.time.Duration")
    private long reconnectDelay = 1000;
    @UriParam(label = "common",
              description = "Whether to disconnect from the remote server right after use: the consumer disconnects"
                            + " after each poll, and the producer after each message it writes. This only closes the"
                            + " current connection: to stop a consumer, stop the consumer or the route instead.")
    private boolean disconnect;
    @UriParam(label = "producer,advanced",
              description = "Whether the producer disconnects from the remote server after the last message of a batch,"
                            + " which is a message whose exchange property CamelBatchComplete is true, such as the last"
                            + " file of a poll of a file consumer. This only closes the current connection.")
    private boolean disconnectOnBatchComplete;
    @UriParam(label = "common,advanced",
              description = "Whether ftp and ftps check that a file exists by listing only that file (true), instead of"
                            + " listing its directory and looking for the file name (false). Some FTP servers do not"
                            + " support listing a file directly. The changed read lock (readLock=changed) also uses this"
                            + " option to get the file information. Enabling it speeds up the check when the directory"
                            + " holds many files. The sftp and mina-sftp components check whether a file exists, also for"
                            + " readLock=changed, with a single request whatever the number of files, so this option makes"
                            + " no difference for them.")
    private boolean fastExistsCheck;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether the consumer downloads the file. When false, the message body is null, but the"
                            + " consumer still creates an exchange with the details of the file, such as its name and"
                            + " size, in the headers.")
    private boolean download = true;
    // re-declares the readLock option of GenericFileEndpoint, to list only the read locks implemented here
    @UriParam(label = "consumer,lock", defaultValue = "none", enums = VALID_READ_LOCKS,
              description = "The read lock strategy, so that the consumer only picks up a file that is not being"
                            + " written (in progress). The consumer waits for the read lock up to readLockTimeout. The"
                            + " strategies are:<p/>"
                            + " - none - no read lock is used.<p/>"
                            + " - changed - uses the length and the modification timestamp of the file to detect whether"
                            + " it is still being written, so files cannot be consumed as fast as with the others. The"
                            + " option readLockCheckInterval sets the time between two checks.<p/>"
                            + " - rename - tries to rename the file, to test whether the consumer can get an exclusive"
                            + " read lock.<p/>"
                            + " The other read locks of the file component (markerFile, fileLock and the idempotent read"
                            + " locks) are not supported, and fail when the consumer is created.")
    private String readLock = "none";
    // re-declares the readLockCheckInterval and readLockTimeout options of GenericFileEndpoint, for their remote defaults
    @UriParam(label = "consumer,lock", defaultValue = "5000",
              description = "The interval in millis between the attempts to acquire the read lock, for the changed and"
                            + " rename read locks. For example, set a higher interval with readLock=changed to cater for"
                            + " slow writes. readLockTimeout must be higher than readLockCheckInterval; as a rule of thumb,"
                            + " make the timeout at least 2 or 3 times the interval, so the read lock has enough time to be"
                            + " acquired before the timeout. The azure-files component also uses it as the upper limit of"
                            + " the timeout of its requests for the metadata of a file, when it is lower than timeout.")
    private long readLockCheckInterval = 5000;
    @UriParam(label = "consumer,lock", defaultValue = "20000",
              description = "The timeout in millis to acquire the read lock, for the changed and rename read locks. When"
                            + " the lock is not granted within the timeout, the file is skipped and tried again on the next"
                            + " poll. 0 or lower waits forever. readLockTimeout must be higher than readLockCheckInterval;"
                            + " as a rule of thumb, make the timeout at least 2 or 3 times the interval, so the read lock"
                            + " has enough time to be acquired before the timeout.")
    private long readLockTimeout = 20000;
    // the numbers in the ids of the health checks of the producers of this endpoint, which are not singletons
    private final Set<Integer> producerHealthCheckNumbers = ConcurrentHashMap.newKeySet();

    protected RemoteFileEndpoint() {
        // ftp must be synchronous as the ftp-client is not thread-safe
        setSynchronous(true);
        // no args constructor for spring bean endpoint configuration
        // for ftp we need to use higher interval/checkout that for files
        setReadLockTimeout(20000);
        setReadLockCheckInterval(5000);
        // explicitly set RemoteFilePollingConsumerPollStrategy otherwise
        // DefaultPollingConsumerPollStrategy is be used
        setPollStrategy(new RemoteFilePollingConsumerPollStrategy());
    }

    protected RemoteFileEndpoint(String uri, RemoteFileComponent<T> component, RemoteFileConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
        // ftp must be synchronous as the ftp-client is not thread-safe
        setSynchronous(true);
        // for ftp we need to use higher interval/checkout that for files
        setReadLockTimeout(20000);
        setReadLockCheckInterval(5000);
        // explicitly set RemoteFilePollingConsumerPollStrategy otherwise
        // DefaultPollingConsumerPollStrategy is be used
        setPollStrategy(new RemoteFilePollingConsumerPollStrategy());
    }

    @Override
    public RemoteFileComponent getComponent() {
        return (RemoteFileComponent) super.getComponent();
    }

    @Override
    public boolean isSingletonProducer() {
        // this producer is stateful because the remote file operations is not
        // thread safe
        return false;
    }

    @Override
    public RemoteFileConfiguration getConfiguration() {
        return (RemoteFileConfiguration) this.configuration;
    }

    @Override
    public String getServiceUrl() {
        return getConfiguration().getProtocol() + ":" + getConfiguration().getHost() + ":" + getConfiguration().getPort();
    }

    @Override
    public String getServiceProtocol() {
        return getConfiguration().getProtocol();
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (getConfiguration().getUsername() != null) {
            return Map.of("username", getConfiguration().getUsername());
        }
        return null;
    }

    @Override
    public Exchange createExchange(GenericFile<T> file) {
        Exchange answer = super.createExchange();
        if (file != null) {
            file.bindToExchange(answer);
        }
        return answer;
    }

    @Override
    public GenericFileProducer<T> createProducer() throws Exception {
        afterPropertiesSet();

        // you cannot use temp file and file exists append
        if (getFileExist() == GenericFileExist.Append && (getTempPrefix() != null || getTempFileName() != null)) {
            throw new IllegalArgumentException("You cannot set both fileExist=Append and tempPrefix/tempFileName options");
        }
        // ensure fileExist and moveExisting is configured correctly if in use
        if (getFileExist() == GenericFileExist.Move && getMoveExisting() == null) {
            throw new IllegalArgumentException("You must configure moveExisting option when fileExist=Move");
        } else if (getMoveExisting() != null && getFileExist() != GenericFileExist.Move) {
            throw new IllegalArgumentException("You must configure fileExist=Move when moveExisting has been set");
        }

        return buildProducer();
    }

    @Override
    public RemoteFileConsumer<T> createConsumer(Processor processor) throws Exception {
        afterPropertiesSet();
        RemoteFileConsumer<T> consumer = buildConsumer(processor);

        if (isDelete() && getMove() != null) {
            throw new IllegalArgumentException("You cannot both set delete=true and move options");
        }

        // the readLock option does not apply when a custom read lock or process strategy is set
        if (getExclusiveReadLockStrategy() == null && getProcessStrategy() == null
                && ObjectHelper.isNotEmpty(getReadLock())) {
            readLockCheck();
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

        if (!getConfiguration().isUseList() && getFileName() == null) {
            throw new IllegalArgumentException(
                    "Endpoint is configured with useList=false, then fileName must be configured also");
        }

        // set max messages per poll
        consumer.setMaxMessagesPerPoll(getMaxMessagesPerPoll());
        consumer.setEagerLimitMaxMessagesPerPoll(isEagerMaxMessagesPerPoll());

        configureConsumer(consumer);
        return consumer;
    }

    /**
     * The lowest number that no started producer of this endpoint uses in the id of its health check.
     */
    int acquireProducerHealthCheckNumber() {
        int number = 1;
        while (!producerHealthCheckNumbers.add(number)) {
            number++;
        }
        return number;
    }

    void releaseProducerHealthCheckNumber(int number) {
        producerHealthCheckNumbers.remove(number);
    }

    /**
     * The remote file components implement only the none, rename and changed read locks. Any other value, such as the
     * markerFile, fileLock and idempotent read locks of the file component, or a misspelled name, would give no read
     * lock at all, so it fails instead.
     */
    private void readLockCheck() {
        String readLock = getReadLock();
        if (!ACCEPTED_READ_LOCKS.contains(readLock)) {
            throw new IllegalArgumentException("ReadLock invalid: " + readLock + ", must be one of: " + VALID_READ_LOCKS);
        }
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
        // should not call configurePollingConsumer when its
        // GenericFilePollingConsumer
        result.setBlockWhenFull(isPollingConsumerBlockWhenFull());
        result.setBlockTimeout(getPollingConsumerBlockTimeout());

        return result;
    }

    /**
     * Validates this endpoint if its configured properly.
     *
     * @throws IllegalArgumentException is thrown if endpoint is invalid configured for its mandatory options
     */
    protected void afterPropertiesSet() {
        RemoteFileConfiguration config = getConfiguration();
        StringHelper.notEmpty(config.getHost(), "host");
        StringHelper.notEmpty(config.getProtocol(), "protocol");

        if (!isSynchronous()) {
            throw new IllegalArgumentException("Using synchronous=false is not supported for camel-ftp");
        }
    }

    @Override
    protected Map<String, Object> getParamsAsMap() {
        Map<String, Object> map = super.getParamsAsMap();
        map.put("fastExistsCheck", fastExistsCheck);
        return map;
    }

    /**
     * Remote File Endpoints, impl this method to create a custom consumer specific to their "protocol" etc.
     *
     * @param  processor the processor
     * @return           the created consumer
     */
    protected abstract RemoteFileConsumer<T> buildConsumer(Processor processor);

    /**
     * Remote File Endpoints, impl this method to create a custom producer specific to their "protocol" etc.
     *
     * @return the created producer
     */
    protected abstract GenericFileProducer<T> buildProducer();

    /**
     * Creates the operations to be used by the consumer or producer.
     *
     * @return           a new created operations
     * @throws Exception is thrown if error creating operations.
     */
    public abstract RemoteFileOperations<T> createRemoteFileOperations() throws Exception;

    /**
     * Returns human readable server information for logging purpose
     */
    public String remoteServerInformation() {
        return ((RemoteFileConfiguration) configuration).remoteServerInformation();
    }

    @Override
    public char getFileSeparator() {
        return '/';
    }

    @Override
    public boolean isAbsolute(String name) {
        return name.startsWith("/");
    }

    public int getMaximumReconnectAttempts() {
        return maximumReconnectAttempts;
    }

    /**
     * The maximum number of attempts to connect again to the remote server, reconnectDelay apart, after the first
     * attempt failed, each time a connection is needed. So 3 means up to 4 attempts, and 0 or less means a single
     * attempt. A login that the server rejects is not retried. Used by the ftp, ftps, sftp and mina-sftp components;
     * the azure-files component ignores it.
     */
    public void setMaximumReconnectAttempts(int maximumReconnectAttempts) {
        this.maximumReconnectAttempts = maximumReconnectAttempts;
    }

    /**
     * The maximum number of attempts to connect each time a connection is needed: the first attempt and
     * maximumReconnectAttempts more, without overflowing.
     */
    public int maximumConnectAttempts() {
        int reconnects = Math.max(0, maximumReconnectAttempts);
        return reconnects == Integer.MAX_VALUE ? reconnects : reconnects + 1;
    }

    public long getReconnectDelay() {
        return reconnectDelay;
    }

    /**
     * The delay in milliseconds between two attempts to connect to the remote server.
     */
    public void setReconnectDelay(long reconnectDelay) {
        this.reconnectDelay = reconnectDelay;
    }

    public boolean isDisconnect() {
        return disconnect;
    }

    /**
     * Whether to disconnect from the remote server right after use: the consumer disconnects after each poll, and the
     * producer after each message it writes. This only closes the current connection: to stop a consumer, stop the
     * consumer or the route instead.
     */
    public void setDisconnect(boolean disconnect) {
        this.disconnect = disconnect;
    }

    public boolean isDisconnectOnBatchComplete() {
        return disconnectOnBatchComplete;
    }

    /**
     * Whether the producer disconnects from the remote server after the last message of a batch, which is a message
     * whose exchange property CamelBatchComplete is true, such as the last file of a poll of a file consumer. This only
     * closes the current connection.
     */
    public void setDisconnectOnBatchComplete(boolean disconnectOnBatchComplete) {
        this.disconnectOnBatchComplete = disconnectOnBatchComplete;
    }

    public boolean isFastExistsCheck() {
        return fastExistsCheck;
    }

    /**
     * Whether ftp and ftps check that a file exists by listing only that file (true), instead of listing its directory
     * and looking for the file name (false). Some FTP servers do not support listing a file directly. The changed read
     * lock (readLock=changed) also uses this option to get the file information. Enabling it speeds up the check when
     * the directory holds many files. The sftp and mina-sftp components check whether a file exists, also for
     * readLock=changed, with a single request whatever the number of files, so this option makes no difference for
     * them.
     */
    public void setFastExistsCheck(boolean fastExistsCheck) {
        this.fastExistsCheck = fastExistsCheck;
    }

    public boolean isDownload() {
        return this.download;
    }

    /**
     * Whether the consumer downloads the file. When false, the message body is null, but the consumer still creates an
     * exchange with the details of the file, such as its name and size, in the headers.
     */
    public void setDownload(boolean download) {
        this.download = download;
    }

    /**
     * The read lock strategy, so that the consumer only picks up a file that is not being written (in progress). The
     * consumer waits for the read lock up to readLockTimeout. The strategies are:&lt;p/&gt; - none - no read lock is
     * used.&lt;p/&gt; - changed - uses the length and the modification timestamp of the file to detect whether it is
     * still being written, so files cannot be consumed as fast as with the others. The option readLockCheckInterval
     * sets the time between two checks.&lt;p/&gt; - rename - tries to rename the file, to test whether the consumer can
     * get an exclusive read lock.&lt;p/&gt; The other read locks of the file component (markerFile, fileLock and the
     * idempotent read locks) are not supported, and fail when the consumer is created.
     */
    @Override
    public void setReadLock(String readLock) {
        super.setReadLock(readLock);
        // the field holds the metadata of the option, the value is read from GenericFileEndpoint
        this.readLock = readLock;
    }

    /**
     * The interval in millis between the attempts to acquire the read lock, for the changed and rename read locks. For
     * example, set a higher interval with readLock=changed to cater for slow writes. readLockTimeout must be higher
     * than readLockCheckInterval; as a rule of thumb, make the timeout at least 2 or 3 times the interval, so the read
     * lock has enough time to be acquired before the timeout. The azure-files component also uses it as the upper limit
     * of the timeout of its requests for the metadata of a file, when it is lower than timeout.
     */
    @Override
    public void setReadLockCheckInterval(long readLockCheckInterval) {
        super.setReadLockCheckInterval(readLockCheckInterval);
        // the field holds the metadata of the option, the value is read from GenericFileEndpoint
        this.readLockCheckInterval = readLockCheckInterval;
    }

    /**
     * The timeout in millis to acquire the read lock, for the changed and rename read locks. When the lock is not
     * granted within the timeout, the file is skipped and tried again on the next poll. 0 or lower waits forever.
     * readLockTimeout must be higher than readLockCheckInterval; as a rule of thumb, make the timeout at least 2 or 3
     * times the interval, so the read lock has enough time to be acquired before the timeout.
     */
    @Override
    public void setReadLockTimeout(long readLockTimeout) {
        super.setReadLockTimeout(readLockTimeout);
        // the field holds the metadata of the option, the value is read from GenericFileEndpoint
        this.readLockTimeout = readLockTimeout;
    }

}
