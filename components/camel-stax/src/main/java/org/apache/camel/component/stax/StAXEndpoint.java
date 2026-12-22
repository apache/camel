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
package org.apache.camel.component.stax;

import org.xml.sax.ContentHandler;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Processor;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ProcessorEndpoint;

/**
 * Parse XML payloads with a StAX reader and send the parse events to a SAX ContentHandler.
 */
@UriEndpoint(firstVersion = "2.9.0", scheme = "stax", title = "StAX", syntax = "stax:contentHandlerClass", producerOnly = true,
             remote = false, category = { Category.TRANSFORMATION })
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                  format = "xml",
                                  description = "The XML to parse: text, bytes, a stream, a file or path, a"
                                                + " javax.xml.transform.Source or a DOM Document. A Map or no body fail"),
           producerOut = @BodyType(value = Carrier.POJO, dependsOn = "contentHandlerClass",
                                   description = "The ContentHandler after the parse: a new instance of contentHandlerClass"
                                                 + " per message, or the bean of a #bean reference (looked up per message)"))
public class StAXEndpoint extends ProcessorEndpoint {

    @UriPath(description = "The fully qualified class name of the org.xml.sax.ContentHandler that receives the parse events."
                           + " The producer creates a new instance per message with the no-argument constructor and"
                           + " sets it as the message body after the parse. Use the #beanName syntax to use a"
                           + " ContentHandler bean from the registry instead: the bean is looked up per message, so a"
                           + " prototype-scoped bean gives a new ContentHandler per message, while a singleton bean is"
                           + " shared by all messages, also by messages that are parsed at the same time.")
    @Metadata(required = true)
    private String contentHandlerClass;

    public StAXEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    public String getContentHandlerClass() {
        return contentHandlerClass;
    }

    /**
     * The fully qualified class name of the org.xml.sax.ContentHandler that receives the parse events. The producer
     * creates a new instance per message with the no-argument constructor and sets it as the message body after the
     * parse. Use the #beanName syntax to use a ContentHandler bean from the registry instead: the bean is looked up per
     * message, so a prototype-scoped bean gives a new ContentHandler per message, while a singleton bean is shared by
     * all messages, also by messages that are parsed at the same time.
     */
    public void setContentHandlerClass(String contentHandlerClass) {
        this.contentHandlerClass = contentHandlerClass;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        Processor target;
        if (EndpointHelper.isReferenceParameter(contentHandlerClass)) {
            // the full value: resolveReferenceParameter understands #name, #bean:, #type: and #class:
            String name = contentHandlerClass;
            // fail at startup when there is no such bean
            EndpointHelper.resolveReferenceParameter(getCamelContext(), name, ContentHandler.class, true);
            // look up the bean per message: a prototype-scoped bean then gives a new ContentHandler per message,
            // while a singleton bean is the same ContentHandler for all messages
            target = new StAXProcessor(
                    () -> EndpointHelper.resolveReferenceParameter(getCamelContext(), name, ContentHandler.class, true));
        } else {
            Class<ContentHandler> clazz
                    = getCamelContext().getClassResolver().resolveMandatoryClass(contentHandlerClass, ContentHandler.class);
            target = new StAXProcessor(clazz);
        }

        setProcessor(target);
    }

}
