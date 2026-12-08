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
package org.apache.camel.component.xslt.saxon;

import javax.xml.transform.TransformerFactory;

import net.sf.saxon.TransformerFactoryImpl;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.xslt.XsltAggregationStrategy;
import org.apache.camel.component.xslt.XsltBuilder;
import org.apache.camel.component.xslt.XsltOutput;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

@Metadata(label = "bean",
          description = "Aggregates messages with an XSLT stylesheet using Saxon: the stylesheet transforms the"
                        + " aggregated message and reads the body of each new message from an xsl:param.",
          annotations = { "interfaceName=org.apache.camel.AggregationStrategy" })
@Configurer(metadataOnly = true)
public class XsltSaxonAggregationStrategy extends XsltAggregationStrategy {

    // need to duplicate fields for code generation purpose

    @Metadata(description = "The stylesheet to aggregate with. Camel's default URI resolver loads it from the classpath"
                            + " when it has no scheme, and also supports file:, http:, https:, ref: and bean:.",
              required = true)
    private String xslFile;
    @Metadata(description = "The name of the exchange property that holds the body of the new message, as an"
                            + " org.w3c.dom.Document, while the stylesheet runs. The stylesheet reads it with an"
                            + " xsl:param of the same name.",
              defaultValue = "new-exchange")
    private String propertyName;
    @Metadata(defaultValue = "string", enums = "string,bytes,DOM,file",
              description = "The type of the message body that holds the aggregated result: string (java.lang.String),"
                            + " bytes (byte[]), DOM (org.w3c.dom.Document) or file. With file, the transformer writes the"
                            + " result to the file named in the CamelXsltFileName header and the body becomes that"
                            + " java.io.File; Saxon creates the parent directory of the file when it does not exist.")
    private XsltOutput output = XsltOutput.string;
    @Metadata(label = "advanced",
              description = "Not used: this strategy always compiles the stylesheet with the Saxon TransformerFactory"
                            + " (net.sf.saxon.TransformerFactoryImpl).")
    private String transformerFactoryClass;
    private TransformerFactory transformerFactory;

    public XsltSaxonAggregationStrategy(String xslFileLocation) {
        super(xslFileLocation);
        TransformerFactoryImpl factory = new TransformerFactoryImpl();
        try {
            XsltSaxonHelper.configureSecureProcessing(factory, true);
        } catch (Exception e) {
            throw new RuntimeCamelException("Cannot configure secure processing on the Saxon TransformerFactory", e);
        }
        XsltSaxonHelper.configureExternalAccess(factory);
        setTransformerFactory(factory);
    }

    @Override
    protected XsltBuilder createXsltBuilder() {
        XsltSaxonBuilder answer = getCamelContext().getInjector().newInstance(XsltSaxonBuilder.class);
        answer.setAllowStAX(true);
        return answer;
    }

}
