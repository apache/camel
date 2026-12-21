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
import java.nio.file.attribute.PosixFilePermission;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Exchange;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.component.file.strategy.FileMoveExistingStrategy;
import org.apache.camel.component.file.strategy.FileProcessStrategyFactory;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Read and write files in a directory of the file system.
 */
@UriEndpoint(firstVersion = "1.0.0", scheme = "file", title = "File", syntax = "file:directoryName",
             category = { Category.FILE, Category.CORE }, headersClass = FileConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.FILE,
                                   description = "The file as read: a GenericFile (a java.io.File with preMove), which"
                                                 + " converts to text, bytes or a stream"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  byOption = @BodyType.When(option = "allowNullBody", value = "true",
                                                            carriers = {
                                                                    Carrier.NULL, Carrier.TEXT, Carrier.BYTES,
                                                                    Carrier.STREAM, Carrier.FILE }),
                                  description = "What converts to an InputStream: text, bytes, a stream or a file. A Map or"
                                                + " a List fails: marshal it first"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class FileEndpoint extends GenericFileEndpoint<File> {

    private static final Logger LOG = LoggerFactory.getLogger(FileEndpoint.class);

    private static final Integer CHMOD_WRITE_MASK = 02;
    private static final Integer CHMOD_READ_MASK = 04;
    private static final Integer CHMOD_EXECUTE_MASK = 01;
    private static final String PARAM_OPERATIONS = "operations";
    public static final String PARAM_FILE = "file";

    private final FileOperations operations = new FileOperations(this);

    @UriPath(name = "directoryName",
             description = "The starting directory: the consumer reads the files in it, and the producer writes the files"
                           + " in it (or in a subdirectory, when the file name has a path). A relative path is relative to"
                           + " the working directory of the JVM. The directory is fixed when the endpoint is created and"
                           + " cannot contain ${ } expressions: use the fileName option for a dynamic file name.")
    @Metadata(required = true)
    private File file;
    @UriParam(label = "advanced",
              description = "Whether to create missing directories one level at a time (File.mkdir for each level)"
                            + " instead of all levels in one call (File.mkdirs). Some file shares need this. When the"
                            + " chmodDirectory option is set, the directories are always created one level at a time.")
    protected boolean autoCreateStepwise;
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether to copy the file to the target and then delete the original when the file cannot be"
                            + " renamed (moved), for example when the target is on another file system. The copy is used"
                            + " after 3 failed rename attempts, which take about 2 seconds. Files are renamed, for example,"
                            + " by the move, preMove and moveFailed options of the consumer, and by the tempFileName and"
                            + " moveExisting options of the producer.")
    private boolean copyAndDeleteOnRenameFail = true;
    @UriParam(label = "advanced",
              description = "Whether to rename (move) files by copying them to the target and then deleting the original,"
                            + " instead of renaming them. Use it where the regular rename is unreliable, for example across"
                            + " file systems or on network shares. It takes precedence over copyAndDeleteOnRenameFail, which"
                            + " copies the file only after the rename attempts have failed.")
    private boolean renameUsingCopy;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer also reads hidden files, which are files whose name starts with a dot."
                            + " By default, they are skipped.")
    private boolean includeHiddenFiles;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer also reads hidden directories: directories whose name starts with a"
                            + " dot, or that the file system marks as hidden (such as with the hidden attribute on"
                            + " Windows). By default, they are skipped, also when the starting directory itself is hidden."
                            + " The .camel directory, where the consumer moves the processed files by default, is always"
                            + " skipped.")
    private boolean includeHiddenDirs;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer fails to start when the starting directory does not exist. The"
                            + " autoCreate option, which is enabled by default, creates the missing directory, so this only"
                            + " has an effect when autoCreate is false. The route then fails to start, so"
                            + " bridgeErrorHandler and onException cannot handle the missing directory: use"
                            + " directoryMustExist for that.")
    private boolean startingDirectoryMustExist;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer fails to start when the JVM cannot read and write the starting"
                            + " directory. It requires startingDirectoryMustExist to be true: the consumer fails to start"
                            + " when only this option is set.")
    private boolean startingDirectoryMustHaveAccess;
    @UriParam(label = "consumer,advanced",
              description = "Whether a poll fails when the starting directory does not exist (or is not a directory). By"
                            + " default, the poll then finds no files. Unlike startingDirectoryMustExist, which is checked"
                            + " when the consumer starts, this is checked on every poll.")
    private boolean directoryMustExist;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer sets the CamelFileContentType header to the content type of the file,"
                            + " as java.nio.file.Files.probeContentType detects it. The result depends on the platform and"
                            + " is usually based on the file name extension; it is null when the type cannot be"
                            + " determined.")
    private boolean probeContentType;
    @UriParam(label = "consumer,advanced",
              description = "A comma-separated list of file attributes that the consumer reads into the"
                            + " CamelFileExtendedAttributes header (a Map keyed by view:name). Each entry is a"
                            + " java.nio.file attribute name such as posix:permissions, posix:owner or"
                            + " basic:lastAccessTime. An entry view:*, such as posix:*, reads all the attributes of the"
                            + " view, * reads all the basic attributes, and a name without a view is a basic attribute."
                            + " The view must be supported by the file system.")
    private String extendedAttributes;
    @UriParam(label = "advanced", defaultValue = "REPORT",
              description = "What to do with malformed input and unmappable characters when a file is read or written with"
                            + " a charset. REPORT fails with a MalformedInputException or an UnmappableCharacterException."
                            + " REPLACE replaces the character with the replacement of the charset (U+FFFD when reading, '?'"
                            + " when writing ISO-8859-1 for example). IGNORE drops the character. The consumer uses it when"
                            + " the file content is read as text (such as a String or a Reader), and as an InputStream or"
                            + " byte[] when the charset option is set. The producer uses it only when the charset option is"
                            + " set. REPLACE and IGNORE change the data, so only use them when losing these characters is"
                            + " acceptable.")
    private CharsetErrorAction charsetErrorAction = CharsetErrorAction.REPORT;
    @Deprecated
    @Metadata(deprecationNote = "This option has had no effect since Camel 2.20 and will be removed in a future release.")
    @UriParam(label = "producer,advanced", defaultValue = "false",
              description = "Has no effect: the producer does not force (sync) the written data to the storage device."
                            + " Deprecated, to be removed in a future release.")
    private boolean forceWrites;
    @UriParam(label = "producer,advanced",
              description = "The POSIX permissions to set on each file that the producer writes, as three octal digits"
                            + " such as 644. A fourth leading digit, as in 0644, is ignored. Requires a file system that"
                            + " supports POSIX permissions.")
    private String chmod;
    @UriParam(label = "producer,advanced",
              description = "The POSIX permissions to set on each directory that the component creates (missing parent"
                            + " directories of a file the producer writes, and the starting directory created by"
                            + " autoCreate), as three octal digits such as 755. A fourth leading digit, as in 0755, is"
                            + " ignored. The directories are then created one level at a time. Requires a file system that"
                            + " supports POSIX permissions.")
    private String chmodDirectory;

    public FileEndpoint() {
    }

    public FileEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public FileConsumer createConsumer(Processor processor) throws Exception {
        ObjectHelper.notNull(operations, PARAM_OPERATIONS);
        ObjectHelper.notNull(file, "file");

        if (file.isFile()) {
            // file:order.json: the file component reads the files of a directory; a regular file as the directory
            // polled nothing and said nothing (CAMEL-24839)
            String parent = file.getParent() != null ? file.getParent() : ".";
            throw new IllegalArgumentException(
                    file + " is a file, not a directory: the file component reads the files of a directory."
                                               + " To read this one file use file:" + parent + "?fileName=" + file.getName()
                                               + " (as from:, or with pollEnrich)");
        }

        FileConsumer result = newFileConsumer(processor, operations);

        if (isDelete() && getMove() != null) {
            throw new IllegalArgumentException("You cannot set both delete=true and move options");
        }

        // if noop= true, then idempotent should also be configured
        if (isNoop() && !isIdempotentSet()) {
            LOG.info("Endpoint is configured with noop=true so forcing endpoint to be idempotent as well");
            setIdempotent(true);
        }

        // if idempotent and no repository set, then create a default one
        if (isIdempotentSet() && Boolean.TRUE.equals(isIdempotent()) && idempotentRepository == null) {
            LOG.info("Using default memory based idempotent repository with cache max size: {}", DEFAULT_IDEMPOTENT_CACHE_SIZE);
            idempotentRepository = MemoryIdempotentRepository.memoryIdempotentRepository(DEFAULT_IDEMPOTENT_CACHE_SIZE);
        }
        warnIfIdempotentOptionsUnused();
        warnIfConsumerOptionsConflict();

        if (ObjectHelper.isNotEmpty(getReadLock())) {
            readLockCheck();
        }

        // set max messages per poll
        result.setMaxMessagesPerPoll(getMaxMessagesPerPoll());
        result.setEagerLimitMaxMessagesPerPoll(isEagerMaxMessagesPerPoll());

        configureConsumer(result);
        return result;
    }

    private void readLockCheck() {
        // check if it's valid
        String valid = "none,markerFile,fileLock,rename,changed,idempotent,idempotent-changed,idempotent-rename";
        String[] arr = valid.split(",");
        boolean matched = Arrays.stream(arr).anyMatch(n -> n.equals(getReadLock()));
        if (!matched) {
            throw new IllegalArgumentException("ReadLock invalid: " + getReadLock() + ", must be one of: " + valid);
        }
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        ObjectHelper.notNull(operations, PARAM_OPERATIONS);
        ObjectHelper.notNull(file, PARAM_FILE);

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

    @Override
    public GenericFileProducer<File> createProducer() throws Exception {
        ObjectHelper.notNull(operations, PARAM_OPERATIONS);

        // you cannot use temp file and file exists append
        if (getFileExist() == GenericFileExist.Append && (getTempPrefix() != null || getTempFileName() != null)) {
            throw new IllegalArgumentException("You cannot set both fileExist=Append and tempPrefix/tempFileName options");
        }

        // ensure fileExist and moveExisting are configured correctly if in use
        if (getFileExist() == GenericFileExist.Move && getMoveExisting() == null) {
            throw new IllegalArgumentException("You must configure moveExisting option when fileExist=Move");
        } else if (getMoveExisting() != null && getFileExist() != GenericFileExist.Move) {
            throw new IllegalArgumentException("You must configure fileExist=Move when moveExisting has been set");
        }
        if (this.getMoveExistingFileStrategy() == null) {
            this.setMoveExistingFileStrategy(createDefaultMoveExistingFileStrategy());
        }
        return new GenericFileProducer<>(this, operations);
    }

    @Override
    public Exchange createExchange(GenericFile<File> file) {
        Exchange exchange = createExchange();
        if (file != null) {
            file.bindToExchange(exchange, probeContentType);
        }
        return exchange;
    }

    /**
     * Strategy to create a new {@link FileConsumer}
     *
     * @param  processor  the given processor
     * @param  operations file operations
     * @return            the created consumer
     */
    protected FileConsumer newFileConsumer(Processor processor, GenericFileOperations<File> operations) {
        return new FileConsumer(
                this, processor, operations, processStrategy != null ? processStrategy : createGenericFileStrategy());
    }

    /**
     * Default Existing File Move Strategy
     *
     * @return the default implementation for file component
     */
    private FileMoveExistingStrategy createDefaultMoveExistingFileStrategy() {
        return new GenericFileDefaultMoveExistingFileStrategy();
    }

    @Override
    protected GenericFileProcessStrategy<File> createGenericFileStrategy() {
        return new FileProcessStrategyFactory().createGenericFileProcessStrategy(getCamelContext(), getParamsAsMap());
    }

    public File getFile() {
        return file;
    }

    /**
     * The starting directory: the consumer reads the files in it, and the producer writes the files in it (or in a
     * subdirectory, when the file name has a path). A relative path is relative to the working directory of the JVM.
     * The directory is fixed when the endpoint is created and cannot contain ${ } expressions: use the fileName option
     * for a dynamic file name.
     */
    public void setFile(File file) {
        this.file = file;
        // update configuration as well
        getConfiguration().setDirectory(FileUtil.isAbsolute(file) ? file.getAbsolutePath() : file.getPath());
    }

    @Override
    public String getScheme() {
        return "file";
    }

    @Override
    protected String createEndpointUri() {
        return getFile().toURI().toString();
    }

    @Override
    public char getFileSeparator() {
        return File.separatorChar;
    }

    @Override
    public boolean isAbsolute(String name) {
        // relative or absolute path?
        return FileUtil.isAbsolute(new File(name));
    }

    @Override
    public boolean isHiddenFilesEnabled() {
        return includeHiddenFiles;
    }

    public boolean isAutoCreateStepwise() {
        return autoCreateStepwise;
    }

    /**
     * Whether to create missing directories one level at a time (File.mkdir for each level) instead of all levels in
     * one call (File.mkdirs). Some file shares need this. When the chmodDirectory option is set, the directories are
     * always created one level at a time.
     */
    public void setAutoCreateStepwise(boolean autoCreateStepwise) {
        this.autoCreateStepwise = autoCreateStepwise;
    }

    public boolean isCopyAndDeleteOnRenameFail() {
        return copyAndDeleteOnRenameFail;
    }

    /**
     * Whether to copy the file to the target and then delete the original when the file cannot be renamed (moved), for
     * example when the target is on another file system. The copy is used after 3 failed rename attempts, which take
     * about 2 seconds. Files are renamed, for example, by the move, preMove and moveFailed options of the consumer, and
     * by the tempFileName and moveExisting options of the producer.
     */
    public void setCopyAndDeleteOnRenameFail(boolean copyAndDeleteOnRenameFail) {
        this.copyAndDeleteOnRenameFail = copyAndDeleteOnRenameFail;
    }

    public boolean isRenameUsingCopy() {
        return renameUsingCopy;
    }

    /**
     * Whether to rename (move) files by copying them to the target and then deleting the original, instead of renaming
     * them. Use it where the regular rename is unreliable, for example across file systems or on network shares. It
     * takes precedence over copyAndDeleteOnRenameFail, which copies the file only after the rename attempts have
     * failed.
     */
    public void setRenameUsingCopy(boolean renameUsingCopy) {
        this.renameUsingCopy = renameUsingCopy;
    }

    public boolean isIncludeHiddenFiles() {
        return includeHiddenFiles;
    }

    /**
     * Whether the consumer also reads hidden files, which are files whose name starts with a dot. By default, they are
     * skipped.
     */
    public void setIncludeHiddenFiles(boolean includeHiddenFiles) {
        this.includeHiddenFiles = includeHiddenFiles;
    }

    public boolean isIncludeHiddenDirs() {
        return includeHiddenDirs;
    }

    /**
     * Whether the consumer also reads hidden directories: directories whose name starts with a dot, or that the file
     * system marks as hidden (such as with the hidden attribute on Windows). By default, they are skipped, also when
     * the starting directory itself is hidden. The .camel directory, where the consumer moves the processed files by
     * default, is always skipped.
     */
    public void setIncludeHiddenDirs(boolean includeHiddenDirs) {
        this.includeHiddenDirs = includeHiddenDirs;
    }

    public boolean isStartingDirectoryMustExist() {
        return startingDirectoryMustExist;
    }

    /**
     * Whether the consumer fails to start when the starting directory does not exist. The autoCreate option, which is
     * enabled by default, creates the missing directory, so this only has an effect when autoCreate is false. The route
     * then fails to start, so bridgeErrorHandler and onException cannot handle the missing directory: use
     * directoryMustExist for that.
     */
    public void setStartingDirectoryMustExist(boolean startingDirectoryMustExist) {
        this.startingDirectoryMustExist = startingDirectoryMustExist;
    }

    public boolean isStartingDirectoryMustHaveAccess() {
        return startingDirectoryMustHaveAccess;
    }

    /**
     * Whether the consumer fails to start when the JVM cannot read and write the starting directory. It requires
     * startingDirectoryMustExist to be true: the consumer fails to start when only this option is set.
     */
    public void setStartingDirectoryMustHaveAccess(boolean startingDirectoryMustHaveAccess) {
        this.startingDirectoryMustHaveAccess = startingDirectoryMustHaveAccess;
    }

    public boolean isDirectoryMustExist() {
        return directoryMustExist;
    }

    /**
     * Whether a poll fails when the starting directory does not exist (or is not a directory). By default, the poll
     * then finds no files. Unlike startingDirectoryMustExist, which is checked when the consumer starts, this is
     * checked on every poll.
     */
    public void setDirectoryMustExist(boolean directoryMustExist) {
        this.directoryMustExist = directoryMustExist;
    }

    @Deprecated
    public boolean isForceWrites() {
        return forceWrites;
    }

    /**
     * Has no effect: the producer does not force (sync) the written data to the storage device. Deprecated, to be
     * removed in a future release.
     *
     * @deprecated This option has had no effect since Camel 2.20 and will be removed in a future release.
     */
    @Deprecated
    public void setForceWrites(boolean forceWrites) {
        this.forceWrites = forceWrites;
    }

    public boolean isProbeContentType() {
        return probeContentType;
    }

    /**
     * Whether the consumer sets the CamelFileContentType header to the content type of the file, as
     * java.nio.file.Files.probeContentType detects it. The result depends on the platform and is usually based on the
     * file name extension; it is null when the type cannot be determined.
     */
    public void setProbeContentType(boolean probeContentType) {
        this.probeContentType = probeContentType;
    }

    public String getExtendedAttributes() {
        return extendedAttributes;
    }

    /**
     * A comma-separated list of file attributes that the consumer reads into the CamelFileExtendedAttributes header (a
     * Map keyed by view:name). Each entry is a java.nio.file attribute name such as posix:permissions, posix:owner or
     * basic:lastAccessTime. An entry view:*, such as posix:*, reads all the attributes of the view, * reads all the
     * basic attributes, and a name without a view is a basic attribute. The view must be supported by the file system.
     */
    public void setExtendedAttributes(String extendedAttributes) {
        this.extendedAttributes = extendedAttributes;
    }

    public CharsetErrorAction getCharsetErrorAction() {
        return charsetErrorAction;
    }

    /**
     * What to do with malformed input and unmappable characters when a file is read or written with a charset. REPORT
     * fails with a MalformedInputException or an UnmappableCharacterException. REPLACE replaces the character with the
     * replacement of the charset (U+FFFD when reading, '?' when writing ISO-8859-1 for example). IGNORE drops the
     * character. The consumer uses it when the file content is read as text (such as a String or a Reader), and as an
     * InputStream or byte[] when the charset option is set. The producer uses it only when the charset option is set.
     * REPLACE and IGNORE change the data, so only use them when losing these characters is acceptable.
     */
    public void setCharsetErrorAction(CharsetErrorAction charsetErrorAction) {
        this.charsetErrorAction = charsetErrorAction;
    }

    /**
     * Chmod value must be between 000 and 777; If there is a leading digit like in 0755 we will ignore it.
     */
    public boolean chmodPermissionsAreValid(String chmod) {
        if (chmod == null || chmod.length() < 3 || chmod.length() > 4) {
            return false;
        }
        // if 4 digits chop off leading one
        String permissionsString = chmod.trim().substring(chmod.length() - 3);
        for (int i = 0; i < permissionsString.length(); i++) {
            char c = permissionsString.charAt(i);
            if (!Character.isDigit(c) || Integer.parseInt(Character.toString(c)) > 7) {
                return false;
            }
        }
        return true;
    }

    public Set<PosixFilePermission> getPermissions() {
        Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
        if (ObjectHelper.isEmpty(chmod)) {
            return permissions;
        }

        String chmodString = chmod.substring(chmod.length() - 3); // if 4 digits
                                                                 // chop off
                                                                 // leading one

        int ownerValue = Integer.parseInt(chmodString.substring(0, 1));
        int groupValue = Integer.parseInt(chmodString.substring(1, 2));
        int othersValue = Integer.parseInt(chmodString.substring(2, 3));

        if ((ownerValue & CHMOD_WRITE_MASK) > 0) {
            permissions.add(PosixFilePermission.OWNER_WRITE);
        }
        if ((ownerValue & CHMOD_READ_MASK) > 0) {
            permissions.add(PosixFilePermission.OWNER_READ);
        }
        if ((ownerValue & CHMOD_EXECUTE_MASK) > 0) {
            permissions.add(PosixFilePermission.OWNER_EXECUTE);
        }

        if ((groupValue & CHMOD_WRITE_MASK) > 0) {
            permissions.add(PosixFilePermission.GROUP_WRITE);
        }
        if ((groupValue & CHMOD_READ_MASK) > 0) {
            permissions.add(PosixFilePermission.GROUP_READ);
        }
        if ((groupValue & CHMOD_EXECUTE_MASK) > 0) {
            permissions.add(PosixFilePermission.GROUP_EXECUTE);
        }

        // NOTE: the user is explicitly setting the permissions
        if ((othersValue & CHMOD_WRITE_MASK) > 0) {
            permissions.add(PosixFilePermission.OTHERS_WRITE); // NOSONAR
        }
        if ((othersValue & CHMOD_READ_MASK) > 0) {
            permissions.add(PosixFilePermission.OTHERS_READ); // NOSONAR
        }
        if ((othersValue & CHMOD_EXECUTE_MASK) > 0) {
            permissions.add(PosixFilePermission.OTHERS_EXECUTE); // NOSONAR
        }

        return permissions;
    }

    public String getChmod() {
        return chmod;
    }

    /**
     * The POSIX permissions to set on each file that the producer writes, as three octal digits such as 644. A fourth
     * leading digit, as in 0644, is ignored. Requires a file system that supports POSIX permissions.
     */
    public void setChmod(String chmod) {
        if (ObjectHelper.isNotEmpty(chmod) && chmodPermissionsAreValid(chmod)) {
            this.chmod = chmod.trim();
        } else {
            throw new IllegalArgumentException("chmod option [" + chmod + "] is not valid");
        }
    }

    public Set<PosixFilePermission> getDirectoryPermissions() {
        Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
        if (ObjectHelper.isEmpty(chmodDirectory)) {
            return permissions;
        }

        // if 4 digits chop off leading one
        String chmodString = chmodDirectory.substring(chmodDirectory.length() - 3);

        int ownerValue = Integer.parseInt(chmodString.substring(0, 1));
        int groupValue = Integer.parseInt(chmodString.substring(1, 2));
        int othersValue = Integer.parseInt(chmodString.substring(2, 3));

        if ((ownerValue & CHMOD_WRITE_MASK) > 0) {
            permissions.add(PosixFilePermission.OWNER_WRITE);
        }
        if ((ownerValue & CHMOD_READ_MASK) > 0) {
            permissions.add(PosixFilePermission.OWNER_READ);
        }
        if ((ownerValue & CHMOD_EXECUTE_MASK) > 0) {
            permissions.add(PosixFilePermission.OWNER_EXECUTE);
        }

        if ((groupValue & CHMOD_WRITE_MASK) > 0) {
            permissions.add(PosixFilePermission.GROUP_WRITE);
        }
        if ((groupValue & CHMOD_READ_MASK) > 0) {
            permissions.add(PosixFilePermission.GROUP_READ);
        }
        if ((groupValue & CHMOD_EXECUTE_MASK) > 0) {
            permissions.add(PosixFilePermission.GROUP_EXECUTE);
        }

        // NOTE: the user is explicitly setting the permissions
        if ((othersValue & CHMOD_WRITE_MASK) > 0) {
            permissions.add(PosixFilePermission.OTHERS_WRITE); // NOSONAR
        }
        if ((othersValue & CHMOD_READ_MASK) > 0) {
            permissions.add(PosixFilePermission.OTHERS_READ); // NOSONAR
        }
        if ((othersValue & CHMOD_EXECUTE_MASK) > 0) {
            permissions.add(PosixFilePermission.OTHERS_EXECUTE); // NOSONAR
        }

        return permissions;
    }

    public String getChmodDirectory() {
        return chmodDirectory;
    }

    /**
     * The POSIX permissions to set on each directory that the component creates (missing parent directories of a file
     * the producer writes, and the starting directory created by autoCreate), as three octal digits such as 755. A
     * fourth leading digit, as in 0755, is ignored. The directories are then created one level at a time. Requires a
     * file system that supports POSIX permissions.
     */
    public void setChmodDirectory(String chmodDirectory) {
        if (ObjectHelper.isNotEmpty(chmodDirectory) && chmodPermissionsAreValid(chmodDirectory)) {
            this.chmodDirectory = chmodDirectory.trim();
        } else {
            throw new IllegalArgumentException("chmodDirectory option [" + chmodDirectory + "] is not valid");
        }
    }

}
