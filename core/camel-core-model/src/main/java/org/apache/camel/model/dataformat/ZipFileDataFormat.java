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
package org.apache.camel.model.dataformat;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.builder.DataFormatBuilder;
import org.apache.camel.model.DataFormatDefinition;
import org.apache.camel.spi.Metadata;

/**
 * Compression and decompress streams using java.util.zip.Zip*Stream.
 */
@Metadata(firstVersion = "2.11.0", label = "dataformat,transformation,file", title = "Zip File",
          description = "Compression and decompress streams using java.util.zip.Zip*Stream")
@XmlRootElement(name = "zipFile")
@XmlAccessorType(XmlAccessType.FIELD)
public class ZipFileDataFormat extends DataFormatDefinition {

    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "If the zip file has more than one entry, the setting this option to true, allows working with the splitter EIP,"
                            + " to split the data using an iterator in a streaming mode.")
    private String usingIterator;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "If the zip file has more than one entry, setting this option to true, allows to get the iterator even if the directory is empty.")
    private String allowEmptyDirectory;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "If the file name contains path elements, setting this option to true, allows the path to be maintained in the zip file.")
    private String preservePathElements;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Long", defaultValue = "1073741824",
              description = "Set the maximum decompressed size of a zip file (in bytes). The default value if not specified corresponds to 1 gigabyte."
                            + " Set to -1 to disable setting a maximum decompressed size.")
    private String maxDecompressedSize;
    @XmlAttribute
    @Metadata(label = "security", security = "secret",
              description = "Password used to encrypt the zip file (marshal) or to decrypt it (unmarshal)."
                            + " The CamelZipFilePassword header, when present, takes precedence over this option."
                            + " When neither is set, the zip file is not encrypted, and an encrypted zip file cannot be read."
                            + " An empty password fails.")
    private String password;
    @XmlAttribute
    @Metadata(label = "security", enums = "AES,ZIP_STANDARD", defaultValue = "AES",
              description = "The encryption method used to encrypt the zip file when a password is set (marshal only)."
                            + " ZIP_STANDARD (ZipCrypto) is a legacy method with known weaknesses; prefer AES."
                            + " When decrypting, the method is detected from the zip file."
                            + " An unsupported value fails at startup.")
    private String encryptionMethod;
    @XmlAttribute
    @Metadata(label = "security", javaType = "java.lang.Integer", enums = "128,256", defaultValue = "256",
              description = "The AES key strength in bits, used when encrypting with the AES method (marshal only)."
                            + " When decrypting, the key strength is detected from the zip file."
                            + " An unsupported value fails at startup.")
    private String aesKeyStrength;
    @XmlAttribute
    @Metadata(label = "security", javaType = "java.lang.Boolean", defaultValue = "false",
              description = "When a password is set, whether to unmarshal a zip file entry that is not encrypted."
                            + " By default such an entry fails, so that the password makes sure the content was encrypted"
                            + " with it.")
    private String allowUnencrypted;

    public ZipFileDataFormat() {
        super("zipFile");
    }

    protected ZipFileDataFormat(ZipFileDataFormat source) {
        super(source);
        this.usingIterator = source.usingIterator;
        this.allowEmptyDirectory = source.allowEmptyDirectory;
        this.preservePathElements = source.preservePathElements;
        this.maxDecompressedSize = source.maxDecompressedSize;
        this.password = source.password;
        this.encryptionMethod = source.encryptionMethod;
        this.aesKeyStrength = source.aesKeyStrength;
        this.allowUnencrypted = source.allowUnencrypted;
    }

    private ZipFileDataFormat(Builder builder) {
        this();
        this.usingIterator = builder.usingIterator;
        this.allowEmptyDirectory = builder.allowEmptyDirectory;
        this.preservePathElements = builder.preservePathElements;
        this.maxDecompressedSize = builder.maxDecompressedSize;
        this.password = builder.password;
        this.encryptionMethod = builder.encryptionMethod;
        this.aesKeyStrength = builder.aesKeyStrength;
        this.allowUnencrypted = builder.allowUnencrypted;
    }

    @Override
    public ZipFileDataFormat copyDefinition() {
        return new ZipFileDataFormat(this);
    }

    public String getUsingIterator() {
        return usingIterator;
    }

    public String getAllowEmptyDirectory() {
        return allowEmptyDirectory;
    }

    public String getPreservePathElements() {
        return preservePathElements;
    }

    public String getMaxDecompressedSize() {
        return maxDecompressedSize;
    }

    public void setUsingIterator(String usingIterator) {
        this.usingIterator = usingIterator;
    }

    public void setAllowEmptyDirectory(String allowEmptyDirectory) {
        this.allowEmptyDirectory = allowEmptyDirectory;
    }

    public void setPreservePathElements(String preservePathElements) {
        this.preservePathElements = preservePathElements;
    }

    public void setMaxDecompressedSize(String maxDecompressedSize) {
        this.maxDecompressedSize = maxDecompressedSize;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getEncryptionMethod() {
        return encryptionMethod;
    }

    public void setEncryptionMethod(String encryptionMethod) {
        this.encryptionMethod = encryptionMethod;
    }

    public String getAesKeyStrength() {
        return aesKeyStrength;
    }

    public void setAesKeyStrength(String aesKeyStrength) {
        this.aesKeyStrength = aesKeyStrength;
    }

    public String getAllowUnencrypted() {
        return allowUnencrypted;
    }

    public void setAllowUnencrypted(String allowUnencrypted) {
        this.allowUnencrypted = allowUnencrypted;
    }

    /**
     * {@code Builder} is a specific builder for {@link ZipFileDataFormat}.
     */
    @XmlTransient
    public static class Builder implements DataFormatBuilder<ZipFileDataFormat> {

        private String usingIterator;
        private String allowEmptyDirectory;
        private String preservePathElements;
        private String maxDecompressedSize;
        private String password;
        private String encryptionMethod;
        private String aesKeyStrength;
        private String allowUnencrypted;

        /**
         * If the zip file has more than one entry, the setting this option to true, allows working with the splitter
         * EIP, to split the data using an iterator in a streaming mode.
         */
        public Builder usingIterator(String usingIterator) {
            this.usingIterator = usingIterator;
            return this;
        }

        /**
         * If the zip file has more than one entry, the setting this option to true, allows working with the splitter
         * EIP, to split the data using an iterator in a streaming mode.
         */
        public Builder usingIterator(boolean usingIterator) {
            this.usingIterator = Boolean.toString(usingIterator);
            return this;
        }

        /**
         * If the zip file has more than one entry, setting this option to true, allows to get the iterator even if the
         * directory is empty
         */
        public Builder allowEmptyDirectory(String allowEmptyDirectory) {
            this.allowEmptyDirectory = allowEmptyDirectory;
            return this;
        }

        /**
         * If the zip file has more than one entry, setting this option to true, allows to get the iterator even if the
         * directory is empty
         */
        public Builder allowEmptyDirectory(boolean allowEmptyDirectory) {
            this.allowEmptyDirectory = Boolean.toString(allowEmptyDirectory);
            return this;
        }

        /**
         * If the file name contains path elements, setting this option to true, allows the path to be maintained in the
         * zip file.
         */
        public Builder preservePathElements(String preservePathElements) {
            this.preservePathElements = preservePathElements;
            return this;
        }

        /**
         * If the file name contains path elements, setting this option to true, allows the path to be maintained in the
         * zip file.
         */
        public Builder preservePathElements(boolean preservePathElements) {
            this.preservePathElements = Boolean.toString(preservePathElements);
            return this;
        }

        /**
         * Set the maximum decompressed size of a zip file (in bytes). The default value if not specified corresponds to
         * 1 gigabyte. An IOException will be thrown if the decompressed size exceeds this amount. Set to -1 to disable
         * setting a maximum decompressed size.
         *
         * @param maxDecompressedSize the maximum decompressed size of a zip file (in bytes)
         */
        public Builder maxDecompressedSize(String maxDecompressedSize) {
            this.maxDecompressedSize = maxDecompressedSize;
            return this;
        }

        /**
         * Set the maximum decompressed size of a zip file (in bytes). The default value if not specified corresponds to
         * 1 gigabyte. An IOException will be thrown if the decompressed size exceeds this amount. Set to -1 to disable
         * setting a maximum decompressed size.
         *
         * @param maxDecompressedSize the maximum decompressed size of a zip file (in bytes)
         */
        public Builder maxDecompressedSize(long maxDecompressedSize) {
            this.maxDecompressedSize = Long.toString(maxDecompressedSize);
            return this;
        }

        /**
         * Password used to encrypt the zip file (marshal) or to decrypt it (unmarshal). The CamelZipFilePassword
         * header, when present, takes precedence over this option. When neither is set, the zip file is not encrypted,
         * and an encrypted zip file cannot be read. An empty password fails.
         */
        public Builder password(String password) {
            this.password = password;
            return this;
        }

        /**
         * The encryption method used to encrypt the zip file when a password is set (marshal only): AES (default) or
         * ZIP_STANDARD. ZIP_STANDARD (ZipCrypto) is a legacy method with known weaknesses; prefer AES. When decrypting,
         * the method is detected from the zip file. An unsupported value fails at startup.
         */
        public Builder encryptionMethod(String encryptionMethod) {
            this.encryptionMethod = encryptionMethod;
            return this;
        }

        /**
         * The AES key strength in bits, 128 or 256 (default), used when encrypting with the AES method (marshal only).
         * When decrypting, the key strength is detected from the zip file. An unsupported value fails at startup.
         */
        public Builder aesKeyStrength(String aesKeyStrength) {
            this.aesKeyStrength = aesKeyStrength;
            return this;
        }

        /**
         * The AES key strength in bits, 128 or 256 (default), used when encrypting with the AES method (marshal only).
         * When decrypting, the key strength is detected from the zip file. An unsupported value fails at startup.
         */
        public Builder aesKeyStrength(int aesKeyStrength) {
            this.aesKeyStrength = Integer.toString(aesKeyStrength);
            return this;
        }

        /**
         * When a password is set, whether to unmarshal a zip file entry that is not encrypted. By default such an entry
         * fails, so that the password makes sure the content was encrypted with it.
         */
        public Builder allowUnencrypted(String allowUnencrypted) {
            this.allowUnencrypted = allowUnencrypted;
            return this;
        }

        /**
         * When a password is set, whether to unmarshal a zip file entry that is not encrypted. By default such an entry
         * fails, so that the password makes sure the content was encrypted with it.
         */
        public Builder allowUnencrypted(boolean allowUnencrypted) {
            this.allowUnencrypted = Boolean.toString(allowUnencrypted);
            return this;
        }

        @Override
        public ZipFileDataFormat end() {
            return new ZipFileDataFormat(this);
        }
    }
}
