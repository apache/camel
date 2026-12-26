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
package org.apache.camel.converter.jaxb;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.annotation.XmlRootElement;

import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;

import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.TypeConversionException;
import org.apache.camel.TypeConverter;
import org.apache.camel.converter.jaxb.message.Message;
import org.apache.camel.example.PurchaseOrder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.TypeConverterRegistry;
import org.apache.camel.support.DefaultExchange;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

/**
 * A wrong configuration, or a body that JAXB cannot marshal, fails with a message that says what to change.
 */
class JaxbDataFormatErrorMessageTest {

    private DefaultCamelContext camelContext;
    private WarnAppender appender;

    @BeforeEach
    void setUp() {
        camelContext = new DefaultCamelContext();
        // the test classes run in parallel: while another one is still starting log4j, the logger has a configuration that
        // log4j replaces later, and an appender attached to it is lost
        await().atMost(30, TimeUnit.SECONDS).until(logger().getContext()::isStarted);
        appender = new WarnAppender();
        appender.start();
        logger().addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger().removeAppender(appender);
        appender.stop();
        camelContext.stop();
    }

    @Test
    void packageWithoutObjectFactoryOrIndex() {
        JaxbDataFormat jaxb = new JaxbDataFormat("org.apache.camel.converter.jaxb");

        JAXBException e = assertThrows(JAXBException.class, () -> start(jaxb));

        assertContains(e.getMessage(), "contextPath: org.apache.camel.converter.jaxb.", "ObjectFactory", "jaxb.index",
                "contextPathIsClassName=true");
        assertInstanceOf(JAXBException.class, e.getCause());
        assertContains(e.getMessage(), "Reason: " + e.getCause());
    }

    @Test
    void classThatJaxbRejects() {
        JaxbDataFormat jaxb = new JaxbDataFormat(NoDefaultConstructor.class.getName());
        jaxb.setContextPathIsClassName(true);

        JAXBException e = assertThrows(JAXBException.class, () -> start(jaxb));

        assertContains(e.getMessage(), "the class: " + NoDefaultConstructor.class.getName());
        // the advice for a package does not help here
        assertFalse(e.getMessage().contains("jaxb.index"), e.getMessage());
        assertContains(e.getMessage(), "no-arg default constructor");
        assertInstanceOf(JAXBException.class, e.getCause());
    }

    @Test
    void marshalClassThatIsNotAnElement() throws Exception {
        JaxbDataFormat jaxb = start(new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class)));

        IOException e = assertThrows(IOException.class, () -> marshal(jaxb, new Plain()));

        NoTypeConversionAvailableException cause = assertInstanceOf(NoTypeConversionAvailableException.class, e.getCause());
        assertContains(cause.getMessage(), Plain.class.getName(), "@XmlRootElement", "ObjectFactory", "partClass",
                "partNamespace");
        assertEquals(Plain.class, cause.getFromType());
        assertInstanceOf(NoTypeConversionAvailableException.class, cause.getCause());
    }

    @Test
    void marshalClassThatIsNotAnElementWhenItMustBe() throws Exception {
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class));
        jaxb.setMustBeJAXBElement(true);
        start(jaxb);

        IOException e = assertThrows(IOException.class, () -> marshal(jaxb, new Plain()));

        InvalidPayloadException cause = assertInstanceOf(InvalidPayloadException.class, e.getCause());
        assertContains(cause.getMessage(), Plain.class.getName(), "@XmlRootElement", "partClass");
    }

    @Test
    void marshalClassThatTheContextDoesNotKnow() throws Exception {
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class));
        jaxb.setMustBeJAXBElement(true);
        start(jaxb);

        IOException e = assertThrows(IOException.class, () -> marshal(jaxb, new Unknown()));

        // the class has the annotation, so the advice is not to add it
        assertContains(e.getCause().getMessage(), Unknown.class.getName(), "the JAXBContext does not know it", "contextPath");
    }

    @Test
    void classThatDoesNotExist() {
        JaxbDataFormat jaxb = new JaxbDataFormat("com.acme.Missing");
        jaxb.setContextPathIsClassName(true);

        ClassNotFoundException e = assertThrows(ClassNotFoundException.class, () -> start(jaxb));

        assertContains(e.getMessage(), "com.acme.Missing", "contextPath", "contextPathIsClassName=true");
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void marshalFailureOfObjectFactoryIsReported(boolean mustBeElement) throws Exception {
        // Message has a method in its ObjectFactory, but this context does not know the class
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class));
        jaxb.setMustBeJAXBElement(mustBeElement);
        start(jaxb);

        IOException e = assertThrows(IOException.class, () -> marshal(jaxb, new Message()));

        Throwable cause = e.getCause();
        assertEquals(mustBeElement ? InvalidPayloadException.class : NoTypeConversionAvailableException.class,
                cause.getClass());
        assertInstanceOf(JAXBException.class, cause.getCause());
        assertContains(cause.getMessage(), Message.class.getName(), "marshalling failed: " + cause.getCause());
        // the method is there, so the advice is not to add it
        assertFalse(cause.getMessage().contains("It needs"), cause.getMessage());
        if (!mustBeElement) {
            // the attempt to write the body as is failed too, and that failure must not be lost
            assertEquals(1, cause.getSuppressed().length);
            assertInstanceOf(NoTypeConversionAvailableException.class, cause.getSuppressed()[0]);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void marshalNullBody(boolean mustBeElement) throws Exception {
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class));
        jaxb.setMustBeJAXBElement(mustBeElement);
        start(jaxb);

        IOException e = assertThrows(IOException.class, () -> marshal(jaxb, null));

        assertEquals(mustBeElement ? InvalidPayloadException.class : NoTypeConversionAvailableException.class,
                e.getCause().getClass());
        assertContains(e.getCause().getMessage(), "null");
    }

    @Test
    void marshalTextWhenItMustBeAnElement() throws Exception {
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class));
        jaxb.setMustBeJAXBElement(true);
        start(jaxb);

        IOException e = assertThrows(IOException.class, () -> marshal(jaxb, "<foo/>"));

        assertContains(e.getCause().getMessage(), "java.lang.String", "mustBeJAXBElement=false");
        // nobody can add a method for a String to an ObjectFactory
        assertFalse(e.getCause().getMessage().contains("ObjectFactory"), e.getCause().getMessage());
    }

    @Test
    void marshalRootElementWithoutContext() throws Exception {
        // the type converter marshals it, as the warning says
        JaxbDataFormat jaxb = start(new JaxbDataFormat());

        assertContains(marshal(jaxb, new Unknown()), "<unknown/>");
    }

    @Test
    void marshalFragmentWithFilterIsNotEmpty() throws Exception {
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(Unknown.class));
        jaxb.setFragment(true);
        jaxb.setFilterNonXmlChars(true);
        start(jaxb);

        assertContains(marshal(jaxb, new Unknown()), "<unknown");
    }

    @Test
    void unmarshalStreamWithUnsupportedEncoding() throws Exception {
        JaxbDataFormat jaxb = start(new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class)));
        byte[] xml = "<?xml version=\"1.0\" encoding=\"FOO\"?><purchaseOrder/>".getBytes(StandardCharsets.UTF_8);

        TypeConversionException e = assertThrows(TypeConversionException.class,
                () -> jaxb.unmarshal(new DefaultExchange(camelContext), new ByteArrayInputStream(xml)));

        assertContains(e.getMessage(), "FOO");
    }

    @Test
    void unmarshalWithFilterAndUnsupportedCharset() throws Exception {
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class));
        jaxb.setFilterNonXmlChars(true);
        start(jaxb);
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.setProperty(Exchange.CHARSET_NAME, "NOPE");

        UnsupportedCharsetException e = assertThrows(UnsupportedCharsetException.class,
                () -> jaxb.unmarshal(exchange,
                        new ByteArrayInputStream("<purchaseOrder/>".getBytes(StandardCharsets.UTF_8))));

        assertEquals("NOPE", e.getCharsetName());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void unmarshalWithoutStaxConverter(boolean filter) throws Exception {
        withoutStaxConverter();
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class));
        jaxb.setFilterNonXmlChars(filter);
        start(jaxb);

        NoTypeConversionAvailableException e = assertThrows(NoTypeConversionAvailableException.class,
                () -> jaxb.unmarshal(new DefaultExchange(camelContext),
                        new ByteArrayInputStream("<purchaseOrder/>".getBytes(StandardCharsets.UTF_8))));

        assertContains(e.getMessage(), XMLStreamReader.class.getName(), "camel-xml-jaxp", "TypeConverterLoader");
    }

    @Test
    void marshalWithoutStaxConverter() throws Exception {
        withoutStaxConverter();
        JaxbDataFormat jaxb = new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class));
        jaxb.setFilterNonXmlChars(true);
        start(jaxb);

        IOException e = assertThrows(IOException.class, () -> marshal(jaxb, new PurchaseOrder()));

        assertInstanceOf(NoTypeConversionAvailableException.class, e.getCause());
        assertContains(e.getCause().getMessage(), XMLStreamWriter.class.getName(), "camel-xml-jaxp", "TypeConverterLoader");
    }

    @Test
    void marshalWithObjectFactoryWithoutStaxConverter() throws Exception {
        withoutStaxConverter();
        JaxbDataFormat jaxb = new JaxbDataFormat(Message.class.getPackage().getName());
        jaxb.setFilterNonXmlChars(true);
        start(jaxb);

        IOException e = assertThrows(IOException.class, () -> marshal(jaxb, new Message()));

        // the class is fine, so the message must not say that it is not a JAXB element
        assertInstanceOf(NoTypeConversionAvailableException.class, e.getCause());
        assertContains(e.getCause().getMessage(), XMLStreamWriter.class.getName(), "camel-xml-jaxp");
    }

    @Test
    void warnsWithoutContextPathAndContext() throws Exception {
        start(new JaxbDataFormat());

        assertEquals(1, appender.messages.size());
        assertContains(appender.messages.get(0), "contextPath", "ObjectFactory", "jaxb.index", "contextPathIsClassName=true",
                "JAXBContext");
    }

    @Test
    void doesNotWarnWhenConfigured() throws Exception {
        start(new JaxbDataFormat(Message.class.getPackage().getName()));
        start(new JaxbDataFormat(JAXBContext.newInstance(PurchaseOrder.class)));

        assertEquals(List.of(), appender.messages);
    }

    @Test
    void doesNotWarnForRestVerbWithoutType() throws Exception {
        JaxbDataFormat in = new JaxbDataFormat();
        JaxbDataFormat out = new JaxbDataFormat();
        new JaxbRestBindingJaxbDataFormatFactory()
                .setupJaxb(camelContext, new RestConfiguration(), null, null, null, null, in, out);
        start(in);
        start(out);

        assertEquals(List.of(), appender.messages);
    }

    @Test
    void restVerbWithoutTypeKeepsTheContextOfASubclass() throws Exception {
        JAXBContext own = JAXBContext.newInstance(PurchaseOrder.class);
        JaxbDataFormat in = new JaxbDataFormat() {
            @Override
            protected JAXBContext createContext() {
                return own;
            }
        };
        new JaxbRestBindingJaxbDataFormatFactory()
                .setupJaxb(camelContext, new RestConfiguration(), null, null, null, null, in, new JaxbDataFormat());
        start(in);

        assertSame(own, in.getContext());
    }

    @Test
    void restContextPathFromDataFormatPropertiesIsUsed() throws Exception {
        RestConfiguration config = new RestConfiguration();
        config.setDataFormatProperties(Map.of("contextPath", Message.class.getPackage().getName()));
        JaxbDataFormat in = new JaxbDataFormat();
        JaxbDataFormat out = new JaxbDataFormat();
        new JaxbRestBindingJaxbDataFormatFactory()
                .setupJaxb(camelContext, config, null, null, null, null, in, out);
        start(in);

        // the empty context must not replace the configured one
        assertTrue(marshal(in, new Message()).contains("message"));
    }

    private JaxbDataFormat start(JaxbDataFormat jaxb) throws Exception {
        jaxb.setCamelContext(camelContext);
        jaxb.doStart();
        return jaxb;
    }

    private String marshal(JaxbDataFormat jaxb, Object body) throws IOException {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody(body);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        jaxb.marshal(exchange, body, out);
        return out.toString(StandardCharsets.UTF_8);
    }

    /**
     * As in a fat jar that did not merge the TypeConverterLoader files
     */
    private void withoutStaxConverter() {
        TypeConverter converter = spy(camelContext.getTypeConverter());
        doReturn(null).when(converter).convertTo(eq(XMLStreamReader.class), any(Exchange.class), any());
        doReturn(null).when(converter).tryConvertTo(eq(XMLStreamReader.class), any(Exchange.class), any());
        doReturn(null).when(converter).convertTo(eq(XMLStreamWriter.class), any(Exchange.class), any());
        camelContext.setTypeConverterRegistry((TypeConverterRegistry) converter);
    }

    private static void assertContains(String message, String... parts) {
        for (String part : parts) {
            assertTrue(message.contains(part), () -> "Expected '" + part + "' in: " + message);
        }
    }

    private static Logger logger() {
        return (Logger) LogManager.getLogger(JaxbDataFormat.class);
    }

    /**
     * Keeps the warnings of the thread that created it, as other test classes run at the same time.
     */
    private static final class WarnAppender extends AbstractAppender {

        private final long threadId = Thread.currentThread().threadId();
        private final List<String> messages = new CopyOnWriteArrayList<>();

        private WarnAppender() {
            super("warnings", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel() == Level.WARN && event.getThreadId() == threadId) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }
    }

    public static class Plain {
    }

    @XmlRootElement
    public static class Unknown {
    }

    @XmlRootElement
    public static class NoDefaultConstructor {
        public NoDefaultConstructor(String name) {
        }
    }
}
