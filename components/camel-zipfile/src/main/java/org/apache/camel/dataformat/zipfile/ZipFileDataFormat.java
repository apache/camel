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
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Iterator;

import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import net.lingala.zip4j.model.LocalFileHeader;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import org.apache.camel.Exchange;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.spi.DataFormatName;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Dataformat;
import org.apache.camel.support.builder.OutputStreamBuilder;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;

import static org.apache.camel.Exchange.FILE_LENGTH;
import static org.apache.camel.Exchange.FILE_NAME;

/**
 * Zip file data format.
 */
@Dataformat("zipFile")
@BodyTypes(marshalIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                 description = "The content of the one entry: text in the charset of the exchange, bytes, a"
                                               + " stream or a file. The entry name is the file name of the CamelFileName"
                                               + " header (its whole path with preservePathElements), or the message id"),
           marshalOut = @BodyType(value = Carrier.STREAM, format = "binary",
                                  description = "The zip file in the stream cache, or a byte array when stream caching is off."
                                                + " The CamelFileName header is the entry name with .zip"),
           unmarshalIn = @BodyType(value = { Carrier.BYTES, Carrier.STREAM, Carrier.FILE }, format = "binary",
                                   description = "A zip file with one entry, or with several when usingIterator"),
           unmarshalOut = @BodyType(value = Carrier.STREAM,
                                    byOption = @BodyType.When(option = "usingIterator", value = "true",
                                                              carriers = Carrier.ITERATOR,
                                                              javaType = "org.apache.camel.dataformat.zipfile.ZipIterator"),
                                    description = "The content of the one file in the stream cache, or a byte array when"
                                                  + " stream caching is off; folder entries are skipped, and a zip with more"
                                                  + " files fails. With usingIterator, an Iterator for the split EIP: of"
                                                  + " messages with the content of one file each, in a stream cache"))
public class ZipFileDataFormat extends ServiceSupport implements DataFormat, DataFormatName {

    /**
     * The default maximum decompressed size (in bytes), which corresponds to 1G.
     */
    private static final long DEFAULT_MAXIMUM_DECOMPRESSED_SIZE = 1073741824;
    private static final String EMPTY_PASSWORD
            = "The password option is empty: set a password, or remove the option to not encrypt.";

    private boolean usingIterator;
    private boolean allowEmptyDirectory;
    private boolean preservePathElements;
    private long maxDecompressedSize = DEFAULT_MAXIMUM_DECOMPRESSED_SIZE;
    @Metadata(label = "security", security = "secret")
    private String password;
    private String encryptionMethod = "AES";
    private int aesKeyStrength = 256;
    private boolean allowUnencrypted;

    @Override
    public String getDataFormatName() {
        return "zipFile";
    }

    @Override
    public void marshal(final Exchange exchange, final Object graph, final OutputStream stream) throws Exception {
        // first, so that the header is removed also when the body cannot be converted
        ZipPassword zipPassword = resolvePassword(exchange);
        String filename = null;

        String filepath = exchange.getIn().getHeader(FILE_NAME, String.class);
        Long fileLength = exchange.getIn().getHeader(FILE_LENGTH, Long.class);
        if (filepath != null) {
            Path filenamePath = Paths.get(filepath).getFileName();
            if (filenamePath != null) {
                filename = filenamePath.toString(); // remove any path elements
            }
        }
        if (filename == null) {
            // generate the file name as the camel file component would do
            filename = filepath = StringHelper.sanitize(exchange.getIn().getMessageId());
        }
        InputStream is = exchange.getContext().getTypeConverter().mandatoryConvertTo(InputStream.class, exchange, graph);
        if (fileLength == null) {
            fileLength = (long) is.available();
        }

        if (zipPassword != null) {
            marshalEncrypted(is, stream, preservePathElements ? filepath : filename, zipPassword.value().toCharArray());
            exchange.getMessage().setHeader(FILE_NAME, filename + ".zip");
            return;
        }

        ZipArchiveOutputStream zos = new ZipArchiveOutputStream(stream);
        if (preservePathElements) {
            createZipEntries(zos, filepath, fileLength);
        } else {
            createZipEntries(zos, filename, fileLength);
        }

        try {
            IOHelper.copy(is, zos);
        } finally {
            zos.closeArchiveEntry();
            IOHelper.close(is, zos);
        }

        String newFilename = filename + ".zip";
        exchange.getMessage().setHeader(FILE_NAME, newFilename);
    }

    private void marshalEncrypted(InputStream is, OutputStream stream, String entryPath, char[] zipPassword)
            throws IOException {
        ZipOutputStream zos = null;
        try {
            // validate the settings before anything is written
            EncryptionMethod method = toEncryptionMethod();
            AesKeyStrength keyStrength = method == EncryptionMethod.AES ? toAesKeyStrength() : null;
            zos = new ZipOutputStream(stream, zipPassword);
            Iterator<Path> elements = Paths.get(entryPath).iterator();
            StringBuilder sb = new StringBuilder(256);
            while (elements.hasNext()) {
                String element = elements.next().toString();
                ZipParameters parameters = new ZipParameters();
                if (elements.hasNext()) {
                    // a parent folder of the file: folder entries hold no data, so they are not encrypted
                    element += "/";
                    parameters.setFileNameInZip(sb + element);
                    zos.putNextEntry(parameters);
                    zos.closeEntry();
                } else {
                    parameters.setFileNameInZip(sb + element);
                    parameters.setEncryptFiles(true);
                    parameters.setEncryptionMethod(method);
                    if (keyStrength != null) {
                        parameters.setAesKeyStrength(keyStrength);
                    }
                    zos.putNextEntry(parameters);
                    IOHelper.copy(is, zos);
                    zos.closeEntry();
                }
                sb.append(element);
            }
            // closing writes the central directory, so a failure must fail the exchange; zip4j writes the central
            // directory again when closed twice, so it is not closed again below
            zos.close();
            zos = null;
        } finally {
            if (zos != null) {
                // failed: closing zos would end the zip file with a central directory, as a valid zip file of the
                // content written so far, so close the stream under it instead
                IOHelper.close(is, stream);
            } else {
                IOHelper.close(is);
            }
            Arrays.fill(zipPassword, '\0');
        }
    }

    private EncryptionMethod toEncryptionMethod() {
        if ("AES".equalsIgnoreCase(encryptionMethod)) {
            return EncryptionMethod.AES;
        } else if ("ZIP_STANDARD".equalsIgnoreCase(encryptionMethod)) {
            return EncryptionMethod.ZIP_STANDARD;
        }
        throw new IllegalArgumentException(
                "Unsupported encryptionMethod: " + encryptionMethod + ". Supported values are AES and ZIP_STANDARD.");
    }

    private AesKeyStrength toAesKeyStrength() {
        return switch (aesKeyStrength) {
            case 128 -> AesKeyStrength.KEY_STRENGTH_128;
            case 256 -> AesKeyStrength.KEY_STRENGTH_256;
            default -> throw new IllegalArgumentException(
                    "Unsupported aesKeyStrength: " + aesKeyStrength + ". Supported values are 128 and 256.");
        };
    }

    /**
     * The password of this exchange: the CamelZipFilePassword header, which is removed so the password does not travel
     * further with the message, or else the password option. Null when neither is set, to use the unencrypted path. An
     * empty password fails, as it would silently write a zip file without encryption.
     */
    private ZipPassword resolvePassword(Exchange exchange) {
        String header = exchange.getMessage().getHeader(ZipFileConstants.PASSWORD, String.class);
        // the marshal and unmarshal processors copy the in message to a new out message before calling the data
        // format, and the iterator copies the headers of the in message to each part, so remove it from both
        exchange.getMessage().removeHeader(ZipFileConstants.PASSWORD);
        exchange.getIn().removeHeader(ZipFileConstants.PASSWORD);
        if (header != null) {
            if (header.isEmpty()) {
                throw new IllegalArgumentException("The " + ZipFileConstants.PASSWORD + " header is empty.");
            }
            return new ZipPassword(header, "the " + ZipFileConstants.PASSWORD + " header");
        }
        if (password == null) {
            return null;
        }
        if (password.isEmpty()) {
            throw new IllegalArgumentException(EMPTY_PASSWORD);
        }
        return new ZipPassword(password, "the password option");
    }

    /**
     * A password, and where it comes from for the error of a wrong password. It is turned into the char[] that zip4j
     * takes only where it is used, which clears it after.
     */
    record ZipPassword(String value, String source) {
        @Override
        public String toString() {
            // the generated toString would print the password
            return "ZipPassword[value=<redacted>, source=" + source + "]";
        }
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        // fail at startup on a wrong configuration, not at the first message with a password
        if (toEncryptionMethod() == EncryptionMethod.AES) {
            toAesKeyStrength();
        }
        if (password != null && password.isEmpty()) {
            throw new IllegalArgumentException(EMPTY_PASSWORD);
        }
    }

    @Override
    public Object unmarshal(final Exchange exchange, final InputStream inputStream) throws Exception {
        ZipPassword zipPassword = resolvePassword(exchange);
        if (usingIterator) {
            ZipIterator zipIterator = zipPassword != null
                    ? new ZipIterator(exchange, inputStream, zipPassword.value().toCharArray(), zipPassword.source())
                    : new ZipIterator(exchange, inputStream);
            zipIterator.setAllowEmptyDirectory(allowEmptyDirectory);
            zipIterator.setMaxDecompressedSize(maxDecompressedSize);
            zipIterator.setAllowUnencrypted(allowUnencrypted);
            return zipIterator;
        } else if (zipPassword != null) {
            return unmarshalEncrypted(exchange, inputStream, zipPassword.value().toCharArray(), zipPassword.source());
        } else {
            BufferedInputStream bis = new BufferedInputStream(inputStream);
            ZipArchiveInputStream zis = new ArchiveStreamFactory()
                    .createArchiveInputStream(ArchiveStreamFactory.ZIP, bis);
            OutputStreamBuilder osb = OutputStreamBuilder.withExchange(exchange);

            try {
                ZipArchiveEntry entry = getNextFileEntry(zis);
                if (entry != null) {
                    exchange.getMessage().setHeader(FILE_NAME, FileUtil.stripPath(entry.getName()));
                    IOHelper.copy(zis, osb, IOHelper.DEFAULT_BUFFER_SIZE, false, maxDecompressedSize);
                } else {
                    throw new IllegalStateException("Unable to unzip the file, it may be corrupted.");
                }

                entry = getNextFileEntry(zis);
                if (entry != null) {
                    throw new IllegalStateException("Zip file has more than 1 entry.");
                }

                return osb.build();
            } finally {
                IOHelper.close(osb, zis, bis);
            }
        }
    }

    private Object unmarshalEncrypted(Exchange exchange, InputStream inputStream, char[] zipPassword, String passwordSource)
            throws Exception {
        ZipEndOfArchiveCheck endCheck = new ZipEndOfArchiveCheck(inputStream);
        BufferedInputStream bis = new BufferedInputStream(endCheck);
        ZipInputStream zis = new ZipInputStream(bis, zipPassword);
        OutputStreamBuilder osb = OutputStreamBuilder.withExchange(exchange);

        // the entry being read, for the error of a wrong password
        String entryName = null;
        boolean entryEncrypted = false;
        try {
            // skip the folder entries, as an archive of a folder with one file has an entry for the folder too
            LocalFileHeader file = null;
            int entries = 0;
            LocalFileHeader entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries++;
                if (entry.isDirectory()) {
                    continue;
                }
                if (file != null) {
                    throw new IllegalStateException("Zip file has more than 1 entry.");
                }
                file = entry;
                ZipIterator.checkEncrypted(entry, allowUnencrypted);
                exchange.getMessage().setHeader(FILE_NAME, FileUtil.stripPath(entry.getFileName()));
                entryName = entry.getFileName();
                entryEncrypted = entry.isEncrypted();
                IOHelper.copy(zis, osb, IOHelper.DEFAULT_BUFFER_SIZE, false, maxDecompressedSize);
                entryName = null;
                entryEncrypted = false;
            }
            // zip4j ends the entries at a damaged header or at data that is not a zip file, without an error
            endCheck.verify(entries);
            if (file == null) {
                throw new IllegalStateException("Unable to unzip the file, it may be corrupted.");
            }

            return osb.build();
        } catch (IOException e) {
            ZipIterator.throwReadFailure(e, entryName, entryEncrypted, passwordSource);
            throw e;
        } finally {
            IOHelper.close(osb, zis, bis);
            Arrays.fill(zipPassword, '\0');
        }
    }

    private static ZipArchiveEntry getNextFileEntry(ZipArchiveInputStream zis) throws IOException {
        // skip the folder entries, as an archive of a folder with one file has an entry for the folder too
        ZipArchiveEntry entry;
        while ((entry = zis.getNextEntry()) != null) {
            if (!entry.isDirectory()) {
                return entry;
            }
        }
        return null;
    }

    private void createZipEntries(ZipArchiveOutputStream zos, String filepath, Long fileLength) throws IOException {
        Iterator<Path> elements = Paths.get(filepath).iterator();
        StringBuilder sb = new StringBuilder(256);

        while (elements.hasNext()) {
            Path path = elements.next();
            String element = path.toString();
            Long length = fileLength;

            // If there are more elements to come this element is a directory
            // The "/" at the end tells the ZipEntry it is a folder
            if (elements.hasNext()) {
                element += "/";
                length = 0L;
            }

            // Each entry needs the complete path, including previous created folders.
            ZipArchiveEntry entry = new ZipArchiveEntry(sb + element);
            entry.setSize(length);
            zos.putArchiveEntry(entry);

            sb.append(element);
        }
    }

    public boolean isUsingIterator() {
        return usingIterator;
    }

    public void setUsingIterator(boolean usingIterator) {
        this.usingIterator = usingIterator;
    }

    public boolean isAllowEmptyDirectory() {
        return allowEmptyDirectory;
    }

    public void setAllowEmptyDirectory(boolean allowEmptyDirectory) {
        this.allowEmptyDirectory = allowEmptyDirectory;
    }

    public boolean isPreservePathElements() {
        return preservePathElements;
    }

    public void setPreservePathElements(boolean preservePathElements) {
        this.preservePathElements = preservePathElements;
    }

    public long getMaxDecompressedSize() {
        return maxDecompressedSize;
    }

    public void setMaxDecompressedSize(long maxDecompressedSize) {
        this.maxDecompressedSize = maxDecompressedSize;
    }

    public String getPassword() {
        return password;
    }

    /**
     * Password used to encrypt the zip file (marshal) or to decrypt it (unmarshal). The CamelZipFilePassword header,
     * when present, takes precedence. When neither is set, the zip file is not encrypted, and an encrypted zip file
     * cannot be read. An empty password fails.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getEncryptionMethod() {
        return encryptionMethod;
    }

    /**
     * The encryption method used to encrypt the zip file when a password is set: AES (default) or ZIP_STANDARD.
     */
    public void setEncryptionMethod(String encryptionMethod) {
        this.encryptionMethod = encryptionMethod;
    }

    public int getAesKeyStrength() {
        return aesKeyStrength;
    }

    /**
     * The AES key strength in bits used to encrypt the zip file: 128 or 256 (default).
     */
    public void setAesKeyStrength(int aesKeyStrength) {
        this.aesKeyStrength = aesKeyStrength;
    }

    public boolean isAllowUnencrypted() {
        return allowUnencrypted;
    }

    /**
     * When a password is set, whether to unmarshal a zip file entry that is not encrypted. By default such an entry
     * fails, so that the password makes sure the content was encrypted with it.
     */
    public void setAllowUnencrypted(boolean allowUnencrypted) {
        this.allowUnencrypted = allowUnencrypted;
    }

}
