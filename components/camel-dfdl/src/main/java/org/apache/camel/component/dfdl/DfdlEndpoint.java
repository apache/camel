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
package org.apache.camel.component.dfdl;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.channels.Channels;

import org.w3c.dom.Document;

import org.apache.camel.Category;
import org.apache.camel.Exchange;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ProcessorEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.apache.daffodil.japi.Daffodil;
import org.apache.daffodil.japi.DataProcessor;
import org.apache.daffodil.japi.Diagnostic;
import org.apache.daffodil.japi.ParseResult;
import org.apache.daffodil.japi.ProcessorFactory;
import org.apache.daffodil.japi.UnparseResult;
import org.apache.daffodil.japi.infoset.W3CDOMInfosetInputter;
import org.apache.daffodil.japi.infoset.W3CDOMInfosetOutputter;
import org.apache.daffodil.japi.io.InputSourceDataInputStream;

/**
 * Transform fixed format data, such as EDI messages, to and from XML with a DFDL (Data Format Description Language)
 * schema, using Apache Daffodil.
 */
@UriEndpoint(firstVersion = "4.11.0", scheme = "dfdl", title = "DFDL", syntax = "dfdl:schemaUri", producerOnly = true,
             category = { Category.TRANSFORMATION })
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  byOption = @BodyType.When(option = "parseDirection", value = "UNPARSE",
                                                            carriers = {
                                                                    Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                    Carrier.FILE, Carrier.POJO }),
                                  description = "Data in the format the DFDL schema describes, such as an EDI message, to"
                                                + " parse. UNPARSE takes the XML infoset as text, bytes, a stream, a file or a"
                                                + " DOM Document. A Map or no body fails"),
           producerOut = @BodyType(value = Carrier.POJO, javaType = "org.w3c.dom.Document",
                                   byOption = @BodyType.When(option = "parseDirection", value = "UNPARSE",
                                                             carriers = Carrier.BYTES,
                                                             javaType = "java.io.ByteArrayOutputStream"),
                                   description = "The XML infoset as a DOM Document. UNPARSE gives the data in the format the"
                                                 + " DFDL schema describes as bytes, in a ByteArrayOutputStream"))
public class DfdlEndpoint extends ProcessorEndpoint {

    @UriPath
    @Metadata(required = true,
              description = "The location of the DFDL schema (an XML Schema with DFDL annotations), loaded from the"
                            + " classpath by default (with the file system as fallback), or from the file system with the"
                            + " file: prefix. Apache Daffodil compiles the schema once, when the endpoint starts, and a"
                            + " schema error fails the start.")
    private String schemaUri;

    @UriParam
    @Metadata(defaultValue = "PARSE",
              description = "Whether to parse or unparse the message body. PARSE reads the body as bytes of the data"
                            + " the DFDL schema describes and sets the body to the XML infoset as a DOM Document. UNPARSE"
                            + " reads the body as the XML infoset, converted to a DOM Document, and sets the body to the"
                            + " data as a ByteArrayOutputStream. A diagnostic error fails the exchange with a"
                            + " DfdlParseException or DfdlUnparseException that holds the Daffodil diagnostics.")
    private ParseDirection parseDirection;

    @UriParam(description = "The name of the global element of the DFDL schema to use as the root of the infoset. It"
                            + " takes effect only when rootNamespace is set as well; otherwise Apache Daffodil uses the first"
                            + " global element declaration of the schema.",
              label = "advanced", defaultValue = "")
    private String rootElement = "";

    @UriParam(description = "The namespace of the root element set by rootElement. It takes effect only when rootElement"
                            + " is set as well, so a root element in no namespace cannot be selected.",
              label = "advanced", defaultValue = "")
    private String rootNamespace = "";

    private DataProcessor daffodilProcessor;

    public DfdlEndpoint(String uri, DfdlComponent component, String schemaFile) {
        super(uri, component);
        this.schemaUri = schemaFile;
    }

    @Override
    public void doInit() throws Exception {
        super.doInit();
        ProcessorFactory processorFactory;
        Resource schemaResource = ResourceHelper.resolveMandatoryResource(getCamelContext(), getSchemaUri());
        if (getRootElement() != null && !getRootElement().isEmpty() &&
                getRootNamespace() != null && !getRootNamespace().isEmpty()) {
            processorFactory
                    = Daffodil.compiler().compileSource(schemaResource.getURI(), getRootElement(), getRootNamespace());
        } else {
            processorFactory = Daffodil.compiler().compileSource(schemaResource.getURI());
        }
        if (processorFactory.isError()) {
            StringBuilder buf = new StringBuilder("Failed to initialize dfdl endpoint: [");
            for (Diagnostic d : processorFactory.getDiagnostics()) {
                buf.append(d.getMessage()).append("; ");
            }
            buf.append("]");
            throw new IOException(buf.toString());
        }
        this.daffodilProcessor = processorFactory.onPath("/");
    }

    @Override
    protected void onExchange(Exchange exchange) throws Exception {
        if (getParseDirection() == ParseDirection.UNPARSE) {
            Document xmlDocument = exchange.getIn().getMandatoryBody(Document.class);
            W3CDOMInfosetInputter inputter = new W3CDOMInfosetInputter(xmlDocument);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            UnparseResult result = this.daffodilProcessor.unparse(inputter, Channels.newChannel(bos));
            if (result.isError()) {
                exchange.setException(new DfdlUnparseException(result));
                return;
            }
            exchange.getMessage().setBody(bos);
        } else {
            byte[] binary = exchange.getIn().getMandatoryBody(byte[].class);
            var inputStream = new InputSourceDataInputStream(binary);
            var outputter = new W3CDOMInfosetOutputter();
            ParseResult result = this.daffodilProcessor.parse(inputStream, outputter);
            if (result.isError()) {
                exchange.setException(new DfdlParseException(result));
                return;
            }
            exchange.getMessage().setBody(outputter.getResult());
        }
    }

    public ParseDirection getParseDirection() {
        return parseDirection;
    }

    /**
     * Whether to parse or unparse the message body. PARSE reads the body as bytes of the data the DFDL schema describes
     * and sets the body to the XML infoset as a DOM Document. UNPARSE reads the body as the XML infoset, converted to a
     * DOM Document, and sets the body to the data as a ByteArrayOutputStream. A diagnostic error fails the exchange
     * with a DfdlParseException or DfdlUnparseException that holds the Daffodil diagnostics.
     */
    public void setParseDirection(ParseDirection direction) {
        this.parseDirection = direction;
    }

    public String getSchemaUri() {
        return schemaUri;
    }

    /**
     * The location of the DFDL schema (an XML Schema with DFDL annotations), loaded from the classpath by default (with
     * the file system as fallback), or from the file system with the file: prefix. Apache Daffodil compiles the schema
     * once, when the endpoint starts, and a schema error fails the start.
     */
    public void setSchemaUri(String schemaUri) {
        this.schemaUri = schemaUri;
    }

    public String getRootElement() {
        return rootElement;
    }

    /**
     * The name of the global element of the DFDL schema to use as the root of the infoset. It takes effect only when
     * rootNamespace is set as well; otherwise Apache Daffodil uses the first global element declaration of the schema.
     */
    public void setRootElement(String rootElement) {
        this.rootElement = rootElement;
    }

    public String getRootNamespace() {
        return rootNamespace;
    }

    /**
     * The namespace of the root element set by rootElement. It takes effect only when rootElement is set as well, so a
     * root element in no namespace cannot be selected.
     */
    public void setRootNamespace(String rootNamespace) {
        this.rootNamespace = rootNamespace;
    }
}
