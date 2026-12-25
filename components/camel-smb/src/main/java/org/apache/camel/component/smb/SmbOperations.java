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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.mssmb2.SMB2CreateDisposition;
import com.hierynomus.mssmb2.SMB2CreateOptions;
import com.hierynomus.mssmb2.SMB2ShareAccess;
import com.hierynomus.mssmb2.SMBApiException;
import com.hierynomus.protocol.transport.TransportException;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.SmbConfig;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.common.SMBRuntimeException;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.Directory;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.File;
import com.hierynomus.smbj.share.LeasedDirectoryCache;
import com.hierynomus.smbj.utils.SmbFiles;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.file.FileComponent;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.component.file.GenericFileEndpoint;
import org.apache.camel.component.file.GenericFileExist;
import org.apache.camel.component.file.GenericFileHelper;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.TimeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.util.ObjectHelper.isNotEmpty;

public class SmbOperations implements SmbFileOperations {

    private static final Logger LOG = LoggerFactory.getLogger(SmbOperations.class);

    /**
     * How long a disconnect waits for the server to answer the close of the share and the logoff of the session. smbj
     * waits up to its transact timeout (60 seconds by default) for each of them, so a server that went away would hold
     * the poll, and the stop of the route, for minutes. The disconnect completes in the background after this time.
     */
    static final long DISCONNECT_WAIT_MILLIS = 2000;

    private final SmbConfiguration configuration;
    private SmbEndpoint endpoint;
    private boolean loggedIn;
    private Session session;
    private DiskShare share;
    private SMBClient smbClient;
    private Connection connection;

    public SmbOperations(SmbConfiguration configuration) {
        this.configuration = configuration;
        this.smbClient = createSmbClient();
    }

    SmbOperations(SmbConfiguration configuration, SMBClient smbClient) {
        this.configuration = configuration;
        this.smbClient = smbClient;
    }

    private SMBClient createSmbClient() {
        return configuration == null ? new SMBClient() : new SMBClient(configuration.createSmbConfig());
    }

    @Override
    public boolean connect(SmbConfiguration configuration, Exchange exchange) throws GenericFileOperationFailedException {
        connectIfNecessary();
        return true;
    }

    protected void connectIfNecessary() {
        try {
            if (!isConnected()) {
                LOG.debug("Not already connected/logged in. Connecting to: {}:{}", configuration.getHostname(),
                        configuration.getPort());

                // Clean up any existing partial connections
                disconnect();

                // Establish fresh connections
                AuthenticationContext ac = createAuthenticationContext(configuration);
                connection = smbClient.connect(configuration.getHostname(), configuration.getPort());
                session = connection.authenticate(ac);

                // when encryption was requested, check that the negotiated session is actually encrypted, rather than
                // continuing over an unencrypted session. A non-null session encryption key is the reliable signal that
                // encryption is in effect, the same key the SMB library uses to decide whether to encrypt.
                if (isEncryptionRequested() && session.getSessionContext().getEncryptionKey() == null) {
                    disconnect();
                    throw new GenericFileOperationFailedException(
                            "Cannot connect to: " + configuration.getHostname() + ":" + configuration.getPort()
                                                                  + " as SMB 3 encryption was requested (encryptData=true) but"
                                                                  + " the session negotiated with the server is not encrypted."
                                                                  + " The server may not support SMB 3 encryption, or the login"
                                                                  + " is a guest login. Use a server and a login that support SMB"
                                                                  + " 3 encryption, or do not request encryption.");
                }

                share = (DiskShare) session.connectShare(configuration.getShareName());

                LOG.debug("Connected and logged in to: {}:{}", configuration.getHostname(), configuration.getPort());
                loggedIn = true;
            }
        } catch (SMBRuntimeException | IOException e) {
            disconnect();
            throw new GenericFileOperationFailedException(
                    "Cannot connect to: " + configuration.getHostname() + ":" + configuration.getPort() + " due to: "
                                                          + e.getMessage(),
                    e);
        }
    }

    /**
     * The credentials to log in with. A username without a password logs in with an empty password, so the user
     * {@code Guest} without a password is a guest login. Without a username it fails: smbj's anonymous login fails with
     * a NullPointerException against Samba (SMB 3.1.1), so it is not offered.
     */
    static AuthenticationContext createAuthenticationContext(SmbConfiguration configuration) {
        String username = configuration.getUsername();
        if (ObjectHelper.isEmpty(username)) {
            throw new GenericFileOperationFailedException(
                    "Cannot connect to: " + configuration.getHostname() + ":" + configuration.getPort()
                                                          + " as no username is set. Set the username and password of the share,"
                                                          + " or username=Guest for guest access.");
        }
        String password = configuration.getPassword();
        return new AuthenticationContext(
                username,
                password != null ? password.toCharArray() : new char[0],
                configuration.getDomain());
    }

    /**
     * Whether SMB 3 encryption was requested, with the {@code encryptData} option or with an {@link SmbConfig} bean
     * built with {@code withEncryptData(true)}.
     */
    private boolean isEncryptionRequested() {
        if (configuration.isEncryptData()) {
            return true;
        }
        SmbConfig smbConfig = configuration.getSmbConfig();
        return smbConfig != null && smbConfig.isEncryptData();
    }

    @Override
    public boolean isConnected() throws GenericFileOperationFailedException {
        return loggedIn &&
                connection != null && connection.isConnected() &&
                session != null &&
                share != null && share.isConnected();
    }

    @Override
    public void disconnect() throws GenericFileOperationFailedException {
        loggedIn = false;
        DiskShare currentShare = share;
        Session currentSession = session;
        Connection currentConnection = connection;
        share = null;
        session = null;
        connection = null;
        if (currentShare == null && currentSession == null && currentConnection == null) {
            return;
        }
        if (endpoint == null) {
            close(currentConnection, currentSession, currentShare);
            return;
        }
        // the SMB client of the connection, when the disconnect does not wait for it: closed once the connection is
        // closed
        AtomicReference<SMBClient> abandonedClient = new AtomicReference<>();
        AtomicBoolean closed = new AtomicBoolean();
        Thread disconnector = endpoint.getCamelContext().getExecutorServiceManager()
                .newThread("SmbDisconnect", () -> {
                    close(currentConnection, currentSession, currentShare);
                    closed.set(true);
                    close(abandonedClient.getAndSet(null));
                });
        disconnector.start();
        try {
            disconnector.join(DISCONNECT_WAIT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (disconnector.isAlive()) {
            LOG.warn("Disconnecting from {}:{} waits for the server, which does not answer."
                     + " The disconnect completes in the background.",
                    configuration.getHostname(), configuration.getPort());
            // the SMB client hands out its open connection again to the next connect, until the connection is closed
            if (smbClient != null) {
                abandonedClient.set(smbClient);
                smbClient = createSmbClient();
                if (closed.get()) {
                    // the background thread completed meanwhile, and may not have seen the client
                    close(abandonedClient.getAndSet(null));
                }
            }
        }
    }

    /**
     * Closes the share, the session and the connection, in this order. {@link #disconnect()} calls it from a background
     * thread, as each close can wait for the server to answer. It never throws: the failures are ignored (the leased
     * directories are logged at DEBUG), so a server that went away cannot keep the session or the connection open.
     */
    static void close(Connection connection, Session session, DiskShare share) {
        if (connection != null && share != null && share.isConnected()) {
            // smbj closes the directories it holds a lease on (the listings it caches) when the connection closes,
            // after the share: closed then, each logs a WARN that the share has already been closed. So close them
            // first, while the share is open.
            try {
                connection.getLeaseManager().close();
            } catch (Exception e) {
                LOG.debug("Error closing the leased directories of {} due to: {}. This exception is ignored.", share,
                        e.getMessage(), e);
            }
        }
        if (share != null) {
            try {
                share.close();
            } catch (Exception e) {
                // ignore
            }
        }
        if (session != null) {
            try {
                session.close();
            } catch (Exception e) {
                // ignore
            }
        }
        if (connection != null) {
            try {
                connection.close();
            } catch (TransportException t) {
                try {
                    connection.close(true);
                } catch (IOException e) {
                    // ignore
                }
            } catch (Exception e) {
                // ignore
            }
        }
    }

    /**
     * Closes the SMB client and the connections it still has, ignoring failures.
     */
    private static void close(SMBClient client) {
        if (client != null) {
            try {
                client.close();
            } catch (Exception e) {
                LOG.debug("Error closing the SMB client due to: {}. This exception is ignored.", e.getMessage(), e);
            }
        }
    }

    @Override
    public void forceDisconnect() throws GenericFileOperationFailedException {
        disconnect();
        if (smbClient != null) {
            smbClient.close();
        }
        smbClient = null;
    }

    @Override
    public GenericFile<FileIdBothDirectoryInformation> newGenericFile() {
        return new SmbFile(this, configuration.isDownload(), configuration.isStreamDownload());
    }

    @Override
    public void setEndpoint(GenericFileEndpoint<FileIdBothDirectoryInformation> endpoint) {
        this.endpoint = (SmbEndpoint) endpoint;
    }

    @Override
    public boolean deleteFile(String name) throws GenericFileOperationFailedException {
        connectIfNecessary();
        if (share.fileExists(name)) {
            try (File f = share.openFile(name, EnumSet.of(AccessMask.DELETE), null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN, null)) {
                f.deleteOnClose();
            } catch (SMBApiException e) {
                if (e.getStatusCode() == 0xc0000022L) {
                    throw new GenericFileOperationFailedException(
                            "Access denied when trying to delete file: " + name
                                                                  + ". Ensure the authenticated user has DELETE permission on the file"
                                                                  + " and that the server's volume security style allows SMB-based access control."
                                                                  + " If the volume uses UNIX security style, NTFS ACLs are ignored"
                                                                  + " and only file ownership and UNIX mode bits (chmod/chown) are evaluated.",
                            e);
                }
                throw e;
            }
        }
        return true;
    }

    @Override
    public boolean existsFile(String name) throws GenericFileOperationFailedException {
        connectIfNecessary();
        try {
            return share.fileExists(name);
        } catch (SMBRuntimeException smbre) {
            safeDisconnect(smbre);
            throw smbre;
        }
    }

    @Override
    public boolean renameFile(String from, String to) throws GenericFileOperationFailedException {
        connectIfNecessary();
        try (File src = share.openFile(from, EnumSet.of(AccessMask.GENERIC_READ, AccessMask.DELETE), null,
                SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)) {
            if (configuration.isRenameUsingCopy()) {
                return copyAndDeleteRenameStrategy(src, to);
            } else {
                try {
                    return atomicRenameFile(src, to);
                } catch (GenericFileOperationFailedException e) {
                    if (configuration.isCopyAndDeleteOnRenameFail()) {
                        // Atomic rename failed, fallback to copy/delete strategy
                        LOG.warn(
                                "Failed to rename file: {} to: {} using atomic rename. Will fallback to copy+delete strategy. Reason: {}",
                                src.getUncPath(), to, e.getMessage());
                        LOG.debug(e.getMessage(), e);
                        return copyAndDeleteRenameStrategy(src, to);
                    } else {
                        // Fallback is disabled, re-throw the exception
                        throw e;
                    }
                }
            }
        } catch (SMBApiException e) {
            // the server refused to open the file, for example with a sharing violation while it is still written
            throw renameFailure("Failed to rename file: " + from + " to: " + to, e);
        } catch (SMBRuntimeException smbre) {
            safeDisconnect(smbre);
            throw smbre;
        }
    }

    public boolean atomicRenameFile(File src, String to)
            throws GenericFileOperationFailedException {
        try {
            // SMB protocol requires backslashes as path separators
            src.rename(to.replace('/', '\\'));
            LOG.debug("Renamed file: {} to: {} using atomic rename", src.getUncPath(), to);
            return true;
        } catch (SMBRuntimeException e) {
            throw renameFailure("Failed to rename file: " + src.getUncPath() + " to: " + to + " using atomic rename", e);
        }
    }

    /**
     * The failure of a rename. When the server answered with an error status ({@link SMBApiException}, such as a
     * sharing violation while the file is still written), the cause is an {@link IOException} that wraps it, as for the
     * file component: readLock=rename then tries the rename again until readLockTimeout, instead of failing on the
     * first attempt.
     */
    private static GenericFileOperationFailedException renameFailure(String message, Exception e) {
        if (e instanceof SMBApiException) {
            return new GenericFileOperationFailedException(message, new IOException(e.getMessage(), e));
        }
        return new GenericFileOperationFailedException(message, e);
    }

    public boolean copyAndDeleteRenameStrategy(File src, String to) throws SMBApiException {
        try (File dst
                = share.openFile(to, EnumSet.of(AccessMask.GENERIC_WRITE), EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                        SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_CREATE,
                        EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE))) {

            src.remoteCopyTo(dst);
            src.deleteOnClose();
            LOG.debug("Renamed file: {} to: {} using copy+delete strategy", src.getUncPath(), to);
            return true;
        } catch (Exception e) {
            throw renameFailure(
                    "Failed to rename file: " + src.getUncPath() + " to: " + to + " using copy+delete strategy", e);
        }
    }

    @Override
    public boolean buildDirectory(String directory, boolean absolute) throws GenericFileOperationFailedException {
        connectIfNecessary();
        SmbFiles files = new SmbFiles();
        try {
            files.mkdirs(share, normalize(directory));
        } catch (SMBRuntimeException smbre) {
            safeDisconnect(smbre);
            // the consumer starts when the starting directory cannot be created, and tries again on each poll
            throw new GenericFileOperationFailedException(smbre.getMessage(), smbre);
        }
        return true;
    }

    @Override
    public boolean retrieveFile(String name, Exchange exchange, long size) throws GenericFileOperationFailedException {
        if (isNotEmpty(endpoint.getLocalWorkDirectory())) {
            // local work directory is configured so we should store file
            // content as files in this local directory
            return retrieveFileToFileInLocalWorkDirectory(name, exchange);
        } else {
            // store file content directory as stream on the body
            return retrieveFileToStreamInBody(name, exchange);
        }
    }

    public boolean existsFolder(String name) {
        connectIfNecessary();
        try {
            return share.folderExists(name);
        } catch (SMBRuntimeException smbre) {
            safeDisconnect(smbre);
            throw smbre;
        }
    }

    private boolean retrieveFileToStreamInBody(String name, Exchange exchange) throws GenericFileOperationFailedException {
        SmbFile target = (SmbFile) exchange.getProperty(FileComponent.FILE_EXCHANGE_FILE);
        ObjectHelper.notNull(target, "Exchange should have the " + FileComponent.FILE_EXCHANGE_FILE + " set");

        connectIfNecessary();

        if (configuration.isStreamDownload()) {
            // stream download: keep the File handle open so the InputStream remains valid;
            // wrap in a SmbFileClosingInputStream that closes the File handle when the stream is closed
            try {
                File shareFile = share.openFile(name, EnumSet.of(AccessMask.GENERIC_READ), null,
                        SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null);
                try {
                    InputStream raw = shareFile.getInputStream();
                    InputStream is = new SmbFileClosingInputStream(raw, shareFile);
                    target.setBody(is);
                    exchange.getIn().setHeader(SmbConstants.SMB_FILE_INPUT_STREAM, is);
                    exchange.getIn().setHeader(SmbConstants.SMB_UNC_PATH, shareFile.getUncPath());
                } catch (Exception e) {
                    IOHelper.close(shareFile);
                    throw e;
                }
            } catch (SMBRuntimeException smbre) {
                safeDisconnect(smbre);
                throw smbre;
            }
        } else {
            try (File shareFile = share.openFile(name, EnumSet.of(AccessMask.GENERIC_READ), null,
                    SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)) {
                try (InputStream is = shareFile.getInputStream()) {
                    byte[] body = is.readAllBytes();
                    target.setBody(body);
                } catch (IOException e) {
                    throw new GenericFileOperationFailedException(e.getMessage(), e);
                }
                exchange.getIn().setHeader(SmbConstants.SMB_UNC_PATH, shareFile.getUncPath());
            } catch (SMBRuntimeException smbre) {
                safeDisconnect(smbre);
                throw smbre;
            }
        }
        return true;
    }

    private boolean retrieveFileToFileInLocalWorkDirectory(String name, Exchange exchange)
            throws GenericFileOperationFailedException {
        java.io.File temp;
        java.io.File local = new java.io.File(endpoint.getLocalWorkDirectory());
        SmbFile file = (SmbFile) exchange.getProperty(FileComponent.FILE_EXCHANGE_FILE);
        ObjectHelper.notNull(file, "Exchange should have the " + FileComponent.FILE_EXCHANGE_FILE + " set");
        try {
            // use relative filename in local work directory
            String relativeName = file.getRelativeFilePath();

            java.io.File localWorkDir = local;
            temp = new java.io.File(local, relativeName + ".inprogress");
            local = new java.io.File(local, relativeName);

            // ensure the local work file stays within the local work directory (CAMEL-23765)
            if (endpoint.isJailStartingDirectory()) {
                GenericFileHelper.jailToLocalWorkDirectory(temp, localWorkDir);
                GenericFileHelper.jailToLocalWorkDirectory(local, localWorkDir);
            }

            // create directory to local work file
            localWorkDir.mkdirs();

            // delete any existing files
            if (temp.exists()) {
                if (!FileUtil.deleteFile(temp)) {
                    throw new GenericFileOperationFailedException("Cannot delete existing local work file: " + temp);
                }
            }
            if (local.exists()) {
                if (!FileUtil.deleteFile(local)) {
                    throw new GenericFileOperationFailedException("Cannot delete existing local work file: " + local);
                }
            }

            // create new temp local work file
            if (!temp.createNewFile()) {
                throw new GenericFileOperationFailedException("Cannot create new local work file: " + temp);
            }

            // set header with the path to the local work file
            exchange.getIn().setHeader(SmbConstants.FILE_LOCAL_WORK_PATH, local.getPath());
        } catch (Exception e) {
            throw new GenericFileOperationFailedException("Cannot create new local work file: " + local, e);
        }
        try {
            file.setBody(local);
            try (File shareFile = share.openFile(name, EnumSet.of(AccessMask.GENERIC_READ), null,
                    SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)) {

                try (InputStream is = shareFile.getInputStream()) {
                    // store content as a file in the local work directory in the temp handle
                    Files.copy(is, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }

                exchange.getIn().setHeader(SmbConstants.SMB_UNC_PATH, shareFile.getUncPath());
            }
        } catch (IOException e) {

            LOG.trace("Error occurred during retrieving file: {} to local directory. Deleting local work file: {}", name, temp);
            // failed to retrieve the file so we need to close streams and delete in progress file
            boolean deleted = FileUtil.deleteFile(temp);
            if (!deleted) {
                LOG.warn("Error occurred during retrieving file: {} to local directory. Cannot delete local work file: {}",
                        name, temp);
            }
            disconnect();
            throw new GenericFileOperationFailedException("Cannot retrieve file: " + name, e);
        }

        // operation went okay so rename temp to local after we have retrieved the data
        LOG.trace("Renaming local in progress file from: {} to: {}", temp, local);
        try {
            if (!FileUtil.renameFile(temp, local, false)) {
                throw new GenericFileOperationFailedException("Cannot rename local work file from: " + temp + " to: " + local);
            }
        } catch (IOException e) {
            throw new GenericFileOperationFailedException("Cannot rename local work file from: " + temp + " to: " + local, e);
        }

        return true;
    }

    @Override
    public void releaseRetrievedFileResources(Exchange exchange) throws GenericFileOperationFailedException {
        InputStream is = exchange.getIn().getHeader(SmbComponent.SMB_FILE_INPUT_STREAM, InputStream.class);
        if (is != null) {
            try {
                IOHelper.close(is);
            } catch (Exception e) {
                // ignore
            }
        }
    }

    @Override
    public boolean storeFile(String name, Exchange exchange, long size) throws GenericFileOperationFailedException {
        connectIfNecessary();
        return doStoreFile(name, exchange);
    }

    private boolean doStoreFile(String name, Exchange exchange) throws GenericFileOperationFailedException {
        LOG.trace("doStoreFile({})", name);

        // for backwards compatibility for existing smb that uses a header to control 'file-exist'
        GenericFileExist gfe = exchange.getIn().getHeader(SmbConstants.SMB_FILE_EXISTS, GenericFileExist.class);
        if (gfe == null) {
            gfe = endpoint.getFileExist();
        }

        boolean existFile = false;
        // if an existing file already exists what should we do?
        if (gfe == GenericFileExist.Ignore || gfe == GenericFileExist.Fail
                || gfe == GenericFileExist.Move || gfe == GenericFileExist.Append
                || gfe == GenericFileExist.Override) {
            existFile = share.fileExists(name);
            if (existFile && gfe == GenericFileExist.Ignore) {
                // ignore but indicate that the file was written
                LOG.trace("An existing file already exists: {}. Ignore and do not override it.", name);
                return true;
            } else if (existFile && gfe == GenericFileExist.Fail) {
                throw new GenericFileOperationFailedException("File already exist: " + name + ". Cannot write new file.");
            } else if (existFile && gfe == GenericFileExist.Move) {
                // move any existing file first
                this.endpoint.getMoveExistingFileStrategy().moveExistingFile(endpoint, this, name);
            }
        }

        InputStream is = null;
        if (exchange.getIn().getBody() == null) {
            // Do an explicit test for a null body and decide what to do
            if (endpoint.isAllowNullBody()) {
                LOG.trace("Writing empty file.");
                is = new ByteArrayInputStream(new byte[] {});
            } else {
                throw new GenericFileOperationFailedException("Cannot write null body to file: " + name);
            }
        }

        try {
            if (is == null) {
                String charset = endpoint.getCharset();
                if (charset != null) {
                    // charset configured so we must convert to the desired
                    // charset so we can write with encoding
                    is = GenericFileHelper.toInputStream(exchange, charset);
                    LOG.trace("Using InputStream {} with charset {}.", is, charset);
                } else {
                    is = exchange.getIn().getMandatoryBody(InputStream.class);
                }
            }

            final StopWatch watch = new StopWatch();
            LOG.debug("About to store file: {} using stream: {}", name, is);
            if (existFile && gfe == GenericFileExist.Append) {
                LOG.trace("Client appendFile: {}", name);
                try (File shareFile = share.openFile(name, EnumSet.of(AccessMask.FILE_WRITE_DATA),
                        EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                        SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN_IF,
                        EnumSet.of(SMB2CreateOptions.FILE_DIRECTORY_FILE))) {
                    writeToFile(name, shareFile, is);
                }
            } else if (existFile && gfe == GenericFileExist.Override) {
                LOG.trace("Client overrideFile: {}", name);
                try (File shareFile = share.openFile(name, EnumSet.of(AccessMask.FILE_WRITE_DATA),
                        EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                        SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF,
                        EnumSet.of(SMB2CreateOptions.FILE_DIRECTORY_FILE))) {
                    writeToFile(name, shareFile, is);
                }
            } else {
                LOG.trace("Client createFile: {}", name);
                createDirectory(share, name);
                try (File shareFile = share.openFile(name, EnumSet.of(AccessMask.FILE_WRITE_DATA),
                        EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                        SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_CREATE,
                        EnumSet.of(SMB2CreateOptions.FILE_DIRECTORY_FILE))) {
                    writeToFile(name, shareFile, is);
                }
            }
            if (LOG.isDebugEnabled()) {
                long time = watch.taken();
                LOG.debug("Took {} ({} millis) to store file: {}",
                        TimeUtils.printDuration(time, true), time, name);
            }
            return true;
        } catch (IOException e) {
            throw new GenericFileOperationFailedException(e.getMessage(), e);
        } catch (InvalidPayloadException e) {
            throw new GenericFileOperationFailedException("Cannot store file: " + name, e);
        } finally {
            IOHelper.close(is, "store: " + name, LOG);
        }
    }

    @Override
    public boolean storeFileDirectly(String name, String payload) throws GenericFileOperationFailedException {
        connectIfNecessary();
        ByteArrayInputStream bis = new ByteArrayInputStream(payload.getBytes());
        try {
            try (File shareFile = share.openFile(name, EnumSet.of(AccessMask.FILE_WRITE_DATA),
                    EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                    SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF,
                    EnumSet.of(SMB2CreateOptions.FILE_DIRECTORY_FILE))) {
                writeToFile(name, shareFile, bis);
            }
        } catch (IOException e) {
            throw new GenericFileOperationFailedException(e.getMessage(), e);
        } finally {
            IOHelper.close(bis);
        }
        return true;
    }

    public void createDirectory(DiskShare share, String fileName) {
        String parentDir = FileUtil.onlyPath(fileName);
        boolean dirExists = share.folderExists(parentDir);
        if (!dirExists) {
            if (endpoint.isAutoCreate()) {
                SmbFiles files = new SmbFiles();
                files.mkdirs(share, normalize(parentDir));
            } else {
                throw new RuntimeCamelException("Directory " + parentDir + " does not exist on share " + share);
            }
        }
    }

    private void writeToFile(String fileName, File shareFile, InputStream is) throws IOException {
        // In order to provide append option, we need to use offset / write with shareFile rather
        // than with outputstream
        int buffer = endpoint.getBufferSize();
        // the end of the file is read once (0 for a new or overridden file), and the offset is then advanced by each
        // write, rather than asking the server for each buffer
        long fileOffset = share.getFileInformation(fileName)
                .getStandardInformation().getEndOfFile();

        byte[] byteBuffer = new byte[buffer];
        int length;
        while ((length = is.read(byteBuffer)) > 0) {
            shareFile.write(byteBuffer, fileOffset, 0, length);
            fileOffset += length;
        }
    }

    @Override
    public String getCurrentDirectory() throws GenericFileOperationFailedException {
        return null; // noop
    }

    @Override
    public void changeCurrentDirectory(String path) throws GenericFileOperationFailedException {
        // noop
    }

    @Override
    public void changeToParentDirectory() throws GenericFileOperationFailedException {
        // noop
    }

    @Override
    public FileIdBothDirectoryInformation[] listFiles() throws GenericFileOperationFailedException {
        return listFiles("/");
    }

    @Override
    public FileIdBothDirectoryInformation[] listFiles(String path) throws GenericFileOperationFailedException {
        return listFiles(path, null);
    }

    public FileIdBothDirectoryInformation[] listFiles(String path, String searchPattern)
            throws GenericFileOperationFailedException {
        connectIfNecessary();
        try {
            return share.list(path, searchPattern).toArray(FileIdBothDirectoryInformation[]::new);
        } catch (SMBRuntimeException smbre) {
            safeDisconnect(smbre);
            throw smbre;
        }
    }

    /**
     * Lists the entries of a directory one at a time, and stops reading the directory as soon as the visitor returns
     * {@code false}.
     * <p>
     * When the server supports directory leases (SMB 3, such as Samba and Windows), the whole directory is listed
     * instead: smbj then serves a repeat listing from its cache while the lease is held, which costs less than reading
     * the start of the directory again.
     *
     * @param path          the directory
     * @param searchPattern the pattern the names of the entries must match, or {@code null} for all the entries
     * @param visitor       called with each entry, returns {@code false} to stop the listing
     */
    public void listFiles(String path, String searchPattern, Predicate<FileIdBothDirectoryInformation> visitor)
            throws GenericFileOperationFailedException {
        connectIfNecessary();
        try {
            if (connection.getConnectionContext().supportsDirectoryLeasing()
                    && LeasedDirectoryCache.isCacheable(searchPattern)) {
                for (FileIdBothDirectoryInformation entry : share.list(path, searchPattern)) {
                    if (!visitor.test(entry)) {
                        break;
                    }
                }
                return;
            }
            // opened as DiskShare.list(path, searchPattern) does
            Directory directory = share.openDirectory(path,
                    EnumSet.of(AccessMask.FILE_LIST_DIRECTORY, AccessMask.FILE_READ_ATTRIBUTES, AccessMask.FILE_READ_EA),
                    null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null);
            try {
                // queries the next batch of entries only when the previous one is used up
                Iterator<FileIdBothDirectoryInformation> entries
                        = directory.iterator(FileIdBothDirectoryInformation.class, searchPattern);
                while (entries.hasNext()) {
                    if (!visitor.test(entries.next())) {
                        break;
                    }
                }
            } finally {
                directory.closeSilently();
            }
        } catch (SMBRuntimeException smbre) {
            safeDisconnect(smbre);
            throw smbre;
        }
    }

    public byte[] getBody(String path) {
        connectIfNecessary();
        try (File shareFile = share.openFile(path, EnumSet.of(AccessMask.GENERIC_READ), null,
                SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)) {

            try (InputStream is = shareFile.getInputStream()) {
                return is.readAllBytes();
            } catch (Exception e) {
                throw new GenericFileOperationFailedException(e.getMessage(), e);
            }
        } catch (SMBRuntimeException smbre) {
            safeDisconnect(smbre);
            throw smbre;
        }
    }

    public InputStream getBodyAsInputStream(Exchange exchange, String path) {
        connectIfNecessary();
        try {
            File shareFile = share.openFile(path, EnumSet.of(AccessMask.GENERIC_READ), null,
                    SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null);
            try {
                InputStream raw = shareFile.getInputStream();
                InputStream is = new SmbFileClosingInputStream(raw, shareFile);
                exchange.getIn().setHeader(SmbComponent.SMB_FILE_INPUT_STREAM, is);
                exchange.getIn().setHeader(SmbConstants.SMB_UNC_PATH, shareFile.getUncPath());
                return is;
            } catch (Exception e) {
                IOHelper.close(shareFile);
                throw e;
            }
        } catch (SMBRuntimeException smbre) {
            safeDisconnect(smbre);
            throw smbre;
        }
    }

    private void safeDisconnect(SMBRuntimeException smbre) {
        if (smbre.getCause() instanceof TransportException) {
            try {
                disconnect();
            } catch (Exception e) {
                // ignore
            }
        }
    }

    /*
     * Normalize changes separators for smb
     */
    private String normalize(String file) {
        return file.replace('\\', endpoint.getFileSeparator());
    }
}
