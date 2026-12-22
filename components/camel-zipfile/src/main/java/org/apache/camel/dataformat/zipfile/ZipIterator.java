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
package org.apache.camel.dataformat.zipfile;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.zip.DataFormatException;

import net.lingala.zip4j.exception.ZipException;
import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.model.LocalFileHeader;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.converter.stream.CachedByteArrayOutputStream;
import org.apache.camel.converter.stream.CachedOutputStream;
import org.apache.camel.support.DefaultMessage;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.commons.compress.archivers.ArchiveException;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Iterator which can go through the ZipInputStream according to ZipEntry Based on the thread
 * <a href="http://camel.465427.n5.nabble.com/zip-file-best-practices-td5713437.html">zip file best practices</a>
 */
public class ZipIterator implements Iterator<Message>, Closeable {
    private static final Logger LOG = LoggerFactory.getLogger(ZipIterator.class);

    private final Exchange exchange;
    private boolean allowEmptyDirectory;
    private long maxDecompressedSize = -1;
    // a commons-compress ZipArchiveInputStream, or a zip4j ZipInputStream when a password is given
    private volatile InputStream zipInputStream;
    private volatile Entry currentEntry;
    private volatile List<CachedOutputStream> cachedOutputStreamsToClose = new ArrayList<>();
    private volatile Message parent;
    private volatile boolean first;
    // only when a password is given: zip4j does not fail at a damaged entry header or at data that is not a zip file
    private volatile ZipEndOfArchiveCheck endCheck;
    private int entriesRead;
    private volatile char[] password;
    private boolean allowUnencrypted;
    // where the password comes from, for the error of a wrong password (never the password itself)
    private final String passwordSource;

    public ZipIterator(Exchange exchange, InputStream inputStream) {
        this(exchange, inputStream, null);
    }

    /**
     * @param  password                 the password to decrypt the entries with, or null to read the zip file without
     *                                  decryption. The iterator takes the array over: {@link #close()} clears it.
     * @throws IllegalArgumentException if a password is given with a {@link ZipArchiveInputStream}, which cannot be
     *                                  decrypted: give the stream of the zip file instead
     */
    public ZipIterator(Exchange exchange, InputStream inputStream, char[] password) {
        this(exchange, inputStream, password, "the password given to the iterator");
    }

    ZipIterator(Exchange exchange, InputStream inputStream, char[] password, String passwordSource) {
        this.exchange = exchange;
        this.passwordSource = passwordSource;
        this.allowEmptyDirectory = false;

        Objects.requireNonNull(inputStream);

        if (password != null) {
            if (inputStream instanceof ZipArchiveInputStream) {
                throw new IllegalArgumentException(
                        "A ZipArchiveInputStream cannot be decrypted: give the stream of the zip file with a password");
            }
            this.password = password;
            endCheck = new ZipEndOfArchiveCheck(inputStream);
            zipInputStream = new ZipInputStream(new BufferedInputStream(endCheck), password);
        } else if (inputStream instanceof ZipArchiveInputStream zipArchiveInputStream) {
            zipInputStream = zipArchiveInputStream;
        } else {
            try {
                ArchiveInputStream<?> input = new ArchiveStreamFactory().createArchiveInputStream(ArchiveStreamFactory.ZIP,
                        new BufferedInputStream(inputStream));
                zipInputStream = (ZipArchiveInputStream) input;
            } catch (ArchiveException e) {
                throw new RuntimeException(e.getMessage(), e);
            }
        }
        parent = null;
        first = true;
    }

    @Override
    public boolean hasNext() {
        boolean answer = doHasNext();
        LOG.trace("hasNext: {}", answer);
        return answer;
    }

    protected boolean doHasNext() {
        try {
            if (zipInputStream == null) {
                return false;
            }
            boolean availableDataInCurrentEntry = currentEntry != null;
            if (!availableDataInCurrentEntry) {
                // advance to the next entry.
                parent = getNextElement();
                if (parent == null) {
                    zipInputStream.close();
                    // hasNext can be called again at the end, and a closed zip4j stream fails instead of ending
                    zipInputStream = null;
                } else {
                    availableDataInCurrentEntry = true;
                }
            }
            return availableDataInCurrentEntry;
        } catch (IOException exception) {
            throw new RuntimeCamelException(exception);
        }
    }

    @Override
    public Message next() {
        Message answer = doNext();
        LOG.trace("next: {}", answer);
        return answer;
    }

    protected Message doNext() {
        if (parent == null) {
            parent = getNextElement();
        }
        Message answer = parent;
        parent = null;
        currentEntry = null;

        if (first && answer == null) {
            throw new IllegalStateException("Unable to unzip the file, it may be corrupted.");
        }

        first = false;
        checkNullAnswer(answer);

        return answer;
    }

    private Message getNextElement() {
        if (zipInputStream == null) {
            return null;
        }

        try {
            currentEntry = getNextEntry();

            if (currentEntry != null) {
                String zipFileName = currentEntry.name();
                LOG.debug("read zipEntry {}", zipFileName);

                Message answer = new DefaultMessage(exchange.getContext());
                answer.getHeaders().putAll(exchange.getIn().getHeaders());
                // the password must not travel with the parts, also when the ZipSplitter does not use it
                answer.removeHeader(ZipFileConstants.PASSWORD);
                answer.setHeader("zipFileName", zipFileName);
                // CAMEL-24293: the entry name is attacker-influenced archive content, so reduce the
                // CamelFileName control header to the leaf name (Zip Slip). The full path stays on zipFileName.
                answer.setHeader(Exchange.FILE_NAME, FileUtil.stripPath(zipFileName));
                if (currentEntry.directory()) {
                    if (allowEmptyDirectory) {
                        answer.setHeader(Exchange.FILE_LENGTH, 0L);
                        answer.setBody(new ByteArrayInputStream(new byte[0]));
                    } else {
                        return getNextElement(); // skip directory
                    }
                } else {
                    CachedOutputStream cos = new CachedOutputStream(exchange);
                    long size;
                    try {
                        size = IOHelper.copy(zipInputStream, cos, IOHelper.DEFAULT_BUFFER_SIZE, false, maxDecompressedSize);
                    } catch (IOException e) {
                        if (password != null) {
                            throwReadFailure(e, zipFileName, currentEntry.encrypted(), passwordSource);
                        }
                        throw e;
                    }
                    // the size of this entry, not the one of the archive the headers are copied from
                    answer.setHeader(Exchange.FILE_LENGTH, size);
                    answer.setBody(cos.getInputStream());
                    // keep only a cache that spooled to a file (it no longer writes to a CachedByteArrayOutputStream),
                    // so that close() releases its open file stream; the file itself is deleted when the exchange
                    // completes. An in-memory cache holds no resource and its body shares its buffer, so keeping it
                    // here would hold the bytes of every entry for as long as the iterator lives (CAMEL-28687)
                    if (!(cos.getCurrentStream() instanceof CachedByteArrayOutputStream)) {
                        cachedOutputStreamsToClose.add(cos);
                    }
                }

                return answer;
            } else {
                LOG.trace("close zipInputStream");
                return null;
            }
        } catch (IOException exception) {
            throw new RuntimeCamelException(exception);
        }
    }

    public void checkNullAnswer(Message answer) {
        if (answer == null && zipInputStream != null) {
            IOHelper.close(zipInputStream);
            zipInputStream = null;
        }
    }

    private Entry getNextEntry() throws IOException {
        Entry entry;

        while ((entry = readNextEntry()) != null) {
            if (!entry.directory()) {
                return entry;
            } else {
                if (allowEmptyDirectory) {
                    return entry;
                }
            }
        }

        return null;
    }

    private Entry readNextEntry() throws IOException {
        if (zipInputStream instanceof ZipInputStream encrypted) {
            LocalFileHeader header;
            try {
                header = encrypted.getNextEntry();
            } catch (IOException e) {
                throwReadFailure(e, null, false, passwordSource);
                throw e;
            }
            if (header == null) {
                if (endCheck != null) {
                    endCheck.verify(entriesRead);
                    endCheck = null;
                }
                return null;
            }
            entriesRead++;
            checkEncrypted(header, allowUnencrypted);
            return new Entry(header.getFileName(), header.isDirectory(), header.isEncrypted());
        }
        ZipArchiveEntry entry = ((ZipArchiveInputStream) zipInputStream).getNextEntry();
        return entry == null ? null : new Entry(entry.getName(), entry.isDirectory(), false);
    }

    private record Entry(String name, boolean directory, boolean encrypted) {
    }

    /**
     * Fails on a file entry that is not encrypted, read with a password, unless allowed: otherwise anyone could replace
     * an encrypted zip file with one they wrote without the password. Folder entries hold no data, and are never
     * encrypted.
     */
    static void checkEncrypted(LocalFileHeader header, boolean allowUnencrypted) {
        if (header.isDirectory() || header.isEncrypted()) {
            return;
        }
        if (!allowUnencrypted) {
            throw new IllegalStateException(
                    "The zip entry " + header.getFileName() + " is not encrypted, although a password is set."
                                            + " Set allowUnencrypted to true to read zip files without encryption.");
        }
        LOG.debug("The zip entry {} is not encrypted, although a password is set", header.getFileName());
    }

    /**
     * Throws the exception for an error of zip4j while reading with a password, in every case.
     * <ul>
     * <li>A wrong password, and the garbage that a wrong ZipCrypto password can decrypt to, are reported by zip4j as
     * WRONG_PASSWORD. For an AES entry, zip4j reports a wrong password that passes the 2-byte verifier (about 1 in
     * 65536), and data that was changed, as a plain IOException: the authentication code at the end of the entry does
     * not match, or the decrypted data cannot be decompressed. All of these are thrown as a WRONG_PASSWORD
     * ZipException, with the entry and where the password comes from (never the password).</li>
     * <li>The other errors of zip4j, and the end of the data in an entry, mean a damaged or truncated zip file, thrown
     * as an IllegalStateException, as for data that is not a zip file.</li>
     * <li>Any other IOException, such as the maximum decompressed size, is thrown as is.</li>
     * </ul>
     *
     * @param entryName the entry being read, or null when the error comes before its name is known
     * @param encrypted whether the entry being read is encrypted
     */
    static void throwReadFailure(IOException e, String entryName, boolean encrypted, String passwordSource)
            throws IOException {
        if (e instanceof ZipException zipException && zipException.getType() == ZipException.Type.WRONG_PASSWORD
                || encrypted && isAesFailure(e)) {
            String entry = entryName != null ? "the zip entry " + entryName : "a zip entry";
            throw new ZipException(
                    "Unable to decrypt " + entry + ": wrong password (from " + passwordSource + "), or damaged data. "
                                   + e.getMessage(),
                    e, ZipException.Type.WRONG_PASSWORD);
        }
        if (e instanceof ZipException || e instanceof EOFException || e.getCause() instanceof DataFormatException) {
            throw new IllegalStateException("Unable to unzip the file, it may be corrupted: " + e.getMessage(), e);
        }
        throw e;
    }

    /**
     * Whether zip4j failed to authenticate or to decompress what it decrypted: it has no type for these, only the
     * message of AesCipherInputStream, and the DataFormatException of its InflaterInputStream.
     */
    private static boolean isAesFailure(IOException e) {
        return e.getCause() instanceof DataFormatException
                || e.getMessage() != null && e.getMessage().endsWith("aes verification failed");
    }

    @Override
    public void remove() {
        throw new UnsupportedOperationException();
    }

    @Override
    public void close() throws IOException {
        IOHelper.close(zipInputStream);
        zipInputStream = null;
        currentEntry = null;

        for (CachedOutputStream cos : cachedOutputStreamsToClose) {
            IOHelper.close(cos);
        }
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }

    /**
     * The number of spooled stream caches this iterator closes when it is closed. Visible for testing.
     */
    int getCachedOutputStreamsToCloseCount() {
        return cachedOutputStreamsToClose.size();
    }

    public boolean isSupportIteratorForEmptyDirectory() {
        return allowEmptyDirectory;
    }

    public void setAllowEmptyDirectory(boolean allowEmptyDirectory) {
        this.allowEmptyDirectory = allowEmptyDirectory;
    }

    public boolean isAllowUnencrypted() {
        return allowUnencrypted;
    }

    /**
     * When a password is given, whether to read the entries that are not encrypted (default false: they fail).
     */
    public void setAllowUnencrypted(boolean allowUnencrypted) {
        this.allowUnencrypted = allowUnencrypted;
    }

    public long getMaxDecompressedSize() {
        return maxDecompressedSize;
    }

    public void setMaxDecompressedSize(long maxDecompressedSize) {
        this.maxDecompressedSize = maxDecompressedSize;
    }
}
