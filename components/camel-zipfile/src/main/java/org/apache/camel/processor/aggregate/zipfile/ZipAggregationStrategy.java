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
package org.apache.camel.processor.aggregate.zipfile;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.file.FileConsumer;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.component.file.GenericFileMessage;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.FileUtil;

/**
 * This aggregation strategy will aggregate all incoming messages into a ZIP file.
 * <p>
 * If the incoming exchanges contain {@link GenericFileMessage} file name will be taken from the body otherwise the body
 * content will be treated as a byte array and the ZIP entry will be named using the message id (unless the flag
 * useFilenameHeader is set to true.
 * </p>
 * <p>
 * When the ZIP file already has an entry with the same name (for example two files {@code orders.csv} from different
 * folders), the new entry gets a number before its extension ({@code orders (1).csv}, {@code orders (2).csv}, ...) so
 * that the earlier entry is kept.
 * </p>
 * <p>
 * <b>Note:</b> Please note that this aggregation strategy requires eager completion check to work properly.
 * </p>
 */
@Metadata(label = "bean",
          description = "Aggregates the messages into a ZIP file, a temporary file in parentDir that becomes the message"
                        + " body of the aggregated exchange; the aggregator must use eager completion check.",
          annotations = { "interfaceName=org.apache.camel.AggregationStrategy" })
@Configurer(metadataOnly = true)
public class ZipAggregationStrategy implements AggregationStrategy {

    @Metadata(description = "The prefix of the name of the temporary ZIP file, which is followed by a random number and"
                            + " fileSuffix. When not set, the prefix is camel.")
    private String filePrefix;
    @Metadata(description = "The suffix of the name of the temporary ZIP file.", defaultValue = ".zip")
    private String fileSuffix = ".zip";
    @Metadata(label = "advanced",
              description = "Whether to add an entry for an empty file or an empty message body, which are skipped by"
                            + " default.",
              defaultValue = "false")
    private boolean allowEmptyFiles;
    @Metadata(label = "advanced",
              description = "Whether the entry of a file message is named after the relative path of the file (the"
                            + " CamelFileName header), such as with the recursive option of the file consumer, instead of"
                            + " after the file name only.")
    private boolean preserveFolderStructure;
    @Metadata(label = "advanced",
              description = "Whether the entry of a message whose body is not a file is named after the CamelFileName"
                            + " header instead of the message ID.")
    private boolean useFilenameHeader;
    @Metadata(label = "advanced",
              description = "Whether the ZIP file system of the JDK keeps the content of the entries it adds in a temporary"
                            + " file instead of in memory.")
    private boolean useTempFile;
    @Metadata(label = "advanced",
              description = "The directory in which the temporary ZIP file is created. Defaults to the directory of the"
                            + " java.io.tmpdir system property.")
    private File parentDir = new File(System.getProperty("java.io.tmpdir"));

    public ZipAggregationStrategy() {
        this(false);
    }

    /**
     * @param preserveFolderStructure if true, the folder structure is preserved when the source is a type of
     *                                {@link GenericFileMessage}. If used with a file, use recursive=true.
     */
    public ZipAggregationStrategy(boolean preserveFolderStructure) {
        this(preserveFolderStructure, false);
    }

    /**
     * @param preserveFolderStructure if true, the folder structure is preserved when the source is a type of
     *                                {@link GenericFileMessage}. If used with a file, use recursive=true.
     * @param useFilenameHeader       if true, the filename header will be used to name aggregated byte arrays within
     *                                the ZIP file.
     */
    public ZipAggregationStrategy(boolean preserveFolderStructure, boolean useFilenameHeader) {
        this(preserveFolderStructure, useFilenameHeader, false);
    }

    /**
     * @param preserveFolderStructure if true, the folder structure is preserved when the source is a type of
     *                                {@link GenericFileMessage}. If used with a file, use recursive=true.
     * @param useFilenameHeader       if true, the filename header will be used to name aggregated byte arrays within
     *                                the ZIP file.
     * @param useTempFile             if true, the ZipFileSystem will use temporary files for zip manipulations instead
     *                                of memory.
     */
    public ZipAggregationStrategy(boolean preserveFolderStructure, boolean useFilenameHeader, boolean useTempFile) {
        this(preserveFolderStructure, useFilenameHeader, useTempFile, false);
    }

    /**
     * @param preserveFolderStructure if true, the folder structure is preserved when the source is a type of
     *                                {@link GenericFileMessage}. If used with a file, use recursive=true.
     * @param useFilenameHeader       if true, the filename header will be used to name aggregated byte arrays within
     *                                the ZIP file.
     * @param useTempFile             if true, the ZipFileSystem will use temporary files for zip manipulations instead
     *                                of memory.
     * @param allowEmptyFiles         if true, the Aggregation will also add empty files to the zip.
     *
     */
    public ZipAggregationStrategy(boolean preserveFolderStructure, boolean useFilenameHeader, boolean useTempFile,
                                  boolean allowEmptyFiles) {
        this.preserveFolderStructure = preserveFolderStructure;
        this.useFilenameHeader = useFilenameHeader;
        this.useTempFile = useTempFile;
        this.allowEmptyFiles = allowEmptyFiles;
    }

    /**
     * Gets the prefix used when creating the ZIP file name.
     */
    public String getFilePrefix() {
        return filePrefix;
    }

    /**
     * The prefix of the name of the temporary ZIP file, which is followed by a random number and fileSuffix. When not
     * set, the prefix is camel.
     */
    public void setFilePrefix(String filePrefix) {
        this.filePrefix = filePrefix;
    }

    /**
     * Gets the suffix used when creating the ZIP file name.
     */
    public String getFileSuffix() {
        return fileSuffix;
    }

    /**
     * The suffix of the name of the temporary ZIP file.
     */
    public void setFileSuffix(String fileSuffix) {
        this.fileSuffix = fileSuffix;
    }

    public boolean isAllowEmptyFiles() {
        return allowEmptyFiles;
    }

    public void setAllowEmptyFiles(boolean allowEmptyFiles) {
        this.allowEmptyFiles = allowEmptyFiles;
    }

    public File getParentDir() {
        return parentDir;
    }

    /**
     * The directory in which the temporary ZIP file is created.
     */
    public void setParentDir(File parentDir) {
        this.parentDir = parentDir;
    }

    /**
     * The directory in which the temporary ZIP file is created.
     */
    public void setParentDir(String parentDir) {
        this.parentDir = new File(parentDir);
    }

    public boolean isPreserveFolderStructure() {
        return preserveFolderStructure;
    }

    public void setPreserveFolderStructure(boolean preserveFolderStructure) {
        this.preserveFolderStructure = preserveFolderStructure;
    }

    public boolean isUseTempFile() {
        return useTempFile;
    }

    public void setUseTempFile(boolean useTempFile) {
        this.useTempFile = useTempFile;
    }

    public boolean isUseFilenameHeader() {
        return useFilenameHeader;
    }

    public void setUseFilenameHeader(boolean useFilenameHeader) {
        this.useFilenameHeader = useFilenameHeader;
    }

    @Override
    public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {
        File zipFile;
        Exchange answer = oldExchange;

        boolean isFirstTimeInAggregation = oldExchange == null;
        // Guard against empty new exchanges
        if (newExchange.getIn().getBody() == null && !isFirstTimeInAggregation) {
            return oldExchange;
        }

        if (isFirstTimeInAggregation) {
            zipFile = createZipFile();
            answer = newExchange;
            answer.getExchangeExtension().addOnCompletion(new DeleteZipFileOnCompletion(zipFile));
        } else {
            zipFile = oldExchange.getIn().getBody(File.class);
        }
        Object body = newExchange.getIn().getBody();
        if (body instanceof WrappedFile<?> wrappedFile) {
            body = wrappedFile.getFile();
        }

        String charset = ExchangeHelper.getCharsetName(newExchange, true);

        if (body instanceof File appendFile) {
            appendFileToZip(newExchange, appendFile, zipFile);
        } else {
            appendIncomingBodyAsBytesToZip(newExchange, zipFile, charset);
        }

        GenericFile<File> genericFile = FileConsumer.asGenericFile(zipFile.getParent(), zipFile, charset, false);
        genericFile.bindToExchange(answer);

        return answer;
    }

    private void appendIncomingBodyAsBytesToZip(Exchange newExchange, File zipFile, String charset) {
        if (newExchange.getIn().getBody() != null) {
            try {
                byte[] buffer = newExchange.getIn().getMandatoryBody(byte[].class);
                // try to append empty data only when explicit set
                if (this.allowEmptyFiles || buffer.length > 0) {
                    String entryName = useFilenameHeader
                            ? newExchange.getIn().getHeader(Exchange.FILE_NAME, String.class)
                            : newExchange.getIn().getMessageId();
                    addEntryToZip(zipFile, entryName, buffer, charset);
                }
            } catch (Exception e) {
                throw new GenericFileOperationFailedException(e.getMessage(), e);
            }
        }
    }

    private void appendFileToZip(Exchange newExchange, File appendFile, File zipFile) {
        try {
            // try to append empty data only when explicit set
            if (this.allowEmptyFiles || appendFile.length() > 0) {
                String entryName = preserveFolderStructure
                        ? newExchange.getIn().getHeader(Exchange.FILE_NAME, String.class)
                        : newExchange.getIn().getMessageId();
                addFileToZip(zipFile, appendFile, this.preserveFolderStructure ? entryName : null);
            }
        } catch (Exception e) {
            throw new GenericFileOperationFailedException(e.getMessage(), e);
        }
    }

    private File createZipFile() {
        File zipFile;
        try {
            zipFile = FileUtil.createTempFile(this.filePrefix, this.fileSuffix, this.parentDir);
            newZipFile(zipFile);
        } catch (IOException | URISyntaxException e) {
            throw new GenericFileOperationFailedException(e.getMessage(), e);
        }
        return zipFile;
    }

    @Override
    public void onCompletion(Exchange exchange, Exchange inputExchange) {
        // this aggregation strategy added onCompletion which we should handover when we are complete
        if (exchange != null && inputExchange != null) {
            exchange.getExchangeExtension().handoverCompletions(inputExchange);
        }
    }

    private static void newZipFile(File zipFile) throws URISyntaxException, IOException {
        if (zipFile.exists() && !zipFile.delete()) { //Delete, because ZipFileSystem needs to create file on its own (with correct END bytes in the file)
            throw new IOException("Cannot delete file " + zipFile);
        }
        Map<String, Object> env = new HashMap<>();
        env.put("create", Boolean.TRUE.toString()); //Intentionally String, it is implemented this way in ZipFileSystem

        try (FileSystem ignored = FileSystems.newFileSystem(getZipURI(zipFile), env)) {
            //noop, just open and close FileSystem to initialize correct headers in file
        }
    }

    private void addFileToZip(File zipFile, File file, String fileName) throws IOException, URISyntaxException {
        String entryName = fileName == null ? file.getName() : fileName;
        Map<String, Object> env = new HashMap<>();
        env.put("useTempFile", this.useTempFile); //Intentionally boolean, it is implemented this way in ZipFileSystem
        try (FileSystem fs = FileSystems.newFileSystem(getZipURI(zipFile), env)) {
            Path dest = fs.getPath("/", entryName);
            Path parent = dest.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
                dest = freeEntryName(dest);
                Files.copy(file.toPath(), dest, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private void addEntryToZip(File zipFile, String entryName, byte[] buffer, String charset)
            throws IOException, URISyntaxException {
        Map<String, Object> env = new HashMap<>();
        env.put("encoding", charset);
        env.put("useTempFile", this.useTempFile); //Intentionally boolean, it is implemented this way in ZipFileSystem
        try (FileSystem fs = FileSystems.newFileSystem(getZipURI(zipFile), env)) {
            Path dest = fs.getPath("/", entryName);
            Path parent = dest.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
                dest = freeEntryName(dest);
                Files.write(dest, buffer, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            }
        }
    }

    /**
     * Returns the given entry when the zip file has no entry with that name, otherwise the first free name with
     * {@code " (n)"} before the extension: {@code orders.csv} becomes {@code orders (1).csv}, then
     * {@code orders (2).csv}. Writing to an existing entry would replace it, and the content of the earlier message
     * would be lost. The loop ends: every taken name is an entry of the zip file, so at most one more name than there
     * are entries is checked.
     */
    private static Path freeEntryName(Path dest) {
        if (Files.notExists(dest)) {
            return dest;
        }
        String name = dest.getFileName().toString();
        int dot = name.lastIndexOf('.');
        // a leading dot (".profile") is part of the name, not an extension
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 1;; i++) {
            Path candidate = dest.resolveSibling(base + " (" + i + ")" + extension);
            if (Files.notExists(candidate)) {
                return candidate;
            }
        }
    }

    private static URI getZipURI(File zipFile) throws URISyntaxException {
        return new URI("jar", zipFile.toURI().toString(), null);
    }

    /**
     * This callback class is used to clean up the temporary ZIP file once the exchange has completed.
     */
    private static class DeleteZipFileOnCompletion implements Synchronization {

        private final File fileToDelete;

        DeleteZipFileOnCompletion(File fileToDelete) {
            this.fileToDelete = fileToDelete;
        }

        @Override
        public void onFailure(Exchange exchange) {
            // Keep the file if something gone a miss.
        }

        @Override
        public void onComplete(Exchange exchange) {
            FileUtil.deleteFile(this.fileToDelete);
        }
    }
}
