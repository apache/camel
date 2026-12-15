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
package org.apache.camel.component.tika;

import java.nio.charset.Charset;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.tika.config.loader.TikaLoader;

@UriParams
public class TikaConfiguration {

    @UriPath(description = "The operation: detect to detect the media type (MIME type) of the document with the Tika"
                           + " detectors, or parse to parse the document with the Tika AutoDetectParser into its"
                           + " content and metadata.")
    @Metadata(required = true)
    private TikaOperation operation;
    @UriParam(defaultValue = "xml",
              description = "The format of the content that the parse operation outputs. xml writes the XHTML document"
                            + " of the Tika parser as XML: the metadata as meta elements in the head and the content in"
                            + " the body. html writes the same document as HTML. text writes only the plain text of the"
                            + " body, with Tika's BodyContentHandler. The detect operation ignores this option.")
    private TikaParseOutputFormat tikaParseOutputFormat = TikaParseOutputFormat.xml;
    @UriParam(description = "The name of the character encoding (charset) that the parse operation writes its output in,"
                            + " such as UTF-8. Defaults to the default charset of the JVM (UTF-8 since Java 18). The"
                            + " xml output also declares this encoding in its XML declaration. The parse operation"
                            + " sets it as the charset of the exchange, so converting the output to text decodes it"
                            + " with this encoding. It is not the charset of the document that is parsed: Tika"
                            + " detects that. An encoding the JVM does not support fails the parse.")
    private String tikaParseOutputEncoding = Charset.defaultCharset().name();
    @UriParam(label = "advanced",
              description = "A custom Tika loader (org.apache.tika.config.loader.TikaLoader) that provides the"
                            + " detectors, the AutoDetectParser and the parse context. When set, tikaConfigFile is"
                            + " ignored.")
    private TikaLoader tikaLoader;
    @UriParam(label = "advanced",
              description = "The file system path of a Tika JSON configuration file (such as tika-config.json), which"
                            + " configures the parsers, the detectors, the AutoDetectParser and the parse context. When"
                            + " not set, Tika uses all the parsers and detectors found on the classpath. Ignored when"
                            + " tikaLoader is set.")
    private String tikaConfigFile;

    public TikaOperation getOperation() {
        return operation;
    }

    /**
     * The operation: detect to detect the media type (MIME type) of the document with the Tika detectors, or parse to
     * parse the document with the Tika AutoDetectParser into its content and metadata.
     */
    public void setOperation(TikaOperation operation) {
        this.operation = operation;
    }

    /**
     * The operation: detect to detect the media type (MIME type) of the document with the Tika detectors, or parse to
     * parse the document with the Tika AutoDetectParser into its content and metadata.
     */
    public void setOperation(String operation) {
        this.operation = TikaOperation.valueOf(operation);
    }

    public TikaParseOutputFormat getTikaParseOutputFormat() {
        return tikaParseOutputFormat;
    }

    /**
     * The format of the content that the parse operation outputs. xml writes the XHTML document of the Tika parser as
     * XML: the metadata as meta elements in the head and the content in the body. html writes the same document as
     * HTML. text writes only the plain text of the body, with Tika's BodyContentHandler. The detect operation ignores
     * this option.
     */
    public void setTikaParseOutputFormat(TikaParseOutputFormat tikaParseOutputFormat) {
        this.tikaParseOutputFormat = tikaParseOutputFormat;
    }

    public String getTikaParseOutputEncoding() {
        return tikaParseOutputEncoding;
    }

    /**
     * The name of the character encoding (charset) that the parse operation writes its output in, such as UTF-8.
     * Defaults to the default charset of the JVM (UTF-8 since Java 18). The xml output also declares this encoding in
     * its XML declaration. The parse operation sets it as the charset of the exchange, so converting the output to text
     * decodes it with this encoding. It is not the charset of the document that is parsed: Tika detects that. An
     * encoding the JVM does not support fails the parse.
     */
    public void setTikaParseOutputEncoding(String tikaParseOutputEncoding) {
        this.tikaParseOutputEncoding = tikaParseOutputEncoding;
    }

    public TikaLoader getTikaLoader() {
        return tikaLoader;
    }

    /**
     * A custom Tika loader (org.apache.tika.config.loader.TikaLoader) that provides the detectors, the AutoDetectParser
     * and the parse context. When set, tikaConfigFile is ignored.
     */
    public void setTikaLoader(TikaLoader tikaLoader) {
        this.tikaLoader = tikaLoader;
    }

    public String getTikaConfigFile() {
        return tikaConfigFile;
    }

    /**
     * The file system path of a Tika JSON configuration file (such as tika-config.json), which configures the parsers,
     * the detectors, the AutoDetectParser and the parse context. When not set, Tika uses all the parsers and detectors
     * found on the classpath. Ignored when tikaLoader is set.
     */
    public void setTikaConfigFile(String tikaConfigFile) {
        this.tikaConfigFile = tikaConfigFile;
    }
}
