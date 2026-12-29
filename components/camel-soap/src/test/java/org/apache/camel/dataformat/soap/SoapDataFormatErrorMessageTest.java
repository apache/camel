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
package org.apache.camel.dataformat.soap;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;

import com.example.customerservice.GetCustomersByName;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoapDataFormatErrorMessageTest {

    @Test
    void invalidPackageReportsContextPathAndPackageRequirements() throws Exception {
        String path = getClass().getPackageName();
        try (var camel = new DefaultCamelContext(); var soap = new SoapDataFormat(path)) {
            soap.setCamelContext(camel);
            var failure = assertThrows(RuntimeCamelException.class, soap::start);
            var error = assertInstanceOf(JAXBException.class, failure.getCause());
            String message = error.getMessage();
            assertTrue(message.contains("contextPath: " + path), message);
            assertTrue(message.contains("ObjectFactory"), message);
            assertTrue(message.contains("jaxb.index"), message);
            assertFalse(message.contains("contextPathIsClassName"), message);
            var cause = assertInstanceOf(JAXBException.class, error.getCause());
            assertTrue(message.contains("Reason: " + cause), message);
        }
    }

    @Test
    void missingContextPathWarnsAtStartup() throws Exception {
        List<String> warnings = startupWarnings(new SoapDataFormat());
        assertEquals(1, warnings.size());
        String message = warnings.get(0);
        assertTrue(message.contains("contextPath"), message);
        assertTrue(message.contains("JAXBContext"), message);
        assertTrue(message.contains("SOAP envelope package"), message);
        assertFalse(message.contains("contextPathIsClassName"), message);
    }

    @Test
    void doesNotWarnWhenConfigured() throws Exception {
        String path = GetCustomersByName.class.getPackageName();
        assertEquals(List.of(), startupWarnings(new SoapDataFormat(path)));

        var soap = new SoapDataFormat();
        soap.setContext(JAXBContext.newInstance(path + ":org.xmlsoap.schemas.soap.envelope"));
        assertEquals(List.of(), startupWarnings(soap));
    }

    private static List<String> startupWarnings(SoapDataFormat soap) throws Exception {
        Logger logger = (Logger) LogManager.getLogger(SoapDataFormat.class);
        List<String> warnings = new ArrayList<>();
        long threadId = Thread.currentThread().threadId();
        var appender = new AbstractAppender("soap-warnings-" + threadId, null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getThreadId() == threadId && event.getLevel() == Level.WARN) {
                    warnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        await().atMost(30, TimeUnit.SECONDS).until(logger.getContext()::isStarted);
        appender.start();
        logger.addAppender(appender);
        try (var camel = new DefaultCamelContext(); soap) {
            soap.setCamelContext(camel);
            soap.start();
            return warnings;
        } finally {
            logger.removeAppender(appender);
            appender.stop();
        }
    }
}
