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
package org.apache.camel.component.cxf.jaxrs;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import jakarta.xml.soap.SOAPMessage;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.UnitOfWorkHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class CxfConverterSpooledSoapMessageTest {

    @Test
    void spooledSoapMessageIsCompleteWhenReturned(@TempDir Path dir) throws Exception {
        String xml = "<text>This message is larger than the spool threshold.</text>";
        // there is no SOAP implementation on the classpath of this module
        SOAPMessage message = mock(SOAPMessage.class);
        doAnswer(invocation -> {
            invocation.getArgument(0, OutputStream.class).write(xml.getBytes(StandardCharsets.UTF_8));
            return null;
        }).when(message).writeTo(any(OutputStream.class));

        try (CamelContext context = new DefaultCamelContext()) {
            StreamCachingStrategy strategy = context.getStreamCachingStrategy();
            strategy.setSpoolEnabled(true);
            strategy.setSpoolDirectory(dir.toFile());
            strategy.setSpoolThreshold(16);
            // a block cipher writes its last block only when the output stream of the spool file is closed, so the
            // message can be read only if that stream is not left open until the exchange completes
            strategy.setSpoolCipher("AES/CBC/PKCS5Padding");
            context.start();
            Exchange exchange = new DefaultExchange(context);

            InputStream is = CxfConverter.soapMessageToInputStream(message, exchange);

            assertFalse(assertInstanceOf(StreamCache.class, is).inMemory());
            assertEquals(xml, new String(is.readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(1, dir.toFile().listFiles(File::isFile).length);

            // the spool file is deleted when the exchange completes
            UnitOfWorkHelper.doneSynchronizations(exchange, exchange.getExchangeExtension().handoverCompletions());
            assertEquals(0, dir.toFile().listFiles(File::isFile).length);
        }
    }
}
