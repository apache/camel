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
package org.apache.camel.component.xmlsecurity;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.xmlsecurity.api.XmlSignatureConstants;
import org.apache.camel.component.xmlsecurity.processor.XmlVerifierConfiguration;
import org.apache.camel.component.xmlsecurity.processor.XmlVerifierProcessor;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

import static org.apache.camel.component.xmlsecurity.api.XmlSignatureConstants.SCHEME_VERIFIER;

/**
 * Verify the XML signatures of an XML document and return the signed content.
 */
@UriEndpoint(firstVersion = "2.12.0", scheme = SCHEME_VERIFIER, title = "XML Security Verify",
             syntax = "xmlsecurity-verify:name", producerOnly = true, category = { Category.SECURITY, Category.TRANSFORMATION },
             remote = false, headersClass = XmlSignatureConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                  format = "xml",
                                  description = "The signed XML document: text, bytes, a stream, a file or a DOM Document. A"
                                                + " document without a Signature element, a body that is not XML or no body"
                                                + " fails"),
           producerOut = @BodyType(value = Carrier.BYTES, javaType = "byte[]", dependsOn = "xmlSignature2Message",
                                   description = "The verified content as bytes, in the outputXmlEncoding when set: by"
                                                 + " default the document without its Signature for an enveloped or detached"
                                                 + " signature, and the content of the Object for an enveloping one, which is"
                                                 + " the plain text when it was signed with plainText; outputNodeSearchType"
                                                 + " picks another node. A signature that does not verify fails the exchange"))
public class XmlVerifierEndpoint extends DefaultEndpoint {

    @UriPath(description = "The name of the endpoint, chosen freely to tell endpoints apart. The component does not"
                           + " use it otherwise.")
    @Metadata(required = true)
    private String name;
    @UriParam
    private XmlVerifierConfiguration configuration;

    public XmlVerifierEndpoint(String uri, XmlVerifierComponent component,
                               XmlVerifierConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    public String getName() {
        return name;
    }

    /**
     * The name of the endpoint, chosen freely to tell endpoints apart. The component does not use it otherwise.
     */
    public void setName(String name) {
        this.name = name;
    }

    public XmlVerifierConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Configuration
     */
    public void setConfiguration(XmlVerifierConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() throws Exception {
        Processor processor = new XmlVerifierProcessor(getCamelContext(), getConfiguration());
        return new XmlSecurityProducer(this, processor);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        return null;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        Object ns = configuration.getOutputNodeSearch();
        if (ns instanceof String && ns.toString().startsWith("#")) {
            // its a reference lookup

        }

    }
}
