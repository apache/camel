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

import java.io.InputStream;
import java.util.function.Supplier;

import javax.xml.stream.XMLStreamReader;

import org.xml.sax.ContentHandler;
import org.xml.sax.InputSource;

import com.ctc.wstx.sr.ValidatingStreamReader;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.IOHelper;

/**
 * It uses SAX content handler to handle events.
 * <p/>
 * The {@link Exchange} is expected to contain a message body that is convertible to a {@link XMLStreamReader} (such as
 * text, a stream, a file or a {@link javax.xml.transform.Source}) or to an {@link InputStream} (such as bytes, a path
 * or a DOM document) to support StAX streaming.
 */
public class StAXProcessor implements Processor {
    private final Class<ContentHandler> contentHandlerClass;
    private final ContentHandler contentHandler;
    private final Supplier<ContentHandler> contentHandlerSupplier;

    public StAXProcessor(Class<ContentHandler> contentHandlerClass) {
        this.contentHandlerClass = contentHandlerClass;
        this.contentHandler = null;
        this.contentHandlerSupplier = null;
    }

    public StAXProcessor(ContentHandler contentHandler) {
        this.contentHandler = contentHandler;
        this.contentHandlerClass = null;
        this.contentHandlerSupplier = null;
    }

    /**
     * Uses the ContentHandler that the supplier returns for each message, such as a bean that is looked up in the
     * registry per message (a prototype-scoped bean then gives a new ContentHandler per message).
     */
    public StAXProcessor(Supplier<ContentHandler> contentHandlerSupplier) {
        this.contentHandlerSupplier = contentHandlerSupplier;
        this.contentHandler = null;
        this.contentHandlerClass = null;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        XMLStreamReader stream = null;
        InputStream is = null;
        try {
            Message in = exchange.getIn();
            stream = in.getBody(XMLStreamReader.class);
            if (stream == null) {
                // there is no direct converter from a byte[], a Path or a DOM Document, so read the body as a stream
                // (the stream is parsed by the same secured XMLInputFactory as the other bodies). A converter that
                // fails throws a TypeConversionException above, so only a body without a converter gets here
                is = in.getMandatoryBody(InputStream.class);
                stream = exchange.getContext().getTypeConverter().mandatoryConvertTo(XMLStreamReader.class, exchange, is);
            }
            StaxStreamXMLReader reader = new StaxStreamXMLReader(stream);
            ContentHandler handler;
            if (this.contentHandlerClass != null) {
                handler = this.contentHandlerClass.getDeclaredConstructor().newInstance();
            } else if (this.contentHandlerSupplier != null) {
                handler = this.contentHandlerSupplier.get();
            } else {
                handler = this.contentHandler;
            }

            reader.setContentHandler(handler);
            // InputSource is ignored anyway
            reader.parse((InputSource) null);
            if (ExchangeHelper.isOutCapable(exchange)) {
                exchange.getOut().setHeaders(exchange.getIn().getHeaders());
                exchange.getOut().setBody(handler);
            } else {
                exchange.getIn().setBody(handler);
            }
        } finally {
            try {
                if (stream != null) {
                    stream.close();
                    if (stream instanceof ValidatingStreamReader validatingStreamReader) {
                        // didn't find any method without using the woodstox package
                        validatingStreamReader.closeCompletely();
                    }
                }
            } finally {
                // closing the reader does not close the stream we opened (such as on a Path), also close it when
                // closing the reader fails
                IOHelper.close(is);
            }
        }
    }

}
