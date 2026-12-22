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
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.component.file.consumer.DirectoryEntriesResumeAdapter;
import org.apache.camel.component.file.consumer.FileOffsetResumeAdapter;
import org.apache.camel.resume.ResumeAdapter;
import org.apache.camel.resume.ResumeAware;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.support.resume.Resumables;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.function.Suppliers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * File consumer.
 */
public class FileConsumer extends GenericFileConsumer<File> implements ResumeAware<ResumeStrategy> {

    private static final Logger LOG = LoggerFactory.getLogger(FileConsumer.class);
    // the files of the directory, when it is read one entry at a time (only used to look up done files)
    private static final File[] NO_FILES = new File[0];
    private ResumeStrategy resumeStrategy;
    private final String endpointPath;
    private Set<String> extendedAttributes;
    // the starting directory with its symbolic links resolved, computed once per poll
    private volatile Path resolvedStartingDirectory;

    public FileConsumer(FileEndpoint endpoint, Processor processor, GenericFileOperations<File> operations,
                        GenericFileProcessStrategy<File> processStrategy) {
        super(endpoint, processor, operations, processStrategy);
        this.endpointPath = endpoint.getConfiguration().getDirectory();

        if (endpoint.getExtendedAttributes() != null) {
            List<String> attributes = Arrays.asList(endpoint.getExtendedAttributes().split(","));
            this.extendedAttributes = new HashSet<>(attributes);
        }
    }

    @Override
    protected Exchange createExchange(GenericFile<File> file) {
        Exchange exchange = createExchange(true);
        if (file != null) {
            file.bindToExchange(exchange, getEndpoint().isProbeContentType());
        }
        return exchange;
    }

    @Override
    protected boolean isWithinStartingDirectory(String absoluteFilePath) {
        // a local listing entry is a single path segment, but it can be a symbolic link to a file or to a directory
        // (entered with recursive) whose target lies outside the starting directory, so compare the resolved paths
        // a file that is not a link (nor below a link) needs no resolving; otherwise the starting directory is resolved
        // once per poll, and the file on every poll (one toRealPath per file)
        if (GenericFileHelper.isExistingBelowWithoutLinks(Path.of(absoluteFilePath), getEndpoint().getFile().toPath())) {
            return true;
        }
        try {
            Path startingDirectory = resolvedStartingDirectory;
            if (startingDirectory == null) {
                startingDirectory = GenericFileHelper.resolveExistingPathSegments(getEndpoint().getFile().toPath());
                resolvedStartingDirectory = startingDirectory;
            }
            return GenericFileHelper.resolveExistingPathSegments(Path.of(absoluteFilePath)).startsWith(startingDirectory);
        } catch (IOException e) {
            // such as a dangling symbolic link
            LOG.debug("Cannot resolve file: {} against the starting directory due to: {}", absoluteFilePath,
                    e.getMessage());
            return false;
        }
    }

    @Override
    protected boolean isValidFile(
            Exchange dynamic,
            Supplier<GenericFile<File>> file, String name, String absoluteFilePath,
            Supplier<String> relativeFilePath, boolean isDirectory, File[] files) {
        if (!super.isValidFile(dynamic, file, name, absoluteFilePath, relativeFilePath, isDirectory, files)) {
            return false;
        }
        if (isDirectory) {
            return true;
        }
        // CAMEL-25778: TOCTOU guard — after super.isValidFile() added the file to the
        // in-progress repository, a concurrent async-commit thread may have already moved
        // the file away (e.g. to .camel). Use a plain File.exists() check (no network cost)
        // to detect this; if the file is gone, undo the in-progress claim and drop the
        // eagerly-added idempotent key so the file is not routed a second time.
        if (!new File(absoluteFilePath).exists()) {
            LOG.debug("Skipping file as it no longer exists (already committed by another thread): {}", name);
            getEndpoint().getInProgressRepository().remove(absoluteFilePath);
            // Drop the eager idempotent key so a future file with the same name is not
            // permanently blacklisted (mirrors the key resolution in notUnique()).
            if (Boolean.TRUE.equals(getEndpoint().isIdempotent()) && getEndpoint().isIdempotentEager()
                    && getEndpoint().getIdempotentRepository() != null) {
                removeExcessiveIdempotentFile(file.get(), dynamic);
            }
            return false;
        }
        return true;
    }

    private boolean pollDirectory(Exchange dynamic, File directory, List<GenericFile<File>> fileList, int depth) {
        depth++;

        if (LOG.isTraceEnabled()) {
            LOG.trace("Polling directory: {}, absolute path: {}", directory.getPath(), directory.getAbsolutePath());
        }
        if (canStopListingAtLimit()) {
            Path path = toPath(directory);
            if (path != null) {
                return pollDirectoryLazily(dynamic, directory, path, fileList, depth);
            }
        }
        final File[] files = listFiles(directory);
        if (files == null || files.length == 0) {
            return true;
        }

        if (getEndpoint().isPreSort()) {
            Arrays.sort(files, preSortComparator(getEndpoint().getPreSort()));
        }

        if (processPolledFiles(dynamic, fileList, depth, files)) {
            return false;
        }

        return true;
    }

    /**
     * Polls the directory reading it one entry at a time, and stops reading it once the maxMessagesPerPoll limit is
     * hit, rather than listing the whole directory first.
     */
    private boolean pollDirectoryLazily(
            Exchange dynamic, File directory, Path path, List<GenericFile<File>> fileList, int depth) {
        if (!getEndpoint().isIncludeHiddenDirs() && isHiddenDirectory(directory)) {
            return true;
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
            for (Path entry : entries) {
                // the same file as File.listFiles() returns
                File file = new File(directory, entry.getFileName().toString());
                if (pollFile(dynamic, fileList, depth, file, NO_FILES)) {
                    return false;
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            // as File.listFiles() returns no files when the directory cannot be read
            LOG.debug("Cannot list directory: {} due to: {}", directory, e.getMessage());
        }
        return true;
    }

    private static Path toPath(File directory) {
        try {
            return directory.toPath();
        } catch (InvalidPathException e) {
            // listed with File.listFiles() instead
            return null;
        }
    }

    private boolean processPolledFiles(Exchange dynamic, List<GenericFile<File>> fileList, int depth, File[] files) {
        for (File file : files) {
            if (pollFile(dynamic, fileList, depth, file, files)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Polls a listed file or directory.
     *
     * @return <code>true</code> to stop polling, as the maxMessagesPerPoll limit is hit
     */
    private boolean pollFile(Exchange dynamic, List<GenericFile<File>> fileList, int depth, File file, File[] files) {
        // check if we can continue polling in files
        if (!canPollMoreFiles(fileList)) {
            return true;
        }

        // trace log as Windows/Unix can have different views what the file is
        if (LOG.isTraceEnabled()) {
            LOG.trace("Found file: {} [isAbsolute: {}, isDirectory: {}, isFile: {}, isHidden: {}]", file, file.isAbsolute(),
                    file.isDirectory(), file.isFile(),
                    file.isHidden());
        }

        // creates a generic file
        Supplier<GenericFile<File>> gf = Suppliers.memorize(() -> {
            GenericFile<File> answer
                    = asGenericFile(endpointPath, file, getEndpoint().getCharset(), getEndpoint().isProbeContentType());
            // the type converter reads the content, so the file carries how to handle characters it cannot decode
            answer.setCharsetErrorAction(getEndpoint().getCharsetErrorAction());
            return answer;
        });

        if (resumeStrategy != null) {
            final ResumeAdapter adapter = setupResumeStrategy(gf.get());
            if (adapter instanceof DirectoryEntriesResumeAdapter directoryEntriesResumeAdapter) {
                LOG.trace("Running the resume process for file {}", file);
                if (directoryEntriesResumeAdapter.resume(file)) {
                    LOG.trace("Skipping file {} because it has been marked previously consumed", file);
                    return false;
                }
            }
        }

        return processEntry(dynamic, fileList, depth, file, gf, files);
    }

    private boolean processEntry(
            Exchange dynamic,
            List<GenericFile<File>> fileList, int depth, File file, Supplier<GenericFile<File>> gf, File[] files) {
        if (file.isDirectory()) {
            return processDirectoryEntry(dynamic, fileList, depth, file, gf, files);
        } else {
            processFileEntry(dynamic, fileList, depth, file, gf, files);

        }
        return false;
    }

    private void processFileEntry(
            Exchange dynamic,
            List<GenericFile<File>> fileList, int depth, File file, Supplier<GenericFile<File>> gf, File[] files) {
        // Windows can report false to a file on a share so regard it
        // always as a file (if it is not a directory)
        if (depth >= endpoint.minDepth) {
            boolean valid
                    = isValidFile(dynamic, gf, file.getName(), file.getAbsolutePath(),
                            getRelativeFilePath(endpointPath, null, null, file),
                            false, files);
            if (valid) {
                LOG.trace("Adding valid file: {}", file);
                if (extendedAttributes != null) {
                    Path path = file.toPath();
                    Map<String, Object> allAttributes = new HashMap<>();
                    for (String attribute : extendedAttributes) {
                        readAttributes(file, path, allAttributes, attribute);
                    }
                    gf.get().setExtendedAttributes(allAttributes);
                }
                fileList.add(gf.get());
            }
        }
    }

    private boolean processDirectoryEntry(
            Exchange dynamic,
            List<GenericFile<File>> fileList, int depth, File file, Supplier<GenericFile<File>> gf, File[] files) {
        if (endpoint.isRecursive() && depth < endpoint.getMaxDepth()) {
            boolean valid
                    = isValidFile(dynamic, gf, file.getName(), file.getAbsolutePath(),
                            getRelativeFilePath(endpointPath, null, null, file),
                            true, files);
            if (valid) {
                boolean canPollMore = pollDirectory(dynamic, file, fileList, depth);
                return !canPollMore;
            }
        }
        return false;
    }

    private ResumeAdapter setupResumeStrategy(GenericFile<File> gf) {
        ResumeAdapter adapter = resumeStrategy.getAdapter();
        LOG.trace("Checking the resume adapter: {}", adapter);
        if (adapter instanceof FileOffsetResumeAdapter fileOffsetResumeAdapter) {
            LOG.trace("The resume adapter is for offsets: {}", adapter);
            fileOffsetResumeAdapter.setResumePayload(gf);
            adapter.resume();
        }
        return adapter;
    }

    @Override
    protected boolean pollDirectory(Exchange dynamic, String fileName, List<GenericFile<File>> fileList, int depth) {
        LOG.trace("pollDirectory from fileName: {}", fileName);

        // resolved again on the first check of this poll, as the starting directory can be replaced between polls
        resolvedStartingDirectory = null;

        File directory = new File(fileName);
        if (!directory.exists() || !directory.isDirectory()) {
            LOG.debug("Cannot poll as directory does not exist or its not a directory: {}", directory);
            if (getEndpoint().isDirectoryMustExist()) {
                throw new GenericFileOperationFailedException("Directory does not exist: " + directory);
            }
            return true;
        }

        return pollDirectory(dynamic, directory, fileList, depth);
    }

    private File[] listFiles(File directory) {
        if (!getEndpoint().isIncludeHiddenDirs() && isHiddenDirectory(directory)) {
            return null;
        }
        final File[] dirFiles = directory.listFiles();

        if (dirFiles == null || dirFiles.length == 0) {
            // no files in this directory to poll
            if (LOG.isTraceEnabled()) {
                LOG.trace("No files found in directory: {}", directory.getPath());
            }
            return null;
        } else {
            // we found some files
            if (LOG.isTraceEnabled()) {
                LOG.trace("Found {} in directory: {}", dirFiles.length, directory.getPath());
            }
        }

        return dirFiles;
    }

    private void readAttributes(File file, Path path, Map<String, Object> allAttributes, String attribute) {
        try {
            String prefix = null;
            if (attribute.endsWith(":*")) {
                prefix = attribute.substring(0, attribute.length() - 1);
            } else if (attribute.equals("*")) {
                prefix = "basic:";
            }

            if (ObjectHelper.isNotEmpty(prefix)) {
                Map<String, Object> attributes = Files.readAttributes(path, attribute);
                if (attributes != null) {
                    for (Map.Entry<String, Object> entry : attributes.entrySet()) {
                        allAttributes.put(prefix + entry.getKey(), entry.getValue());
                    }
                }
            } else if (!attribute.contains(":")) {
                allAttributes.put("basic:" + attribute, Files.getAttribute(path, attribute));
            } else {
                allAttributes.put(attribute, Files.getAttribute(path, attribute));
            }
        } catch (IOException e) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Unable to read attribute {} on file {}", attribute, file, e);
            }
        }
    }

    @Override
    protected boolean isMatched(Supplier<GenericFile<File>> file, String doneFileName, File[] files) {
        String onlyName = FileUtil.stripPath(doneFileName);
        // the done file name must be among the files
        for (File f : files) {
            if (f.getName().equals(onlyName)) {
                return true;
            }
        }
        LOG.trace("Done file: {} does not exist", doneFileName);
        return false;
    }

    /**
     * Creates a new {@code GenericFile<File>} based on the given file.
     *
     * @param  endpointPath     the starting directory the endpoint was configured with
     * @param  file             the source file
     * @param  probeContentType whether to probe the content type of the file or not
     * @return                  wrapped as a GenericFile
     */
    public static GenericFile<File> asGenericFile(String endpointPath, File file, String charset, boolean probeContentType) {
        GenericFile<File> answer = new GenericFile<>(probeContentType);
        // use file specific binding
        answer.setBinding(new FileBinding());

        answer.setCharset(charset);
        answer.setEndpointPath(endpointPath);
        answer.setFile(file);
        answer.setFileNameOnly(file.getName());
        answer.setDirectory(file.isDirectory());
        // must use FileUtil.isAbsolute to have consistent check for whether the
        // file is
        // absolute or not. As windows do not consider \ paths as absolute where
        // as all
        // other OS platforms will consider \ as absolute. The logic in Camel
        // mandates
        // that we align this for all OS. That is why we must use
        // FileUtil.isAbsolute
        // to return a consistent answer for all OS platforms.
        answer.setAbsolute(FileUtil.isAbsolute(file));
        answer.setAbsoluteFilePath(file.getAbsolutePath());

        // file length and last modified are loaded lazily
        answer.setFileLengthSupplier(file::length);
        answer.setLastModifiedSupplier(file::lastModified);

        // compute the file path as relative to the starting directory
        File path;
        String endpointNormalizedSep = FileUtil.normalizePath(endpointPath) + File.separator;
        String p = file.getPath();
        if (p.startsWith(endpointNormalizedSep)) {
            p = p.substring(endpointNormalizedSep.length());
        }
        path = new File(p);

        if (path.getParent() != null) {
            answer.setRelativeFilePath(path.getParent() + File.separator + file.getName());
        } else {
            answer.setRelativeFilePath(path.getName());
        }

        // the file name should be the relative path
        answer.setFileName(answer.getRelativeFilePath());

        // use file as body as we have converters if needed as stream
        answer.setBody(file);
        return answer;
    }

    @Override
    protected Supplier<String> getRelativeFilePath(String endpointPath, String path, String absolutePath, File file) {
        return () -> {
            File f;
            String endpointNormalizedSep = FileUtil.normalizePath(endpointPath) + File.separator;
            String p = file.getPath();
            if (p.startsWith(endpointNormalizedSep)) {
                p = p.substring(endpointNormalizedSep.length());
            }
            f = new File(p);

            String answer;
            if (f.getParent() != null) {
                answer = f.getParent() + File.separator + file.getName();
            } else {
                answer = f.getName();
            }
            return answer;
        };
    }

    @Override
    protected void updateFileHeaders(GenericFile<File> file, Message message) {
        File upToDateFile = file.getFile();
        if (fileHasMoved(file)) {
            upToDateFile = new File(file.getAbsoluteFilePath());
        }
        long length = upToDateFile.length();
        long modified = upToDateFile.lastModified();
        file.setFileLength(length);
        file.setLastModified(modified);
        if (length >= 0) {
            message.setHeader(FileConstants.FILE_LENGTH, length);
        }
        if (modified >= 0) {
            message.setHeader(FileConstants.FILE_LAST_MODIFIED, modified);
        }

        message.setHeader(FileConstants.INITIAL_OFFSET, Resumables.of(upToDateFile, file.getLastOffsetValue()));
    }

    @Override
    public FileEndpoint getEndpoint() {
        return (FileEndpoint) super.getEndpoint();
    }

    /**
     * Whether the directory is hidden: java.io.File.isHidden only looks at whether the name starts with a dot, so the
     * current directory (file:. or file:./) and the parent directory (..) would count as hidden and the consumer would
     * never deliver a file from them (CAMEL-24835).
     */
    private static boolean isHiddenDirectory(File directory) {
        String name = directory.getName();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return false;
        }
        return directory.isHidden();
    }

    @Override
    protected boolean isMatchedHiddenFile(Supplier<GenericFile<File>> file, String name, boolean isDirectory) {
        if (isDirectory) {
            if (!name.startsWith(".")) {
                return true;
            }
            return getEndpoint().isIncludeHiddenDirs() && !FileConstants.DEFAULT_SUB_FOLDER.equals(name);
        }

        if (getEndpoint().isIncludeHiddenFiles()) {
            return true;
        } else {
            return super.isMatchedHiddenFile(file, name, isDirectory);
        }
    }

    private boolean fileHasMoved(GenericFile<File> file) {
        // GenericFile's absolute path is always up to date whereas the
        // underlying file is not
        return !file.getFile().getAbsolutePath().equals(file.getAbsoluteFilePath());
    }

    @Override
    protected void doStart() throws Exception {
        if (resumeStrategy != null) {
            resumeStrategy.loadCache();
        }

        // turn off scheduler first, so autoCreate is handled before scheduler
        // starts
        boolean startScheduler = isStartScheduler();
        setStartScheduler(false);
        try {
            super.doStart();

            // auto create starting directory if needed
            File file = getEndpoint().getFile();
            if (!file.exists() && !file.isDirectory()) {
                tryCreateDirectory(file);
            }
            // ensure directory can be read
            tryReadingStartDirectory(file);
        } finally {
            setStartScheduler(startScheduler);
        }
        // start the scheduler only when the consumer started: after a failed start there is no scheduler, and
        // starting it would replace the cause of the failure with a NullPointerException
        if (startScheduler) {
            startScheduler();
        }
    }

    private void tryCreateDirectory(File file) throws FileNotFoundException {
        if (getEndpoint().isAutoCreate()) {
            doCreateStartDirectory(file);
        } else if (getEndpoint().isStartingDirectoryMustExist()) {
            throw new FileNotFoundException("Starting directory does not exist: " + file);
        }
    }

    private void doCreateStartDirectory(File file) {
        LOG.debug("Creating non existing starting directory: {}", file);
        boolean absolute = FileUtil.isAbsolute(file);
        boolean created = operations.buildDirectory(file.getPath(), absolute);
        if (!created) {
            LOG.warn("Cannot auto create starting directory: {}", file);
        } else {
            // CAMEL-24855: INFO so the log says why the consumer is waiting on an empty directory
            LOG.info("Auto-created starting directory: {}; waiting for files", file);
        }
    }

    private void tryReadingStartDirectory(File file) throws IOException {
        if (!getEndpoint().isStartingDirectoryMustExist() && getEndpoint().isStartingDirectoryMustHaveAccess()) {
            throw new IllegalArgumentException(
                    "You cannot set startingDirectoryMustHaveAccess=true without setting startingDirectoryMustExist=true");
        } else if (getEndpoint().isStartingDirectoryMustExist() && getEndpoint().isStartingDirectoryMustHaveAccess()) {
            if (!file.canRead() || !file.canWrite()) {
                throw new IOException("Starting directory permission denied: " + file);
            }
        }
    }

    @Override
    public ResumeStrategy getResumeStrategy() {
        return resumeStrategy;
    }

    @Override
    public void setResumeStrategy(ResumeStrategy resumeStrategy) {
        this.resumeStrategy = resumeStrategy;
    }

    @Override
    public String adapterFactoryService() {
        return "file-adapter-factory";
    }

    private static Comparator<File> preSortComparator(String preSort) {
        boolean reverse = preSort.startsWith("-");
        String field = reverse ? preSort.substring(1) : preSort;
        Comparator<File> cmp;
        switch (field) {
            case "modified":
                cmp = Comparator.comparingLong(File::lastModified);
                break;
            case "size":
                cmp = Comparator.comparingLong(File::length);
                break;
            default:
                cmp = Comparator.comparing(File::getName);
                break;
        }
        return reverse ? cmp.reversed() : cmp;
    }
}
