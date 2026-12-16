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
package org.apache.camel.processor.transformer;

import java.nio.charset.StandardCharsets;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.Transformer;

/**
 * Generic String data type converts Exchange payload to String representation using the Camel message body converter
 * mechanism. By default, uses UTF-8 charset as encoding.
 */
@DataTypeTransformer(name = "text-plain",
                     description = "Converts the body to a String, reading bytes and streams as UTF-8, and sets the"
                                   + " Content-Type header to text/plain")
@BodyTypes(transformerIn = @BodyType(value = {
        Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.VALUE,
        Carrier.NULL },
                                     description = "Text, bytes, a stream, a file or a value such as a number, and a"
                                                   + " null body stays null; a Map, a List or an object would become"
                                                   + " its toString()"),
           transformerOut = @BodyType(value = { Carrier.TEXT, Carrier.NULL }, javaType = "java.lang.String", format = "text",
                                      description = "A String, or null for a null body"))
public class StringDataTypeTransformer extends Transformer {

    private static final Transformer DELEGATE = new TypeConverterTransformer(String.class);

    @Override
    public void transform(Message message, DataType from, DataType to) throws Exception {
        // Save the original charset to restore after conversion, so we don't clobber
        // a charset set by the user or a previous transformer on the exchange.
        Exchange exchange = message.getExchange();
        Object originalCharset = exchange.getProperty(ExchangePropertyKey.CHARSET_NAME);
        exchange.setProperty(ExchangePropertyKey.CHARSET_NAME, StandardCharsets.UTF_8.name());

        try {
            DELEGATE.transform(message, from, to);
        } finally {
            // Restore: null removes the property; any other value restores the original.
            if (originalCharset == null) {
                exchange.removeProperty(ExchangePropertyKey.CHARSET_NAME);
            } else {
                exchange.setProperty(ExchangePropertyKey.CHARSET_NAME, originalCharset);
            }
        }

        message.setHeader(Exchange.CONTENT_TYPE, "text/plain");
    }
}
