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

import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.component.file.GenericFileHelper;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.component.file.GenericFileProcessStrategy;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.function.Suppliers;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * FTP consumer
 */
@ManagedResource(description = "Managed FtpConsumer")
public class FtpConsumer extends RemoteFileConsumer<FTPFile> {

    private static final Logger LOG = LoggerFactory.getLogger(FtpConsumer.class);

    protected String endpointPath;

    private transient String ftpConsumerToString;

    public FtpConsumer(RemoteFileEndpoint<FTPFile> endpoint, Processor processor, RemoteFileOperations<FTPFile> fileOperations,
                       GenericFileProcessStrategy processStrategy) {
        super(endpoint, processor, fileOperations, processStrategy);
        this.endpointPath = endpoint.getConfiguration().getDirectory();
    }

    @Override
    protected FtpOperations getOperations() {
        return (FtpOperations) super.getOperations();
    }

    @Override
    protected void doStart() throws Exception {
        // the file is downloaded as a stream only without a localWorkDirectory: fail at start rather than at each poll
        RemoteFileConfiguration config = (RemoteFileConfiguration) endpoint.getConfiguration();
        if (config.isStreamDownload() && config.isStepwise()
                && ObjectHelper.isEmpty(endpoint.getLocalWorkDirectory())) {
            throw new IllegalArgumentException(
                    "The options streamDownload and stepwise cannot both be enabled for ftp and ftps: set stepwise=false to"
                                               + " use streamDownload");
        }
        // turn off scheduler first, so autoCreate is handled before scheduler
        // starts
        boolean startScheduler = isStartScheduler();
        setStartScheduler(false);
        try {
            super.doStart();
            if (endpoint.isAutoCreate() && hasStartingDirectory()) {
                String dir = endpoint.getConfiguration().getDirectory();
                LOG.debug("Auto creating directory: {}", dir);
                try {
                    connectIfNecessary();
                    operations.buildDirectory(dir, true);
                } catch (GenericFileOperationFailedException e) {
                    // log a WARN as we want to start the consumer.
                    LOG.warn(
                            "Error auto creating directory: " + dir + " due " + e.getMessage() + ". This exception is ignored.",
                            e);
                }
            }
        } finally {
            setStartScheduler(startScheduler);
        }
        // start the scheduler only when the consumer started: after a failed start there is no scheduler, and
        // starting it would replace the cause of the failure with a NullPointerException
        if (startScheduler) {
            startScheduler();
        }
    }

    @Override
    protected boolean pollDirectory(Exchange dynamic, String fileName, List<GenericFile<FTPFile>> fileList, int depth) {
        // the walk through the directories changes the current directory (stepwise), so it holds the lock of the
        // operations: a file of the previous poll that is committed meanwhile on another thread (such as a seda
        // consumer) would else be deleted or moved from the directory the walk is in
        ReentrantLock lock = getOperations().lock;
        lock.lock();
        try {
            String currentDir = null;
            if (isStepwise()) {
                // must remember current dir so we stay in that directory after the
                // poll
                currentDir = operations.getCurrentDirectory();
            }

            // strip trailing slash
            fileName = FileUtil.stripTrailingSeparator(fileName);

            boolean answer = doPollDirectory(dynamic, fileName, null, fileList, depth);
            if (currentDir != null) {
                operations.changeCurrentDirectory(currentDir);
            }

            return answer;
        } finally {
            lock.unlock();
        }
    }

    protected boolean pollSubDirectory(
            Exchange dynamic, String absolutePath, String dirName, List<GenericFile<FTPFile>> fileList, int depth) {
        boolean answer = doSafePollSubDirectory(dynamic, absolutePath, dirName, fileList, depth);
        // change back to parent directory when finished polling sub directory
        if (isStepwise()) {
            operations.changeToParentDirectory();
        }
        return answer;
    }

    @Override
    protected boolean doPollDirectory(
            Exchange dynamic, String absolutePath, String dirName, List<GenericFile<FTPFile>> fileList, int depth) {
        LOG.trace("doPollDirectory from absolutePath: {}, dirName: {}", absolutePath, dirName);

        depth++;

        // remove trailing /
        dirName = FileUtil.stripTrailingSeparator(dirName);

        // compute dir depending on stepwise is enabled or not
        final String dir = computeDir(absolutePath, dirName);

        final FTPFile[] files = getFtpFiles(dynamic, dir);

        if (files == null || files.length == 0) {
            // no files in this directory to poll
            LOG.trace("No files found in directory: {}", dir);
            return true;
        }

        // we found some files
        LOG.trace("Found {} files in directory: {}", files.length, dir);

        if (getEndpoint().isPreSort()) {
            Arrays.sort(files, preSortComparator(getEndpoint().getPreSort()));
        }

        for (FTPFile file : files) {
            if (handleFtpEntries(dynamic, absolutePath, fileList, depth, files, file)) {
                return false;
            }
        }

        return true;
    }

    private boolean handleFtpEntries(
            Exchange dynamic,
            String absolutePath, List<GenericFile<FTPFile>> fileList, int depth, FTPFile[] files, FTPFile file) {
        if (LOG.isTraceEnabled()) {
            LOG.trace("FtpFile[name={}, dir={}, file={}]", file.getName(), file.isDirectory(), file.isFile());
        }

        // check if we can continue polling in files
        if (!canPollMoreFiles(fileList)) {
            return true;
        }

        if (file.isDirectory()) {
            if (handleDirectory(dynamic, absolutePath, fileList, depth, files, file)) {
                return true;
            }
        } else if (file.isFile()) {
            handleFile(dynamic, absolutePath, fileList, depth, files, file);
        } else {
            LOG.debug("Ignoring unsupported remote file type: {}", file);
        }
        return false;
    }

    private boolean handleDirectory(
            Exchange dynamic,
            String absolutePath, List<GenericFile<FTPFile>> fileList, int depth, FTPFile[] files, FTPFile file) {
        if (endpoint.isRecursive() && depth < endpoint.getMaxDepth()) {
            // a server that lists the absolute path of each entry (handleDirectoryParserAbsoluteResult) names the directory
            // by its last segment
            boolean absoluteResult = ((FtpConfiguration) endpoint.getConfiguration()).isHandleDirectoryParserAbsoluteResult();
            String directoryName = absoluteResult ? FtpUtils.extractDirNameFromAbsolutePath(file.getName()) : file.getName();
            if ((isStepwise() || absoluteResult) && !FtpUtils.isSubDirectoryName(directoryName)) {
                LOG.debug("Skipping directory as its name is not the name of a directory in {}: {}", absolutePath,
                        file.getName());
                return false;
            }
            if (absoluteResult && !isListedIn(file.getName(), absolutePath, directoryName)) {
                LOG.debug("Skipping directory as its absolute path is not in {}: {}", absolutePath, file.getName());
                return false;
            }
            // calculate the absolute file path using util class
            String absoluteFilePath = absoluteFilePath(absolutePath, file.getName());
            Supplier<GenericFile<FTPFile>> remote
                    = Suppliers.memorize(() -> asRemoteFile(absolutePath, absoluteFilePath, file, getEndpoint().getCharset()));
            Supplier<String> relativePath = getRelativeFilePath(endpointPath, null, absolutePath, file);
            if (isValidFile(dynamic, remote, directoryName, absoluteFilePath, relativePath, true, files)) {
                // recursive scan and add the sub files and folders, changing into the directory by its name, relative
                // to the directory being listed
                String subDirectory = directoryName;
                String path = ObjectHelper.isNotEmpty(absolutePath) ? absolutePath + "/" + subDirectory : subDirectory;
                boolean canPollMore = pollSubDirectory(dynamic, path, subDirectory, fileList, depth);
                if (!canPollMore) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether a directory entry, as listed by the server, is in the directory being listed. A server that lists the
     * absolute path of each entry (handleDirectoryParserAbsoluteResult) lists the entries of the listed directory, so
     * the absolute path ends with the path of the listed directory and the name of the entry, or is that path when the
     * path of the listed directory starts with a drive, such as C:/data/in. A relative name must be the name of the
     * entry, followed by / at most, as a relative path of more than one name is not an entry of the listed directory.
     * Both paths are compacted first.
     *
     * @param  listed        the name of the entry as listed
     * @param  absolutePath  the path of the listed directory
     * @param  directoryName the name of the entry
     * @return               {@code true} if the entry is in the listed directory
     */
    static boolean isListedIn(String listed, String absolutePath, String directoryName) {
        if (!isAbsolute(listed)) {
            // one name, which may end with a /, as a relative path of more than one name is not an entry of the listed
            // directory
            String name = listed;
            while (name.length() > 1 && name.endsWith("/")) {
                name = name.substring(0, name.length() - 1);
            }
            return name.indexOf('/') == -1 && name.indexOf('\\') == -1 && name.equals(directoryName);
        }
        String path = GenericFileHelper.compactPathForContainment(listed, '/');
        String directory = FileUtil.stripLeadingSeparator(
                GenericFileHelper.compactPathForContainment(absolutePath != null ? absolutePath : "", '/'));
        String expected = directory.isEmpty() ? directoryName : directory + "/" + directoryName;
        // a path with a drive is the path of the listed directory and the name of the entry when that directory starts
        // with the same drive, so it does not start with a /
        return path.endsWith("/" + expected) || !path.isEmpty() && isAbsolute(path) && path.equals(expected);
    }

    /**
     * Whether a path from a listing starts at a root: with a / or a \, or with a drive such as C:/ or C:\.
     */
    private static boolean isAbsolute(String path) {
        char first = path.charAt(0);
        if (first == '/' || first == '\\') {
            return true;
        }
        return path.length() > 2 && path.charAt(1) == ':' && (path.charAt(2) == '/' || path.charAt(2) == '\\')
                && (first >= 'a' && first <= 'z' || first >= 'A' && first <= 'Z');
    }

    private void handleFile(
            Exchange dynamic,
            String absolutePath, List<GenericFile<FTPFile>> fileList, int depth, FTPFile[] files, FTPFile file) {
        if (depth >= endpoint.getMinDepth()) {
            // calculate the absolute file path using util class
            String absoluteFilePath = absoluteFilePath(absolutePath, file.getName());
            Supplier<GenericFile<FTPFile>> remote
                    = Suppliers.memorize(() -> asRemoteFile(absolutePath, absoluteFilePath, file, getEndpoint().getCharset()));
            Supplier<String> relativePath = getRelativeFilePath(endpointPath, null, absolutePath, file);
            if (isValidFile(dynamic, remote, file.getName(), absoluteFilePath, relativePath, false, files)) {
                // matched file so add
                fileList.add(remote.get());
            }
        }
    }

    private String computeDir(String absolutePath, String dirName) {
        String dir;
        if (isStepwise()) {
            dir = ObjectHelper.isNotEmpty(dirName) ? dirName : absolutePath;
            operations.changeCurrentDirectory(dir);
        } else {
            dir = absolutePath;
        }
        return dir;
    }

    private FTPFile[] pollNamedFile(Exchange dynamic) {
        FTPFile[] files = null;
        // we cannot use the LIST command(s) so we can only poll a named
        // file so created a pseudo file with that name
        Exchange dummy = GenericFileHelper.createDummy(getEndpoint(), dynamic);
        String name = evaluateFileExpression(dummy);
        if (name != null) {
            FTPFile file = new FTPFile();
            file.setType(FTPFile.FILE_TYPE);
            file.setName(name);
            files = new FTPFile[1];
            files[0] = file;
        }
        return files;
    }

    private FTPFile[] listFiles(String dir) {
        if (isStepwise()) {
            return operations.listFiles();
        }

        return operations.listFiles(dir);
    }

    private FTPFile[] getFtpFiles(Exchange dynamic, String dir) {
        FTPFile[] files = null;
        try {
            LOG.trace("Polling directory: {}", dir);
            if (isUseList()) {
                files = listFiles(dir);
            } else {
                files = pollNamedFile(dynamic);
            }
        } catch (GenericFileOperationFailedException e) {
            if (ignoreCannotRetrieveFile(null, null, e)) {
                LOG.debug("Cannot list files in directory {} due directory does not exist or file permission error.", dir);
            } else {
                throw e;
            }
        }
        return files;
    }

    @Override
    protected boolean isMatched(Supplier<GenericFile<FTPFile>> file, String doneFileName, FTPFile[] files) {
        String onlyName = FileUtil.stripPath(doneFileName);

        for (FTPFile f : files) {
            if (f.getName().equals(onlyName)) {
                return true;
            }
        }

        LOG.trace("Done file: {} does not exist", doneFileName);
        return false;
    }

    /**
     * A file failed because the server did not answer in time (soTimeout on the control connection, or timeout on the
     * data connection): the server may no longer answer, and a reply that comes late would be read as the reply to the
     * next command, so the connection cannot be used for the rest of the batch. It is closed without waiting on it, and
     * the rest of the batch is left to the next poll, which connects again. Otherwise each remaining file would wait
     * soTimeout on the connection and fail.
     */
    @Override
    protected void handleException(String message, Exchange exchange, Throwable t) {
        super.handleException(message, exchange, t);
        if (loggedIn && ObjectHelper.getException(SocketTimeoutException.class, t) != null) {
            LOG.debug("Closing the connection to {} after a timeout, the rest of the batch is left to the next poll",
                    remoteServer());
            forceDisconnect();
        }
    }

    /**
     * The batch goes on only while the connection is open. It is closed after the server did not answer in time: by
     * {@link #handleException(String, Exchange, Throwable)} when the consumer retrieves the file, or by
     * {@link FtpOperations#releaseRetrievedFileResources(Exchange)} at the end of a file streamed to the route
     * (streamDownload=true). The rest of the batch is then left to the next poll, which connects again.
     */
    @Override
    public boolean isBatchAllowed() {
        if (!loggedIn || !getOperations().isConnected()) {
            // the rest of the batch is not processed
            pendingExchanges = 0;
            return false;
        }
        return super.isBatchAllowed();
    }

    @Override
    protected boolean ignoreCannotRetrieveFile(String name, Exchange exchange, Exception cause) {
        // the client may still have the reply code 550 of an earlier command when the failure is a connection that the
        // server has closed, so check the connection before the next poll even if the failure is ignored
        sendNoopOnNextPollIfIOFailure(cause);
        if (getEndpoint().getConfiguration().isIgnoreFileNotFoundOrPermissionError()) {
            if (exchange != null) {
                // error code 550 is file not found
                int code = exchange.getIn().getHeader(FtpConstants.FTP_REPLY_CODE, 0, int.class);
                if (code == 550) {
                    return true;
                }
            }
            if (cause instanceof GenericFileOperationFailedException) {
                GenericFileOperationFailedException generic
                        = ObjectHelper.getException(GenericFileOperationFailedException.class, cause);
                // exchange is null and cause has the reason for failure to read
                // directories
                if (generic.getCode() == 550) {
                    return true;
                }
            }
        }
        return super.ignoreCannotRetrieveFile(name, exchange, cause);
    }

    @Override
    protected Supplier<String> getRelativeFilePath(String endpointPath, String path, String absolutePath, FTPFile file) {
        return () -> {
            // the relative filename, skip the leading endpoint configured path
            String relativePath = StringHelper.after(absolutePath, endpointPath);
            // skip leading /
            return FileUtil.stripLeadingSeparator(relativePath != null ? relativePath + "/" : "") + file.getName();
        };
    }

    private RemoteFile<FTPFile> asRemoteFile(String absolutePath, String absoluteFilePath, FTPFile file, String charset) {
        RemoteFile<FTPFile> answer = new RemoteFile<>();

        answer.setCharset(charset);
        answer.setEndpointPath(endpointPath);
        answer.setFile(file);
        answer.setFileNameOnly(file.getName());
        answer.setFileLength(file.getSize());
        answer.setDirectory(file.isDirectory());
        if (file.getTimestamp() != null) {
            answer.setLastModified(file.getTimestamp().getTimeInMillis());
        }
        answer.setHostname(((RemoteFileConfiguration) endpoint.getConfiguration()).getHost());

        // absolute or relative path
        boolean absolute = FileUtil.hasLeadingSeparator(absolutePath);
        answer.setAbsolute(absolute);
        answer.setAbsoluteFilePath(absoluteFilePath);

        // the relative filename, skip the leading endpoint configured path
        String relativePath = StringHelper.after(absoluteFilePath, endpointPath);
        // skip leading /
        relativePath = FileUtil.stripLeadingSeparator(relativePath);
        answer.setRelativeFilePath(relativePath);

        // the file name should be the relative path
        answer.setFileName(answer.getRelativeFilePath());

        return answer;
    }

    @Override
    protected void updateFileHeaders(GenericFile<FTPFile> file, Message message) {
        long length = file.getFile().getSize();
        long modified = file.getFile().getTimestamp() != null ? file.getFile().getTimestamp().getTimeInMillis() : -1;
        file.setFileLength(length);
        file.setLastModified(modified);
        if (length >= 0) {
            message.setHeader(FtpConstants.FILE_LENGTH, length);
        }
        if (modified >= 0) {
            message.setHeader(FtpConstants.FILE_LAST_MODIFIED, modified);
        }
    }

    private boolean isStepwise() {
        RemoteFileConfiguration config = (RemoteFileConfiguration) endpoint.getConfiguration();
        return config.isStepwise();
    }

    private boolean isUseList() {
        RemoteFileConfiguration config = (RemoteFileConfiguration) endpoint.getConfiguration();
        return config.isUseList();
    }

    @ManagedAttribute(description = "Summary of last FTP activity (download only)")
    public String getLastFtpActivity() {
        FTPClient client = getOperations().getFtpClient();
        FtpClientActivityListener listener = (FtpClientActivityListener) client.getCopyStreamListener();
        if (listener != null) {
            String log = listener.getLastLogActivity();
            if (log != null) {
                long since = listener.getLastLogActivityTimestamp();
                if (since > 0) {
                    String human = TimeUtils.printSince(since);
                    return log + " " + human + " ago";
                } else {
                    return log;
                }
            }
        }
        return null;
    }

    @ManagedAttribute(description = "Summary of last FTP activity (all)")
    public String getLastFtpActivityVerbose() {
        FTPClient client = getOperations().getFtpClient();
        FtpClientActivityListener listener = (FtpClientActivityListener) client.getCopyStreamListener();
        if (listener != null) {
            String log = listener.getLastVerboseLogActivity();
            if (log != null) {
                long since = listener.getLastVerboseLogActivityTimestamp();
                if (since > 0) {
                    String human = TimeUtils.printSince(since);
                    return log + " " + human + " ago";
                } else {
                    return log;
                }
            }
        }
        return null;
    }

    private String absoluteFilePath(String absolutePath, String name) {
        boolean absolute = FileUtil.hasLeadingSeparator(absolutePath);
        String dir = FileUtil.stripTrailingSeparator(absolutePath);
        String fileName = name;
        FtpConfiguration cfg = (FtpConfiguration) endpoint.getConfiguration();
        if (cfg.isHandleDirectoryParserAbsoluteResult()) {
            fileName = FtpUtils.extractDirNameFromAbsolutePath(name);
        }
        String absoluteFileName = FileUtil.stripLeadingSeparator(dir + "/" + fileName);
        if (absolute) {
            absoluteFileName = "/" + absoluteFileName;
        }
        return absoluteFileName;
    }

    @Override
    public String toString() {
        if (ftpConsumerToString == null) {
            ftpConsumerToString = "FtpConsumer[" + URISupport.sanitizeUri(getEndpoint().getEndpointUri()) + "]";
        }
        return ftpConsumerToString;
    }

    private static Comparator<FTPFile> preSortComparator(String preSort) {
        boolean reverse = preSort.startsWith("-");
        String field = reverse ? preSort.substring(1) : preSort;
        Comparator<FTPFile> cmp;
        switch (field) {
            case "modified":
                cmp = Comparator.comparingLong(f -> f.getTimestamp() != null ? f.getTimestamp().getTimeInMillis() : 0);
                break;
            case "size":
                cmp = Comparator.comparingLong(FTPFile::getSize);
                break;
            default:
                cmp = Comparator.comparing(FTPFile::getName);
                break;
        }
        return reverse ? cmp.reversed() : cmp;
    }
}
