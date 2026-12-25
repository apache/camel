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
 * Marshal and unmarshal Java lists and maps to/from flat files (such as CSV, delimited, or fixed length formats) using
 * <a href="https://github.com/appendium/flatpack">Flatpack</a> library.
 */
@Metadata(firstVersion = "2.1.0", label = "dataformat,transformation,csv", title = "Flatpack",
          description = "Marshal and unmarshal Java lists and maps to/from flat files (such as CSV, delimited, or fixed length formats) using Flatpack library")
@XmlRootElement(name = "flatpack")
@XmlAccessorType(XmlAccessType.FIELD)
public class FlatpackDataFormat extends DataFormatDefinition {

    @XmlAttribute
    @Metadata(description = "The flatpack pzmap configuration file. Can be omitted in simpler situations, but its preferred to use the pzmap.")
    private String definition;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean", description = "Delimited or fixed. Is by default false = delimited.")
    private String fixed;
    @XmlAttribute
    @Metadata(defaultValue = ",", description = "The delimiter char (could be ; , or similar).")
    private String delimiter;
    @XmlAttribute
    @Metadata(defaultValue = "true", javaType = "java.lang.Boolean",
              description = "Whether the first line is ignored for delimited files (for the column headers). Is by default true.")
    private String ignoreFirstRecord;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "Allows for lines to be shorter than expected and ignores the extra characters.")
    private String allowShortLines;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "Allows for lines to be longer than expected and ignores the extra characters.")
    private String ignoreExtraColumns;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "Whether unmarshal fails when FlatPack reports a parse error or a line that it leaves out, such as a delimited line with an odd number of text qualifiers. By default, lines that cannot be parsed are left out of the result. The lines that allowShortLines pads and ignoreExtraColumns truncates are not errors.")
    private String failOnError;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "If the text is qualified with a character. Uses quote character by default.")
    private String textQualifier;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "net.sf.flatpack.ParserFactory",
              description = "References to a custom parser factory to lookup in the registry.")
    private String parserFactory;

    public FlatpackDataFormat() {
        super("flatpack");
    }

    protected FlatpackDataFormat(FlatpackDataFormat source) {
        super(source);
        this.definition = source.definition;
        this.fixed = source.fixed;
        this.delimiter = source.delimiter;
        this.ignoreFirstRecord = source.ignoreFirstRecord;
        this.allowShortLines = source.allowShortLines;
        this.ignoreExtraColumns = source.ignoreExtraColumns;
        this.failOnError = source.failOnError;
        this.textQualifier = source.textQualifier;
        this.parserFactory = source.parserFactory;
    }

    private FlatpackDataFormat(Builder builder) {
        this();
        this.definition = builder.definition;
        this.fixed = builder.fixed;
        this.delimiter = builder.delimiter;
        this.ignoreFirstRecord = builder.ignoreFirstRecord;
        this.allowShortLines = builder.allowShortLines;
        this.ignoreExtraColumns = builder.ignoreExtraColumns;
        this.failOnError = builder.failOnError;
        this.textQualifier = builder.textQualifier;
        this.parserFactory = builder.parserFactory;
    }

    @Override
    public FlatpackDataFormat copyDefinition() {
        return new FlatpackDataFormat(this);
    }

    public String getDefinition() {
        return definition;
    }

    public void setDefinition(String definition) {
        this.definition = definition;
    }

    public String getFixed() {
        return fixed;
    }

    public void setFixed(String fixed) {
        this.fixed = fixed;
    }

    public String getIgnoreFirstRecord() {
        return ignoreFirstRecord;
    }

    public void setIgnoreFirstRecord(String ignoreFirstRecord) {
        this.ignoreFirstRecord = ignoreFirstRecord;
    }

    public String getTextQualifier() {
        return textQualifier;
    }

    public void setTextQualifier(String textQualifier) {
        this.textQualifier = textQualifier;
    }

    public String getDelimiter() {
        return delimiter;
    }

    public void setDelimiter(String delimiter) {
        this.delimiter = delimiter;
    }

    public String getAllowShortLines() {
        return allowShortLines;
    }

    public void setAllowShortLines(String allowShortLines) {
        this.allowShortLines = allowShortLines;
    }

    public String getIgnoreExtraColumns() {
        return ignoreExtraColumns;
    }

    public void setIgnoreExtraColumns(String ignoreExtraColumns) {
        this.ignoreExtraColumns = ignoreExtraColumns;
    }

    public String getFailOnError() {
        return failOnError;
    }

    public void setFailOnError(String failOnError) {
        this.failOnError = failOnError;
    }

    public String getParserFactory() {
        return parserFactory;
    }

    public void setParserFactory(String parserFactory) {
        this.parserFactory = parserFactory;
    }

    /**
     * {@code Builder} is a specific builder for {@link FlatpackDataFormat}.
     */
    @XmlTransient
    public static class Builder implements DataFormatBuilder<FlatpackDataFormat> {

        private String definition;
        private String fixed;
        private String delimiter;
        private String ignoreFirstRecord;
        private String allowShortLines;
        private String ignoreExtraColumns;
        private String failOnError;
        private String textQualifier;
        private String parserFactory;

        /**
         * The flatpack pzmap configuration file. Can be omitted in simpler situations, but its preferred to use the
         * pzmap.
         */
        public Builder definition(String definition) {
            this.definition = definition;
            return this;
        }

        /**
         * Delimited or fixed. Is by default false = delimited.
         */
        public Builder fixed(String fixed) {
            this.fixed = fixed;
            return this;
        }

        /**
         * Delimited or fixed. Is by default false = delimited.
         */
        public Builder fixed(boolean fixed) {
            this.fixed = Boolean.toString(fixed);
            return this;
        }

        /**
         * Whether the first line is ignored for delimited files (for the column headers). Is by default true.
         */
        public Builder ignoreFirstRecord(String ignoreFirstRecord) {
            this.ignoreFirstRecord = ignoreFirstRecord;
            return this;
        }

        /**
         * Whether the first line is ignored for delimited files (for the column headers). Is by default true.
         */
        public Builder ignoreFirstRecord(boolean ignoreFirstRecord) {
            this.ignoreFirstRecord = Boolean.toString(ignoreFirstRecord);
            return this;
        }

        /**
         * If the text is qualified with a character. Uses quote character by default.
         */
        public Builder textQualifier(String textQualifier) {
            this.textQualifier = textQualifier;
            return this;
        }

        /**
         * The delimiter char (could be ; , or similar).
         */
        public Builder delimiter(String delimiter) {
            this.delimiter = delimiter;
            return this;
        }

        /**
         * Allows for lines to be shorter than expected and ignores the extra characters.
         */
        public Builder allowShortLines(String allowShortLines) {
            this.allowShortLines = allowShortLines;
            return this;
        }

        /**
         * Allows for lines to be shorter than expected and ignores the extra characters.
         */
        public Builder allowShortLines(boolean allowShortLines) {
            this.allowShortLines = Boolean.toString(allowShortLines);
            return this;
        }

        /**
         * Allows for lines to be longer than expected and ignores the extra characters.
         */
        public Builder ignoreExtraColumns(String ignoreExtraColumns) {
            this.ignoreExtraColumns = ignoreExtraColumns;
            return this;
        }

        /**
         * Allows for lines to be longer than expected and ignores the extra characters.
         */
        public Builder ignoreExtraColumns(boolean ignoreExtraColumns) {
            this.ignoreExtraColumns = Boolean.toString(ignoreExtraColumns);
            return this;
        }

        /**
         * Whether unmarshal fails when FlatPack reports a parse error or a line that it leaves out, such as a delimited
         * line with an odd number of text qualifiers. By default, lines that cannot be parsed are left out of the
         * result. The lines that allowShortLines pads and ignoreExtraColumns truncates are not errors.
         */
        public Builder failOnError(String failOnError) {
            this.failOnError = failOnError;
            return this;
        }

        /**
         * Whether unmarshal fails when FlatPack reports a parse error or a line that it leaves out, such as a delimited
         * line with an odd number of text qualifiers. By default, lines that cannot be parsed are left out of the
         * result. The lines that allowShortLines pads and ignoreExtraColumns truncates are not errors.
         */
        public Builder failOnError(boolean failOnError) {
            this.failOnError = Boolean.toString(failOnError);
            return this;
        }

        /**
         * References to a custom parser factory to lookup in the registry.
         */
        public Builder parserFactory(String parserFactory) {
            this.parserFactory = parserFactory;
            return this;
        }

        @Override
        public FlatpackDataFormat end() {
            return new FlatpackDataFormat(this);
        }
    }
}
