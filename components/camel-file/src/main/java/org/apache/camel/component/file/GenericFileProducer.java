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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Message;
import org.apache.camel.StreamCache;
import org.apache.camel.WrappedFile;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Generic file producer
 */
public class GenericFileProducer<T> extends DefaultAsyncProducer {
    private static final Logger LOG = LoggerFactory.getLogger(GenericFileProducer.class);

    protected final GenericFileEndpoint<T> endpoint;
    protected GenericFileOperations<T> operations;
    // one lock per file name that is being written, so two exchanges do not write the same file at the same time; a
    // lock is kept while an exchange holds or waits for it, and removed by the last one, so it is never replaced by a
    // new lock while it is in use
    private final Map<String, FileLock> locks = new ConcurrentHashMap<>();

    protected GenericFileProducer(GenericFileEndpoint<T> endpoint, GenericFileOperations<T> operations) {
        super(endpoint);
        this.endpoint = endpoint;
        this.operations = operations;
    }

    public String getFileSeparator() {
        return File.separator;
    }

    public String normalizePath(String name) {
        return FileUtil.normalizePath(name);
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            doProcess(exchange);
        } catch (Exception e) {
            exchange.setException(e);
        } finally {
            callback.done(true);
        }
        return true;
    }

    protected void doProcess(Exchange exchange) throws Exception {
        // store any existing file header which we want to keep and propagate
        final String existing = exchange.getIn().getHeader(FileConstants.FILE_NAME, String.class);

        // create the target file name
        String target = createFileName(exchange);

        // use lock for same file name to avoid concurrent writes to the same
        // file
        // for example when you concurrently append to the same file
        FileLock lock = acquireLock(target);
        try {
            processExchange(exchange, target);
        } catch (Exception e) {
            exchange.setException(e);
        } finally {
            releaseLock(target, lock);
            // and remove the write file name header as we only want to use it
            // once (by design)
            exchange.getIn().removeHeader(Exchange.OVERRULE_FILE_NAME);
            // and restore existing file name
            exchange.getIn().setHeader(FileConstants.FILE_NAME, existing);
        }
    }

    /**
     * Sets the operations to be used.
     * <p>
     * Can be used to set a fresh operations in case of recovery attempts
     *
     * @param operations the operations
     */
    public void setOperations(GenericFileOperations<T> operations) {
        this.operations = operations;
    }

    /**
     * Perform the work to process the fileExchange
     *
     * @param  exchange  fileExchange
     * @param  target    the target filename
     * @throws Exception is thrown if some error
     */
    protected void processExchange(Exchange exchange, String target) throws Exception {
        LOG.trace("Processing file: {} for exchange: {}", target, exchange);

        try {
            preWriteCheck(exchange);

            if (endpoint.getChecksumFileAlgorithm() != null) {
                // a checksum header of an earlier producer of the route is not the checksum of this file (also when the
                // existing target is kept below and nothing is written)
                exchange.getMessage().removeHeader(FileConstants.FILE_CHECKSUM);
            }

            // should we write to a temporary name and then afterwards rename to
            // real target
            boolean writeAsTempAndRename = ObjectHelper.isNotEmpty(endpoint.getTempFileName());
            String tempTarget = null;
            // remember if target exists to avoid checking twice
            boolean targetExists;
            if (writeAsTempAndRename) {
                // compute temporary name with the temp prefix
                tempTarget = createTempFileName(exchange, target);

                LOG.trace("Writing using tempNameFile: {}", tempTarget);

                // if we should eager delete target file before deploying
                // temporary file
                if (endpoint.getFileExist() != GenericFileExist.TryRename && endpoint.isEagerDeleteTargetFile()) {

                    // cater for file exists option on the real target as
                    // the file operations code will work on the temp file

                    // if an existing file already exists what should we do?
                    targetExists = operations.existsFile(target);
                    if (targetExists) {

                        if (handleExistingTargetEager(target)) {
                            return;
                        }
                    }
                }

                // delete any pre existing temp file
                if (endpoint.getFileExist() != GenericFileExist.TryRename && operations.existsFile(tempTarget)) {
                    LOG.trace("Deleting existing temp file: {}", tempTarget);
                    tryOverridingFile(tempTarget);
                }
            }

            MessageDigest uploadDigest = null;
            if (endpoint.getChecksumFileAlgorithm() != null) {
                uploadDigest = prepareChecksum(exchange, tempTarget != null ? tempTarget : target,
                        endpoint.getChecksumFileAlgorithm());
            }

            // write/upload the file
            writeFile(exchange, tempTarget != null ? tempTarget : target);

            // if we did write to a temporary name then rename it to the real
            // name after we have written the file
            if (tempTarget != null) {
                // if we did not eager delete the target file
                if (endpoint.getFileExist() != GenericFileExist.TryRename && !endpoint.isEagerDeleteTargetFile()) {

                    // if an existing file already exists what should we do?
                    targetExists = operations.existsFile(target);
                    if (targetExists) {

                        if (handleExistingTarget(target)) {
                            return;
                        }
                    }
                }

                // now we are ready to rename the temp file to the target file
                LOG.trace("Renaming file: [{}] to: [{}]", tempTarget, target);
                boolean renamed = operations.renameFile(tempTarget, target);
                if (!renamed) {
                    throw new GenericFileOperationFailedException("Cannot rename file from: " + tempTarget + " to: " + target);
                }
                if (operations instanceof FileOperations) {
                    // if a local work file was renamed to the temp file, keep the body pointing to the final target
                    FileOperations.updateBodyFile(exchange, new File(tempTarget), new File(target));
                }
            }

            if (uploadDigest != null) {
                // the checksum of the bytes the remote operations have uploaded, once the file is in place
                exchange.getMessage().setHeader(FileConstants.FILE_CHECKSUM,
                        StringHelper.bytesToHex(uploadDigest.digest()));
            }

            // any checksum file to write?
            if (endpoint.isChecksumWriteFile() && endpoint.getChecksumFileAlgorithm() != null) {
                writeChecksumFile(exchange, target);
            }

            // any done file to write?
            if (endpoint.getDoneFileName() != null) {
                writeDoneFile(exchange, target);
            }

            // let's store the name we really used in the header, so end-users
            // can retrieve it
            exchange.getIn().setHeader(FileConstants.FILE_NAME_PRODUCED, target);
        } catch (Exception e) {
            handleFailedWrite(exchange, e);
        }

        postWriteCheck(exchange);
    }

    private static void throwFileAlreadyExistException(String target) {
        throw new GenericFileOperationFailedException(
                "File already exist: " + target + ". Cannot write new file.");
    }

    private static boolean doIgnore(String target) {
        // ignore but indicate that the file was written
        LOG.trace("An existing file already exists: {}. Ignore and do not override it.", target);
        return true;
    }

    private void tryOverridingFile(String target) {
        if (!operations.deleteFile(target)) {
            throw new GenericFileOperationFailedException("Cannot delete file: " + target);
        }
    }

    private boolean handleExistingTargetEager(String target) {
        LOG.trace("EagerDeleteTargetFile, target exists");

        if (endpoint.getFileExist() == GenericFileExist.Ignore) {
            return doIgnore(target);
        } else if (endpoint.getFileExist() == GenericFileExist.Fail) {
            throwFileAlreadyExistException(target);
        } else if (endpoint.getFileExist() == GenericFileExist.Move) {
            // move any existing file first
            this.endpoint.getMoveExistingFileStrategy().moveExistingFile(endpoint, operations, target);
        } else if (endpoint.isEagerDeleteTargetFile() && endpoint.getFileExist() == GenericFileExist.Override) {
            // we override the target so we do this by deleting
            // it so the temp file can be renamed later
            // with success as the existing target file have
            // been deleted
            LOG.trace("Eagerly deleting existing file: {}", target);
            tryOverridingFile(target);
        }
        return false;
    }

    private boolean handleExistingTarget(String target) {
        LOG.trace("Not using EagerDeleteTargetFile, target exists");

        if (endpoint.getFileExist() == GenericFileExist.Ignore) {
            // ignore but indicate that the file was written
            return doIgnore(target);
        } else if (endpoint.getFileExist() == GenericFileExist.Fail) {
            throwFileAlreadyExistException(target);
        } else if (endpoint.getFileExist() == GenericFileExist.Move) {
            // move any existing file first
            this.endpoint.getMoveExistingFileStrategy().moveExistingFile(endpoint, operations, target);
        } else if (endpoint.getFileExist() == GenericFileExist.Override) {
            // we override the target so we do this by deleting
            // it so the temp file can be renamed later
            // with success as the existing target file have
            // been deleted
            LOG.trace("Deleting existing file: {}", target);
            tryOverridingFile(target);
        }
        return false;
    }

    private void writeDoneFile(Exchange exchange, String target) {
        String doneFileName = endpoint.createDoneFileName(target);
        StringHelper.notEmpty(doneFileName, "doneFileName", endpoint);

        // create empty exchange with empty body to write as the done
        // file
        Exchange empty = new DefaultExchange(exchange);
        empty.getIn().setBody("");

        LOG.trace("Writing done file: [{}]", doneFileName);
        // delete any existing done file
        if (operations.existsFile(doneFileName)) {
            if (!operations.deleteFile(doneFileName)) {
                throw new GenericFileOperationFailedException("Cannot delete existing done file: " + doneFileName);
            }
        }
        writeFile(empty, doneFileName);
    }

    /**
     * The {@link FileOperations} calculate the checksum while they write the file; the operations of the remote file
     * components do not, so for them the checksum is calculated here, from the bytes they upload: most of them read the
     * body as an InputStream, or with {@link GenericFileHelper#toInputStream(Exchange, String)} when a charset is set
     * (scp and azure-files ignore the charset).
     *
     * @return the digest that holds the checksum of the upload once it is done (the caller sets the header after the
     *         upload), or null when there is no checksum to set here
     */
    protected MessageDigest prepareChecksum(Exchange exchange, String fileName, String algorithm) throws Exception {
        if (operations instanceof FileOperations) {
            return null;
        }
        // fileName can only exist here without a temp file name: a temp file was deleted before (processExchange)
        if (endpoint.getFileExist() == GenericFileExist.Ignore && operations.existsFile(fileName)) {
            // the existing file is kept and nothing is uploaded, so there is no checksum (as with the file component)
            return null;
        }
        Message in = exchange.getIn();
        Object body = in.getBody();
        if (body == null) {
            // an empty file (allowNullBody): no checksum, as the file component writes none for it
            return null;
        }
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        String charset = endpoint.getCharset();
        if (!isReadableAgain(body)) {
            // the body can be read once (a stream, a reader, ...): the upload must read it as well. A WrappedFile (the
            // RemoteFile of a streamDownload consumer, say) is judged by its content: its stream is read once as well
            Object content = body instanceof WrappedFile<?> wrapped ? wrapped.getBody() : body;
            if (!(content instanceof InputStream)) {
                // keep its content first if possible (a reader becomes a reader cache), so that the upload reads it as it
                // would without a checksum
                StreamCache cache = exchange.getContext().getTypeConverter().convertTo(StreamCache.class, exchange, body);
                if (cache != null) {
                    body = cache;
                    in.setBody(body);
                }
            }
            if (!isReadableAgain(body)) {
                InputStream stream = content instanceof InputStream is ? is : in.getMandatoryBody(InputStream.class);
                if (charset == null) {
                    // the upload reads the stream through the digest, in one pass
                    in.setBody(new OnePassDigestInputStream(stream, digest));
                    return digest;
                }
                // the upload encodes it with the charset: keep its content so it can be read for the checksum first
                body = exchange.getContext().getTypeConverter().mandatoryConvertTo(StreamCache.class, exchange, stream);
                in.setBody(body);
            }
        }
        // a body that can be read again (text, bytes, a file, a stream cache): read the bytes the upload sends
        InputStream is = charset != null
                ? GenericFileHelper.toInputStream(exchange, charset) : in.getMandatoryBody(InputStream.class);
        try {
            byte[] buffer = new byte[endpoint.getBufferSize()];
            int read;
            while ((read = is.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        } finally {
            if (is != body) {
                IOHelper.close(is);
            }
            if (in.getBody() instanceof StreamCache cache) {
                // so the upload reads it from the start
                cache.reset();
            }
        }
        return digest;
    }

    /**
     * A digest stream without mark and reset: bytes read again after a reset would be counted twice in the checksum.
     */
    private static final class OnePassDigestInputStream extends DigestInputStream {

        OnePassDigestInputStream(InputStream stream, MessageDigest digest) {
            super(stream, digest);
        }

        @Override
        public boolean markSupported() {
            return false;
        }

        @Override
        public synchronized void mark(int readlimit) {
            // not supported
        }

        @Override
        public synchronized void reset() throws IOException {
            throw new IOException("mark/reset not supported");
        }
    }

    /**
     * Whether the body gives the same bytes each time it is read: a new stream from text, bytes or a file, or a stream
     * cache that is reset.
     */
    private static boolean isReadableAgain(Object body) {
        Object content = body;
        if (body instanceof WrappedFile<?> wrapped) {
            if (wrapped.getFile() instanceof File || wrapped.getFile() instanceof Path) {
                return true;
            }
            content = wrapped.getBody();
        }
        return content instanceof String || content instanceof byte[] || content instanceof File
                || content instanceof Path || content instanceof StreamCache;
    }

    protected void writeChecksumFile(Exchange exchange, String target) throws Exception {
        String algorithm = endpoint.getChecksumFileAlgorithm();
        String checksumFileName = target + "." + algorithm;

        String hash = exchange.getMessage().getHeader(FileConstants.FILE_CHECKSUM, String.class);
        if (hash != null) {
            LOG.trace("Writing checksum file: [{}]", checksumFileName);
            boolean success = operations.storeFileDirectly(checksumFileName, hash);
            if (!success) {
                throw new GenericFileOperationFailedException("Error writing checksum file [" + checksumFileName + "]");
            }
        }
    }

    /**
     * If we fail writing out a file, we will call this method. This hook is provided to disconnect from servers or
     * clean up files we created (if needed).
     */
    public void handleFailedWrite(Exchange exchange, Exception exception) throws Exception {
        throw exception;
    }

    /**
     * Perform any actions that need to occur before we write such as connecting to an FTP server etc.
     */
    public void preWriteCheck(Exchange exchange) throws Exception {
        // nothing needed to check
    }

    /**
     * Perform any actions that need to occur after we are done such as disconnecting.
     */
    public void postWriteCheck(Exchange exchange) {
        // nothing needed to check
    }

    public void writeFile(Exchange exchange, String fileName) throws GenericFileOperationFailedException {
        // build directory if auto create is enabled
        if (endpoint.isAutoCreate()) {
            // we must normalize it (to avoid having both \ and / in the name
            // which confuses java.io.File)
            String name = FileUtil.normalizePath(fileName);

            // use java.io.File to compute the file path
            File file = new File(name);
            String directory = file.getParent();
            boolean absolute = FileUtil.isAbsolute(file);
            if (directory != null) {
                if (operations instanceof FileOperations fileOperations) {
                    // check before the missing directories are created, as they could otherwise be created through a
                    // symbolic link outside the starting directory (buildDirectory itself is also used by consumer moves)
                    fileOperations.jailToStartingDirectory(file);
                }
                if (!operations.buildDirectory(directory, absolute)) {
                    LOG.debug("Cannot build directory [{}] (could be because of denied permissions)", directory);
                }
            }
        }

        // upload
        if (LOG.isTraceEnabled()) {
            LOG.trace("About to write [{}] to [{}] from exchange [{}]", fileName, getEndpoint(), exchange);
        }

        boolean success = operations.storeFile(fileName, exchange, -1);
        if (!success) {
            throw new GenericFileOperationFailedException("Error writing file [" + fileName + "]");
        }
        LOG.debug("Wrote [{}] to [{}]", fileName, getEndpoint());
    }

    public String createFileName(Exchange exchange) {
        String answer;

        Object overrule = exchange.getIn().getHeader(FileConstants.OVERRULE_FILE_NAME);

        // overrule takes precedence
        final Object value = getOverrule(exchange, overrule);

        // if we have an overrule then override the existing header to use the
        // overrule computed name from this point forward
        if (overrule != null) {
            exchange.getIn().setHeader(FileConstants.FILE_NAME, value);
        }

        if (value instanceof String str && StringHelper.hasStartToken(str, "simple")) {
            LOG.warn(
                    "Simple expression: {} detected in header: {} of type String. This feature has been removed (see CAMEL-6748).",
                    value, FileConstants.FILE_NAME);
        }

        // expression support
        Expression expression = endpoint.getFileName();
        if (value instanceof Expression expression1) {
            expression = expression1;
        }

        // evaluate the name as a String from the value
        final String name = evaluateName(exchange, expression, value);

        // compute path by adding endpoint starting directory
        String endpointPath = endpoint.getConfiguration().getDirectory();
        String baseDir = "";
        if (!endpointPath.isEmpty()) {
            // Its a directory so we should use it as a base path for the
            // filename
            // If the path isn't empty, we need to add a trailing / if it isn't
            // already there
            baseDir = endpointPath;
            boolean trailingSlash = endpointPath.endsWith("/") || endpointPath.endsWith("\\");
            if (!trailingSlash) {
                baseDir += getFileSeparator();
            }
        }
        if (name != null) {
            answer = baseDir + name;
        } else {
            // use a generated filename if no name provided
            answer = baseDir + endpoint.getGeneratedFileName(exchange.getIn());
        }

        if (endpoint.isJailStartingDirectory()) {
            jailedCheck(answer, baseDir);
        }

        if (endpoint.getConfiguration().needToNormalize()) {
            // must normalize path to cater for Windows and other OS
            answer = normalizePath(answer);
        }

        return answer;
    }

    private static Object getOverrule(Exchange exchange, Object overrule) {
        Object value;

        if (overrule != null) {
            if (overrule instanceof Expression) {
                value = overrule;
            } else {
                value = exchange.getContext().getTypeConverter().convertTo(String.class, exchange, overrule);
            }
        } else {
            value = exchange.getIn().getHeader(FileConstants.FILE_NAME);
        }
        return value;
    }

    private void jailedCheck(String answer, String baseDir) {
        // check for file must be within starting directory (need to compact
        // first as the name can be using relative paths via ../ etc), the way
        // the file system or the remote server resolves the path
        String compatchAnswer = GenericFileHelper.compactPathForContainment(answer, File.separatorChar);
        String compatchBaseDir = GenericFileHelper.compactPathForContainment(baseDir, File.separatorChar);
        boolean within;
        if (endpoint.getConfiguration().needToNormalize()) {
            if (baseDir.isEmpty() && !isStartingAtRootWithoutDirectory() && isAbsoluteLocalName(answer)) {
                // without a directory a file endpoint starts in the working directory of the JVM, which an absolute
                // name is not within
                within = false;
            } else {
                within = GenericFileHelper.isWithinDirectory(compatchAnswer, compatchBaseDir);
            }
        } else if (baseDir.isEmpty() && isAbsoluteName(answer)) {
            // without a directory a remote endpoint starts in the home directory of the login, which an absolute name
            // is not within
            within = false;
        } else {
            // the path is used on a remote server, which may take a backslash in it as part of a name, unless the
            // backslashes are replaced by / before the path is used
            within = GenericFileHelper.isWithinRemoteDirectory(answer, baseDir)
                    && (isBackslashNormalized() || !GenericFileHelper.isAmbiguousRemotePath(answer));
        }
        if (!within) {
            throw new IllegalArgumentException(
                    "Cannot write file with name: " + compatchAnswer
                                               + " as the filename is jailed to the starting directory: "
                                               + compatchBaseDir);
        }
    }

    /**
     * Whether a backslash in the name of a file to write is replaced by / before the name is used, so that it separates
     * segments as / does. Only consulted for an endpoint whose names are not normalized for the platform Camel runs on.
     */
    protected boolean isBackslashNormalized() {
        return false;
    }

    /**
     * Whether an endpoint without a directory starts in the root directory of the file system that it writes to, so
     * that a name starting at that root is within its starting directory. Only consulted for an endpoint whose names
     * are normalized for the platform Camel runs on. A file endpoint without a directory starts in the working
     * directory of the JVM, which an absolute name is not within.
     */
    protected boolean isStartingAtRootWithoutDirectory() {
        return false;
    }

    /**
     * Whether the name starts at a root: with a / or a \, or with a drive such as C:/ or C:\ that a server on Windows
     * takes as absolute. A name such as a:b.txt does not.
     */
    private static boolean isAbsoluteName(String name) {
        if (name.isEmpty()) {
            return false;
        }
        char first = name.charAt(0);
        if (first == '/' || first == '\\') {
            return true;
        }
        return hasDrive(name) && (name.length() == 2 || name.charAt(2) == '/' || name.charAt(2) == '\\');
    }

    /**
     * Whether the name of a file on the file system that Camel runs on starts at a root, as
     * {@link #isAbsoluteName(String)} tells. On Windows this also holds for any other name with a drive, such as
     * C:name, which is relative to the current directory of that drive, not to the working directory of the JVM.
     */
    private static boolean isAbsoluteLocalName(String name) {
        return isAbsoluteName(name) || FileUtil.isWindows() && hasDrive(name);
    }

    /**
     * Whether the name starts with a drive: a letter and a colon, such as C:.
     */
    private static boolean hasDrive(String name) {
        if (name.length() < 2 || name.charAt(1) != ':') {
            return false;
        }
        char first = name.charAt(0);
        return first >= 'a' && first <= 'z' || first >= 'A' && first <= 'Z';
    }

    private String evaluateName(Exchange exchange, Expression expression, Object value) {
        String name;
        if (expression != null) {
            LOG.trace("Filename evaluated as expression: {}", expression);
            name = expression.evaluate(exchange, String.class);
        } else {
            name = exchange.getContext().getTypeConverter().convertTo(String.class, exchange, value);
        }

        // flatten name
        if (name != null && endpoint.isFlatten()) {
            name = flattenName(name);
        }
        return name;
    }

    private static String flattenName(String name) {
        // check for both windows and unix separators
        int pos = Math.max(name.lastIndexOf('/'), name.lastIndexOf("\\"));
        if (pos != -1) {
            name = name.substring(pos + 1);
        }
        return name;
    }

    public String createTempFileName(Exchange exchange, String fileName) {
        String answer = fileName;

        String tempName;
        if (exchange.getIn().getHeader(FileConstants.FILE_NAME) == null) {
            // its a generated filename then add it to header so we can evaluate
            // the expression
            exchange.getIn().setHeader(FileConstants.FILE_NAME, FileUtil.stripPath(fileName));
            tempName = endpoint.getTempFileName().evaluate(exchange, String.class);
            // and remove it again after evaluation
            exchange.getIn().removeHeader(FileConstants.FILE_NAME);
        } else {
            tempName = endpoint.getTempFileName().evaluate(exchange, String.class);
        }

        // check for both windows and unix separators
        int pos = Math.max(answer.lastIndexOf('/'), answer.lastIndexOf("\\"));
        if (pos == -1) {
            // no path so use temp name as calculated
            answer = tempName;
        } else {
            // path should be prefixed before the temp name
            final String prefix = answer.substring(0, pos + 1);
            StringBuilder sb = new StringBuilder(tempName.length() + prefix.length() + 1);
            sb.append(prefix);
            sb.append(tempName);
            answer = sb.toString();
        }

        if (endpoint.getConfiguration().needToNormalize()) {
            // must normalize path to cater for Windows and other OS
            answer = normalizePath(answer);
        }

        // stack path in case the temporary file uses .. paths
        answer = FileUtil.compactPath(answer, getFileSeparator());

        return answer;
    }

    private FileLock acquireLock(String target) {
        // count the user before taking the lock, so the lock stays in the map while this exchange waits for it
        FileLock lock = locks.compute(target, (k, v) -> {
            FileLock answer = v != null ? v : new FileLock();
            answer.users++;
            return answer;
        });
        lock.lock.lock();
        return lock;
    }

    private void releaseLock(String target, FileLock lock) {
        lock.lock.unlock();
        locks.computeIfPresent(target, (k, v) -> {
            v.users--;
            return v.users == 0 ? null : v;
        });
    }

    private static final class FileLock {
        private final Lock lock = new ReentrantLock();
        // guarded by the map entry (compute / computeIfPresent)
        private int users;
    }

}
