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
package org.apache.camel.component.flatpack;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.file.Path;

import net.sf.flatpack.DataSet;
import net.sf.flatpack.DefaultParserFactory;
import net.sf.flatpack.Parser;
import net.sf.flatpack.ParserFactory;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.processor.loadbalancer.LoadBalancer;
import org.apache.camel.processor.loadbalancer.RoundRobinLoadBalancer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultPollingEndpoint;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;

/**
 * Parse fixed-length and delimited files with the FlatPack library, and send the rows to the consumers of the same
 * endpoint.
 */
@UriEndpoint(firstVersion = "1.4.0", scheme = "flatpack", title = "Flatpack", syntax = "flatpack:type:resourceUri",
             remote = false, category = { Category.TRANSFORMATION }, headersClass = FlatpackConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "net.sf.flatpack.DataSet",
                                   description = "The Flatpack DataSet the producer parsed. With splitRows, one message per row,"
                                                 + " with a DataSet of that one row that converts to a Map. With"
                                                 + " splitRows=false, the whole DataSet: convert it to a List of Maps"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }, format = "text",
                                  description = "The fixed-width or delimited data to parse, such as a file from the file"
                                                + " consumer, a java.io.File or a java.nio.file.Path; a Map or a List fails."
                                                + " The rows go to the consumer of the same endpoint, and an exception there"
                                                + " fails the producer"),
           producerOut = @BodyType(value = Carrier.UNCHANGED))
public class FlatpackEndpoint extends DefaultPollingEndpoint {

    private LoadBalancer loadBalancer = new RoundRobinLoadBalancer();
    private ParserFactory parserFactory = DefaultParserFactory.getInstance();

    @UriPath(description = "The FlatPack parser to use: fixed for fixed-length records, where the PZMAP mapping file"
                           + " gives the length of each column, or delim for delimited records, such as CSV. It is the"
                           + " first part of the path, such as flatpack:fixed:people.pzmap.xml. A path that starts with"
                           + " neither fixed: nor delim:, such as flatpack:foo, is a delimited endpoint without a mapping"
                           + " file, where foo is only a name.")
    @Metadata(required = false, defaultValue = "delim")
    private FlatpackType type;
    @UriPath(description = "The PZMAP mapping file (FlatPack XML) that defines the records and columns, read again for"
                           + " every message. It is loaded as a Camel resource: from the classpath by default, or with a"
                           + " prefix such as file: or http:. Required for fixed. For delim it can be left out, and the"
                           + " first line of the data then gives the column names.")
    @Metadata(required = true, supportFileReference = true)
    private String resourceUri;

    @UriParam(defaultValue = "true",
              description = "Whether to send each parsed row to the consumer as a separate message, with a DataSet of that"
                            + " one row in the body (it converts to a Map) and the index of the row, starting at 0, in"
                            + " the CamelFlatpackCounter header. If false, the consumer gets one message with the whole"
                            + " DataSet (it converts to a List of Maps), and the header holds the number of rows. Header"
                            + " and trailer records are rows too.")
    private boolean splitRows = true;
    @UriParam(description = "Whether a line that is shorter than the mapping defines is padded instead of being a parse"
                            + " error: a fixed-length line is padded with spaces to the record length, and a delimited line"
                            + " gets empty values for the missing columns. On a parse error, or a line that FlatPack leaves"
                            + " out, such as a delimited line with an odd number of text qualifiers, the producer fails"
                            + " with a FlatpackException before it sends any row.")
    private boolean allowShortLines;
    @UriParam(description = "Whether a line that is longer than the mapping defines is truncated instead of being a parse"
                            + " error: a fixed-length line is cut to the record length, and the extra columns of a"
                            + " delimited line are dropped. On a parse error, or a line that FlatPack leaves out, such as"
                            + " a delimited line with an odd number of text qualifiers, the producer fails with a"
                            + " FlatpackException before it sends any row.")
    private boolean ignoreExtraColumns;

    // delimited
    @UriParam(defaultValue = ",",
              description = "The character between the columns of a delimited record, such as a comma or a semicolon."
                            + " Not used for fixed.")
    private char delimiter = ',';
    @UriParam(description = "The text qualifier: the character around a delimited value that contains the delimiter, a"
                            + " line break or the qualifier itself (written twice). The default is the double quote. Not"
                            + " used for fixed.")
    private char textQualifier = '"';
    @UriParam(defaultValue = "true",
              description = "Whether to skip the first line of delimited data, such as a line of column names, when a"
                            + " PZMAP mapping file defines the columns. Without a mapping file the first line always gives"
                            + " the column names, and this option is not used. Not used for fixed.")
    private boolean ignoreFirstRecord = true;

    public FlatpackEndpoint() {
    }

    public FlatpackEndpoint(String endpointUri, Component component, String resourceUri) {
        super(endpointUri, component);
        this.resourceUri = resourceUri;
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new FlatpackProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        FlatpackConsumer consumer = new FlatpackConsumer(this, processor, loadBalancer);
        configureConsumer(consumer);
        return consumer;
    }

    public void processDataSet(Exchange originalExchange, DataSet dataSet, int counter) throws Exception {
        Exchange exchange = ExchangeHelper.createCorrelatedCopy(originalExchange, false);
        Message in = exchange.getIn();
        in.setBody(dataSet);
        in.setHeader(FlatpackConstants.FLATPACK_COUNTER, counter);
        loadBalancer.process(exchange);
        if (exchange.getException() != null && originalExchange.getException() == null) {
            // a failure in the consumer route fails the original exchange
            originalExchange.setException(exchange.getException());
        }
    }

    public Parser createParser(Exchange exchange) throws Exception {
        if (FlatpackType.fixed == type) {
            Reader bodyReader = getBodyReader(exchange);
            try {
                return createFixedParser(resourceUri, bodyReader, ExchangeHelper.getCharsetName(exchange));
            } catch (Exception e) {
                // must close reader in case of some exception
                IOHelper.close(bodyReader);
                throw e;
            }
        } else {
            return createDelimitedParser(exchange);
        }
    }

    /**
     * @deprecated use {@link #createParser(Exchange)}, which reads the mapping with the charset of the exchange
     */
    @Deprecated
    protected Parser createFixedParser(String resourceUri, Reader bodyReader) throws IOException {
        return createFixedParser(resourceUri, bodyReader, Charset.defaultCharset().name());
    }

    private Parser createFixedParser(String resourceUri, Reader bodyReader, String charsetName) throws IOException {
        InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), resourceUri);
        // the mapping is read with the same charset as the mapping of delimited data
        InputStreamReader reader = new InputStreamReader(is, charsetName);
        Parser parser = getParserFactory().newFixedLengthParser(reader, bodyReader);
        configureParser(parser);
        return parser;
    }

    public Parser createDelimitedParser(Exchange exchange) throws InvalidPayloadException, IOException {
        Reader bodyReader = getBodyReader(exchange);
        try {
            Parser parser;
            if (ObjectHelper.isEmpty(getResourceUri())) {
                parser = getParserFactory().newDelimitedParser(bodyReader, delimiter, textQualifier);
            } else {
                InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), resourceUri);
                InputStreamReader reader = new InputStreamReader(is, ExchangeHelper.getCharsetName(exchange));
                parser = getParserFactory().newDelimitedParser(reader, bodyReader, delimiter, textQualifier,
                        ignoreFirstRecord);
            }
            configureParser(parser);
            return parser;
        } catch (IOException | RuntimeException e) {
            // must close reader in case of some exception, such as a missing mapping
            IOHelper.close(bodyReader);
            throw e;
        }
    }

    private void configureParser(Parser parser) {
        // ignoreParseWarnings is not set, as it would hide every warning, such as a delimited line with an odd number
        // of text qualifiers that FlatPack leaves out; the producer accepts the warnings of padded and truncated lines
        if (isAllowShortLines()) {
            parser.setHandlingShortLines(true);
        }
        if (isIgnoreExtraColumns()) {
            parser.setIgnoreExtraColumns(true);
        }
    }

    private static Reader getBodyReader(Exchange exchange) throws InvalidPayloadException {
        Message in = exchange.getIn();
        Object body = in.getBody();
        if (body instanceof File || body instanceof Path) {
            // there is no type converter from a File or Path to a Reader, only to a BufferedReader
            return in.getMandatoryBody(BufferedReader.class);
        }
        return in.getMandatoryBody(Reader.class);
    }

    // Properties
    //-------------------------------------------------------------------------

    public String getResourceUri() {
        return resourceUri;
    }

    public ParserFactory getParserFactory() {
        return parserFactory;
    }

    public void setParserFactory(ParserFactory parserFactory) {
        this.parserFactory = parserFactory;
    }

    public LoadBalancer getLoadBalancer() {
        return loadBalancer;
    }

    public void setLoadBalancer(LoadBalancer loadBalancer) {
        this.loadBalancer = loadBalancer;
    }

    public boolean isSplitRows() {
        return splitRows;
    }

    /**
     * Whether to send each parsed row to the consumer as a separate message, with a DataSet of that one row in the body
     * (it converts to a Map) and the index of the row, starting at 0, in the CamelFlatpackCounter header. If false, the
     * consumer gets one message with the whole DataSet (it converts to a List of Maps), and the header holds the number
     * of rows. Header and trailer records are rows too.
     */
    public void setSplitRows(boolean splitRows) {
        this.splitRows = splitRows;
    }

    public boolean isAllowShortLines() {
        return this.allowShortLines;
    }

    /**
     * Whether a line that is shorter than the mapping defines is padded instead of being a parse error: a fixed-length
     * line is padded with spaces to the record length, and a delimited line gets empty values for the missing columns.
     * On a parse error, or a line that FlatPack leaves out, such as a delimited line with an odd number of text
     * qualifiers, the producer fails with a FlatpackException before it sends any row.
     */
    public void setAllowShortLines(boolean allowShortLines) {
        this.allowShortLines = allowShortLines;
    }

    /**
     * Whether a line that is longer than the mapping defines is truncated instead of being a parse error: a
     * fixed-length line is cut to the record length, and the extra columns of a delimited line are dropped. On a parse
     * error, or a line that FlatPack leaves out, such as a delimited line with an odd number of text qualifiers, the
     * producer fails with a FlatpackException before it sends any row.
     */
    public void setIgnoreExtraColumns(boolean ignoreExtraColumns) {
        this.ignoreExtraColumns = ignoreExtraColumns;
    }

    public boolean isIgnoreExtraColumns() {
        return ignoreExtraColumns;
    }

    public FlatpackType getType() {
        return type;
    }

    /**
     * The FlatPack parser to use: fixed for fixed-length records, where the PZMAP mapping file gives the length of each
     * column, or delim for delimited records, such as CSV. It is the first part of the path, such as
     * flatpack:fixed:people.pzmap.xml. A path that starts with neither fixed: nor delim:, such as flatpack:foo, is a
     * delimited endpoint without a mapping file, where foo is only a name.
     */
    public void setType(FlatpackType type) {
        this.type = type;
    }

    /**
     * The PZMAP mapping file (FlatPack XML) that defines the records and columns, read again for every message. It is
     * loaded as a Camel resource: from the classpath by default, or with a prefix such as file: or http:. Required for
     * fixed. For delim it can be left out, and the first line of the data then gives the column names.
     */
    public void setResourceUri(String resourceUri) {
        this.resourceUri = resourceUri;
    }

    public char getDelimiter() {
        return delimiter;
    }

    /**
     * The character between the columns of a delimited record, such as a comma or a semicolon. Not used for fixed.
     */
    public void setDelimiter(char delimiter) {
        this.delimiter = delimiter;
    }

    public char getTextQualifier() {
        return textQualifier;
    }

    /**
     * The text qualifier: the character around a delimited value that contains the delimiter, a line break or the
     * qualifier itself (written twice). The default is the double quote. Not used for fixed.
     */
    public void setTextQualifier(char textQualifier) {
        this.textQualifier = textQualifier;
    }

    public boolean isIgnoreFirstRecord() {
        return ignoreFirstRecord;
    }

    /**
     * Whether to skip the first line of delimited data, such as a line of column names, when a PZMAP mapping file
     * defines the columns. Without a mapping file the first line always gives the column names, and this option is not
     * used. Not used for fixed.
     */
    public void setIgnoreFirstRecord(boolean ignoreFirstRecord) {
        this.ignoreFirstRecord = ignoreFirstRecord;
    }
}
