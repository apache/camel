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

import java.net.UnknownHostException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.FailedToCreateConsumerException;
import org.apache.camel.FailedToCreateProducerException;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Processor;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.file.GenericFileConfiguration;
import org.apache.camel.component.file.GenericFileProcessStrategy;
import org.apache.camel.component.file.GenericFileProducer;
import org.apache.camel.component.file.remote.RemoteFileConfiguration.PathSeparator;
import org.apache.camel.component.file.remote.strategy.FtpProcessStrategyFactory;
import org.apache.camel.component.file.strategy.FileMoveExistingStrategy;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.ClassResolver;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.util.ObjectHelper;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPClientConfig;
import org.apache.commons.net.ftp.FTPFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Upload files to and download files from FTP servers.
 */
@UriEndpoint(firstVersion = "1.1.0", scheme = "ftp", extendsScheme = "file", title = "FTP",
             syntax = "ftp:host:port/directoryName", alternativeSyntax = "ftp:username:password@host:port/directoryName",
             category = { Category.FILE }, headersClass = FtpConstants.class)
@Metadata(excludeProperties = "appendChars,readLockMarkerFile,readLockIdempotentReleaseAsync,readLockIdempotentReleaseAsyncPoolSize,"
                              + "readLockIdempotentReleaseDelay,readLockIdempotentReleaseExecutorService,"
                              + "readLockDeleteOrphanLockFiles,readLockRemoveOnCommit,readLockRemoveOnRollback,"
                              + "directoryMustExist,extendedAttributes,probeContentType,startingDirectoryMustExist,"
                              + "startingDirectoryMustHaveAccess,chmodDirectory,forceWrites,copyAndDeleteOnRenameFail,"
                              + "renameUsingCopy,synchronous")
@ManagedResource(description = "Managed FtpEndpoint")
@BodyTypes(consumerOut = @BodyType(value = Carrier.FILE, dependsOn = "preMove",
                                   byOption = {
                                           @BodyType.When(option = "streamDownload", value = "true", carriers = Carrier.STREAM),
                                           @BodyType.When(option = "download", value = "false", carriers = Carrier.NULL) },
                                   description = "The file as read: a RemoteFile, which converts to text, bytes or a stream; a"
                                                 + " stream with streamDownload; with preMove its content, a byte array"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  byOption = @BodyType.When(option = "allowNullBody", value = "true",
                                                            carriers = {
                                                                    Carrier.NULL, Carrier.TEXT, Carrier.BYTES,
                                                                    Carrier.STREAM, Carrier.FILE }),
                                  description = "What converts to an InputStream: text, bytes, a stream or a file. A Map or"
                                                + " a List fails: marshal it first"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class FtpEndpoint<T extends FTPFile> extends RemoteFileEndpoint<FTPFile> {

    private static final Logger LOG = LoggerFactory.getLogger(FtpEndpoint.class);

    protected int soTimeout;
    protected int dataTimeout;
    // the active mode settings, which FtpOperations applies after each connect
    private int activeMinPort;
    private int activeMaxPort;
    private String activeExternalIPAddress;
    private String reportActiveExternalIPAddress;

    @UriParam
    protected FtpConfiguration configuration;
    @UriParam(label = "advanced",
              description = "A custom FTPClientConfig (Apache Commons Net) for the FTP client, which configures how the"
                            + " client parses directory listings, such as the system type, the date formats, the time"
                            + " zone and the language of the server.")
    protected FTPClientConfig ftpClientConfig;
    @UriParam(label = "advanced", prefix = "ftpClientConfig.", multiValue = true,
              description = "Properties to set on the FTPClientConfig, by the names of its setters, such as"
                            + " ftpClientConfig.serverLanguageCode=fr or ftpClientConfig.serverTimeZoneId=Europe/Paris."
                            + " When no ftpClientConfig bean is set, Camel creates an FTPClientConfig with an empty system"
                            + " type, so the client still detects the system type of the server with the SYST command.")
    protected Map<String, Object> ftpClientConfigParameters;
    @UriParam(label = "advanced", prefix = "ftpClient.", multiValue = true,
              description = "Properties to set on the FTPClient, by the names of its setters, such as"
                            + " ftpClient.controlEncoding=UTF-8. The timeouts ftpClient.soTimeout and"
                            + " ftpClient.dataTimeout, in milliseconds, take precedence over the options soTimeout and"
                            + " timeout.")
    protected Map<String, Object> ftpClientParameters;
    @UriParam(label = "advanced",
              description = "A custom FTPClient (Apache Commons Net) to use instead of the client that Camel creates; for"
                            + " ftps an FTPSClient. Every consumer and producer of the endpoint uses this same instance."
                            + " Connecting resets the active mode settings of the client (its active port range and external"
                            + " addresses), so set them with the option activePortRange and the parameters"
                            + " ftpClient.activeExternalIPAddress and ftpClient.reportActiveExternalIPAddress, not on the"
                            + " client.")
    protected FTPClient ftpClient;
    @UriParam(label = "common", defaultValue = "DEBUG",
              description = "The logging level for the progress of uploads and downloads: their start and end, and"
                            + " the progress of a transfer every transferLoggingIntervalSeconds.")
    protected LoggingLevel transferLoggingLevel = LoggingLevel.DEBUG;
    @UriParam(label = "common", defaultValue = "5",
              description = "The interval in seconds between two log messages about the progress of an upload or download"
                            + " that is in progress, so that a long transfer shows its progress.")
    protected int transferLoggingIntervalSeconds = 5;
    @UriParam(label = "common",
              description = "Whether to also log each chunk of data that is uploaded or downloaded, and the steps of the"
                            + " connection (connect, login, scanning for files, disconnect), at the transferLoggingLevel.")
    protected boolean transferLoggingVerbose;
    @UriParam(label = "consumer",
              description = "Whether to resume a download that stopped before the end. The consumer keeps the part already"
                            + " downloaded in the local work directory, and asks the server to restart the transfer from"
                            + " there (the REST command), which the server must support. Requires localWorkDirectory and"
                            + " binary=true.")
    protected boolean resumeDownload;

    public FtpEndpoint() {
    }

    public FtpEndpoint(String uri, RemoteFileComponent<FTPFile> component, FtpConfiguration configuration) {
        super(uri, component, configuration);
        this.configuration = configuration;
    }

    @Override
    public String getScheme() {
        return "ftp";
    }

    @Override
    public RemoteFileConsumer<FTPFile> createConsumer(Processor processor) throws Exception {
        if (isResumeDownload() && ObjectHelper.isEmpty(getLocalWorkDirectory())) {
            throw new IllegalArgumentException("The option localWorkDirectory must be configured when resumeDownload=true");
        }
        if (isResumeDownload() && !getConfiguration().isBinary()) {
            throw new IllegalArgumentException("The option binary must be enabled when resumeDownload=true");
        }
        return super.createConsumer(processor);
    }

    @Override
    protected RemoteFileConsumer<FTPFile> buildConsumer(Processor processor) {
        try {
            return new FtpConsumer(
                    this, processor, createRemoteFileOperations(),
                    processStrategy != null ? processStrategy : createGenericFileStrategy());
        } catch (Exception e) {
            throw new FailedToCreateConsumerException(this, e);
        }
    }

    @Override
    protected GenericFileProducer<FTPFile> buildProducer() {
        try {
            if (this.getMoveExistingFileStrategy() == null) {
                this.setMoveExistingFileStrategy(createDefaultFtpMoveExistingFileStrategy());
            }
            return new RemoteFileProducer<>(this, createRemoteFileOperations());
        } catch (Exception e) {
            throw new FailedToCreateProducerException(this, e);
        }
    }

    /**
     * Default Existing File Move Strategy
     *
     * @return the default implementation for ftp components
     */
    private FileMoveExistingStrategy createDefaultFtpMoveExistingFileStrategy() {
        return new FtpDefaultMoveExistingFileStrategy();
    }

    @Override
    protected GenericFileProcessStrategy<FTPFile> createGenericFileStrategy() {
        return new FtpProcessStrategyFactory().createGenericFileProcessStrategy(getCamelContext(), getParamsAsMap());
    }

    @Override
    public RemoteFileOperations<FTPFile> createRemoteFileOperations() throws Exception {
        // configure ftp client
        FTPClient client = ftpClient;

        if (client == null) {
            // must use a new client if not explicit configured to use a custom
            // client
            client = createFtpClient();
        }

        // use configured buffer size which is larger and therefore faster (as
        // the default is no buffer)
        if (getBufferSize() > 0) {
            client.setBufferSize(getBufferSize());
        }
        // set any endpoint configured timeouts
        if (getConfiguration().getConnectTimeout() > -1) {
            client.setConnectTimeout(getConfiguration().getConnectTimeout());
        }
        if (getConfiguration().getSoTimeout() > -1) {
            soTimeout = getConfiguration().getSoTimeout();
        }
        dataTimeout = getConfiguration().getTimeout();

        initActiveModeSettings();

        // then lookup ftp client parameters and set those
        if (ftpClientParameters != null) {
            Map<String, Object> localParameters = new HashMap<>(ftpClientParameters);
            // setting soTimeout has to be done later on FTPClient (after it has
            // connected)
            Object timeout = localParameters.remove("soTimeout");
            if (timeout != null) {
                soTimeout = getCamelContext().getTypeConverter().convertTo(int.class, timeout);
            }
            // and we want to keep data timeout, so we can log it later
            timeout = localParameters.remove("dataTimeout");
            if (timeout != null) {
                dataTimeout = getCamelContext().getTypeConverter().convertTo(int.class, timeout);
            }
            setProperties(client, localParameters);
        }

        if (ftpClientConfigParameters != null) {
            // client config is optional, so create a new one if we have
            // parameter for it
            if (ftpClientConfig == null) {
                // an empty system type, so the client still detects it with the SYST command
                ftpClientConfig = new FTPClientConfig("");
            }
            Map<String, Object> localConfigParameters = new HashMap<>(ftpClientConfigParameters);
            setProperties(ftpClientConfig, localConfigParameters);
        }

        if (dataTimeout > 0) {
            client.setDataTimeout(Duration.ofMillis(dataTimeout));
        }

        if (LOG.isDebugEnabled()) {
            LOG.debug("Created FTPClient[connectTimeout: {}, soTimeout: {}, dataTimeout: {}, bufferSize: {}"
                      + ", receiveDataSocketBufferSize: {}, sendDataSocketBufferSize: {}]: {}",
                    client.getConnectTimeout(), getSoTimeout(), dataTimeout, client.getBufferSize(),
                    client.getReceiveDataSocketBufferSize(), client.getSendDataSocketBufferSize(), client);
        }

        FtpOperations operations = new FtpOperations(client, getFtpClientConfig());
        operations.setEndpoint(this);
        return operations;
    }

    /**
     * Reads the active mode settings that FtpOperations applies after each connect: connecting resets them in the
     * FTPClient (Apache Commons Net), so setting them on the client before connecting has no effect.
     */
    protected void initActiveModeSettings() throws Exception {
        String range = getConfiguration().getActivePortRange();
        if (range != null) {
            // parse it as min-max
            String[] parts = range.split("-");
            if (parts.length != 2) {
                throw new IllegalArgumentException("The option activePortRange should have syntax: min-max");
            }
            activeMinPort = getCamelContext().getTypeConverter().mandatoryConvertTo(int.class, parts[0].trim());
            activeMaxPort = getCamelContext().getTypeConverter().mandatoryConvertTo(int.class, parts[1].trim());
            // the FTP client silently ignores a range that is not valid, and uses any port
            if (activeMinPort < 1 || activeMinPort > activeMaxPort || activeMaxPort > 65535) {
                throw new IllegalArgumentException(
                        "The option activePortRange must be min-max with 1 <= min <= max <= 65535, was: " + range);
            }
            LOG.debug("Using active port range: {}-{}", activeMinPort, activeMaxPort);
        }
        if (ftpClientParameters != null) {
            // the parameters are bound ignoring case, so look them up the same way
            activeExternalIPAddress = clientParameter("activeExternalIPAddress");
            reportActiveExternalIPAddress = clientParameter("reportActiveExternalIPAddress");
        }
    }

    private String clientParameter(String name) {
        for (Map.Entry<String, Object> entry : ftpClientParameters.entrySet()) {
            if (name.equalsIgnoreCase(entry.getKey())) {
                return getCamelContext().getTypeConverter().convertTo(String.class, entry.getValue());
            }
        }
        return null;
    }

    /**
     * Applies the active mode settings to the client, after it connected.
     */
    void applyActiveModeSettings(FTPClient client) throws UnknownHostException {
        if (activeMaxPort > 0) {
            client.setActivePortRange(activeMinPort, activeMaxPort);
        }
        if (activeExternalIPAddress != null) {
            client.setActiveExternalIPAddress(activeExternalIPAddress);
        }
        if (reportActiveExternalIPAddress != null) {
            client.setReportActiveExternalIPAddress(reportActiveExternalIPAddress);
        }
    }

    /**
     * Create the FTP client
     *
     * @throws Exception may throw client-specific exceptions if the client cannot be created
     */
    protected FTPClient createFtpClient() throws Exception {
        FTPClient client = new FTPClient();
        // use parser factory that can load classes via Camel to work in all runtimes
        ClassResolver cr = getCamelContext().getClassResolver();
        client.setParserFactory(new CamelFTPParserFactory(cr));
        return client;
    }

    @Override
    public FtpConfiguration getConfiguration() {
        if (configuration == null) {
            configuration = new FtpConfiguration();
        }
        return configuration;
    }

    @Override
    public void setConfiguration(GenericFileConfiguration configuration) {
        if (configuration == null) {
            throw new IllegalArgumentException("FtpConfiguration expected");
        }
        // need to set on both
        this.configuration = (FtpConfiguration) configuration;
        super.setConfiguration(configuration);
    }

    public FTPClient getFtpClient() {
        return ftpClient;
    }

    /**
     * A custom FTPClient (Apache Commons Net) to use instead of the client that Camel creates; for ftps an FTPSClient.
     * Every consumer and producer of the endpoint uses this same instance. Connecting resets the active mode settings
     * of the client (its active port range and external addresses), so set them with the option activePortRange and the
     * parameters ftpClient.activeExternalIPAddress and ftpClient.reportActiveExternalIPAddress, not on the client.
     */
    public void setFtpClient(FTPClient ftpClient) {
        this.ftpClient = ftpClient;
    }

    public FTPClientConfig getFtpClientConfig() {
        return ftpClientConfig;
    }

    /**
     * A custom FTPClientConfig (Apache Commons Net) for the FTP client, which configures how the client parses
     * directory listings, such as the system type, the date formats, the time zone and the language of the server.
     */
    public void setFtpClientConfig(FTPClientConfig ftpClientConfig) {
        this.ftpClientConfig = ftpClientConfig;
    }

    public Map<String, Object> getFtpClientParameters() {
        return ftpClientParameters;
    }

    /**
     * Properties to set on the FTPClient, by the names of its setters, such as ftpClient.controlEncoding=UTF-8. The
     * timeouts ftpClient.soTimeout and ftpClient.dataTimeout, in milliseconds, take precedence over the options
     * soTimeout and timeout.
     */
    void setFtpClientParameters(Map<String, Object> ftpClientParameters) {
        this.ftpClientParameters = ftpClientParameters;
    }

    public Map<String, Object> getFtpClientConfigParameters() {
        return ftpClientConfigParameters;
    }

    /**
     * Properties to set on the FTPClientConfig, by the names of its setters, such as
     * ftpClientConfig.serverLanguageCode=fr or ftpClientConfig.serverTimeZoneId=Europe/Paris. When no ftpClientConfig
     * bean is set, Camel creates an FTPClientConfig with an empty system type, so the client still detects the system
     * type of the server with the SYST command.
     */
    void setFtpClientConfigParameters(Map<String, Object> ftpClientConfigParameters) {
        this.ftpClientConfigParameters = new HashMap<>(ftpClientConfigParameters);
    }

    public int getSoTimeout() {
        return soTimeout;
    }

    /**
     * Sets the soTimeout on the FTP client.
     */
    public void setSoTimeout(int soTimeout) {
        this.soTimeout = soTimeout;
    }

    public int getDataTimeout() {
        return dataTimeout;
    }

    /**
     * Sets the data timeout on the FTP client.
     */
    public void setDataTimeout(int dataTimeout) {
        this.dataTimeout = dataTimeout;
    }

    public LoggingLevel getTransferLoggingLevel() {
        return transferLoggingLevel;
    }

    /**
     * The logging level for the progress of uploads and downloads: their start and end, and the progress of a transfer
     * every transferLoggingIntervalSeconds.
     */
    public void setTransferLoggingLevel(LoggingLevel transferLoggingLevel) {
        this.transferLoggingLevel = transferLoggingLevel;
    }

    @ManagedAttribute(description = "Logging level to use when logging the progress of upload and download operations")
    public void setTransferLoggingLevelName(String transferLoggingLevel) {
        this.transferLoggingLevel = getCamelContext().getTypeConverter().convertTo(LoggingLevel.class, transferLoggingLevel);
    }

    @ManagedAttribute
    public String getTransferLoggingLevelName() {
        return transferLoggingLevel.name();
    }

    @ManagedAttribute
    public int getTransferLoggingIntervalSeconds() {
        return transferLoggingIntervalSeconds;
    }

    /**
     * The interval in seconds between two log messages about the progress of an upload or download that is in progress,
     * so that a long transfer shows its progress.
     */
    @ManagedAttribute(description = "Interval in seconds to use when logging the progress of upload and download operations that are in-flight")
    public void setTransferLoggingIntervalSeconds(int transferLoggingIntervalSeconds) {
        this.transferLoggingIntervalSeconds = transferLoggingIntervalSeconds;
    }

    @ManagedAttribute
    public boolean isTransferLoggingVerbose() {
        return transferLoggingVerbose;
    }

    /**
     * Whether to also log each chunk of data that is uploaded or downloaded, and the steps of the connection (connect,
     * login, scanning for files, disconnect), at the transferLoggingLevel.
     */
    @ManagedAttribute(description = "Whether the perform verbose (fine grained) logging of the progress of upload and download operations")
    public void setTransferLoggingVerbose(boolean transferLoggingVerbose) {
        this.transferLoggingVerbose = transferLoggingVerbose;
    }

    public boolean isResumeDownload() {
        return resumeDownload;
    }

    /**
     * Whether to resume a download that stopped before the end. The consumer keeps the part already downloaded in the
     * local work directory, and asks the server to restart the transfer from there (the REST command), which the server
     * must support. Requires localWorkDirectory and binary=true.
     */
    public void setResumeDownload(boolean resumeDownload) {
        this.resumeDownload = resumeDownload;
    }

    @Override
    public char getFileSeparator() {
        // the regular ftp component should use the configured separator
        // as FTP servers may require you to use windows or unix style
        // and therefore you need to be able to control that
        PathSeparator pathSeparator = getConfiguration().getSeparator();
        switch (pathSeparator) {
            case Windows:
                return '\\';
            case UNIX:
                return '/';
            default:
                return super.getFileSeparator();
        }
    }
}
