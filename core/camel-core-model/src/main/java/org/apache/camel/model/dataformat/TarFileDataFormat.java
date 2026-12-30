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
 * Archive files into tarballs or extract files from tarballs.
 */
@Metadata(firstVersion = "2.16.0", label = "dataformat,transformation,file,compression", title = "Tar File",
          description = "Archive files into tarballs or extract files from tarballs")
@XmlRootElement(name = "tarFile")
@XmlAccessorType(XmlAccessType.FIELD)
public class TarFileDataFormat extends DataFormatDefinition {

    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "Whether to use an iterator to split tar entries when the tar file has more than one entry, for use with the splitter EIP in streaming mode.")
    private String usingIterator;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "Whether to allow getting the iterator even if the directory is empty, when the tar file has more than one entry.")
    private String allowEmptyDirectory;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "Whether to preserve path elements when the file name contains path elements in the tar file.")
    private String preservePathElements;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Long", defaultValue = "1073741824",
              description = "The maximum decompressed size of a tar file (in bytes). An IOException is thrown if the decompressed size exceeds this amount. Set to -1 to disable.")
    private String maxDecompressedSize;

    public TarFileDataFormat() {
        super("tarFile");
    }

    protected TarFileDataFormat(TarFileDataFormat source) {
        super(source);
        this.usingIterator = source.usingIterator;
        this.allowEmptyDirectory = source.allowEmptyDirectory;
        this.preservePathElements = source.preservePathElements;
        this.maxDecompressedSize = source.maxDecompressedSize;
    }

    private TarFileDataFormat(Builder builder) {
        this.usingIterator = builder.usingIterator;
        this.allowEmptyDirectory = builder.allowEmptyDirectory;
        this.preservePathElements = builder.preservePathElements;
        this.maxDecompressedSize = builder.maxDecompressedSize;
    }

    @Override
    public TarFileDataFormat copyDefinition() {
        return new TarFileDataFormat(this);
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

    /**
     * {@code Builder} is a specific builder for {@link TarFileDataFormat}.
     */
    @XmlTransient
    public static class Builder implements DataFormatBuilder<TarFileDataFormat> {

        private String usingIterator;
        private String allowEmptyDirectory;
        private String preservePathElements;
        private String maxDecompressedSize;

        /**
         * Whether to use an iterator to split tar entries when the tar file has more than one entry, for use with the
         * splitter EIP in streaming mode.
         */
        public Builder usingIterator(String usingIterator) {
            this.usingIterator = usingIterator;
            return this;
        }

        /**
         * Whether to use an iterator to split tar entries when the tar file has more than one entry, for use with the
         * splitter EIP in streaming mode.
         */
        public Builder usingIterator(boolean usingIterator) {
            this.usingIterator = Boolean.toString(usingIterator);
            return this;
        }

        /**
         * Whether to allow getting the iterator even if the directory is empty, when the tar file has more than one
         * entry.
         */
        public Builder allowEmptyDirectory(String allowEmptyDirectory) {
            this.allowEmptyDirectory = allowEmptyDirectory;
            return this;
        }

        /**
         * Whether to allow getting the iterator even if the directory is empty, when the tar file has more than one
         * entry.
         */
        public Builder allowEmptyDirectory(boolean allowEmptyDirectory) {
            this.allowEmptyDirectory = Boolean.toString(allowEmptyDirectory);
            return this;
        }

        /**
         * Whether to preserve path elements when the file name contains path elements in the tar file.
         */
        public Builder preservePathElements(String preservePathElements) {
            this.preservePathElements = preservePathElements;
            return this;
        }

        /**
         * Whether to preserve path elements when the file name contains path elements in the tar file.
         */
        public Builder preservePathElements(boolean preservePathElements) {
            this.preservePathElements = Boolean.toString(preservePathElements);
            return this;
        }

        /**
         * The maximum decompressed size of a tar file (in bytes). An IOException is thrown if the decompressed size
         * exceeds this amount. Set to -1 to disable.
         *
         * @param maxDecompressedSize the maximum decompressed size of a tar file (in bytes)
         */
        public Builder maxDecompressedSize(String maxDecompressedSize) {
            this.maxDecompressedSize = maxDecompressedSize;
            return this;
        }

        /**
         * The maximum decompressed size of a tar file (in bytes). An IOException is thrown if the decompressed size
         * exceeds this amount. Set to -1 to disable.
         *
         * @param maxDecompressedSize the maximum decompressed size of a tar file (in bytes)
         */
        public Builder maxDecompressedSize(long maxDecompressedSize) {
            this.maxDecompressedSize = Long.toString(maxDecompressedSize);
            return this;
        }

        @Override
        public TarFileDataFormat end() {
            return new TarFileDataFormat(this);
        }
    }
}
