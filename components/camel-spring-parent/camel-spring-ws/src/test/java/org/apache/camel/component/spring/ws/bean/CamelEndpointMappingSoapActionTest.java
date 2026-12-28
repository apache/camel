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
package org.apache.camel.component.spring.ws.bean;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.component.spring.ws.type.EndpointMappingKey;
import org.apache.camel.component.spring.ws.type.EndpointMappingType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ws.context.MessageContext;
import org.springframework.ws.server.endpoint.adapter.MessageEndpointAdapter;
import org.springframework.ws.soap.SoapMessage;
import org.springframework.ws.soap.saaj.SaajSoapMessageFactory;
import org.springframework.ws.soap.server.SoapMessageDispatcher;
import org.springframework.ws.transport.http.WebServiceMessageReceiverHandlerAdapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The lookup of a <tt>soapaction</tt> consumer for the SOAPAction header as an HTTP client sends it. The requests go
 * through the HTTP receiver and the SAAJ message of Spring WS, as in the MessageDispatcherServlet.
 */
public class CamelEndpointMappingSoapActionTest {

    private static final String ACTION = "http://www.stockquotes.edu/GetQuote";
    private static final String REQUEST = "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                                          + "<soapenv:Body><GetQuote xmlns=\"http://www.stockquotes.edu/\"/></soapenv:Body>"
                                          + "</soapenv:Envelope>";

    private final AtomicInteger received = new AtomicInteger();
    private final AtomicReference<String> soapAction = new AtomicReference<>();
    private final WebServiceMessageReceiverHandlerAdapter receiver = new WebServiceMessageReceiverHandlerAdapter();
    private final SoapMessageDispatcher dispatcher = new SoapMessageDispatcher();
    private final CamelEndpointMapping mapping = new CamelEndpointMapping() {
        @Override
        protected Object getEndpointInternal(MessageContext messageContext) throws Exception {
            soapAction.set(((SoapMessage) messageContext.getRequest()).getSoapAction());
            return super.getEndpointInternal(messageContext);
        }
    };

    @BeforeEach
    public void setUp() throws Exception {
        mapping.afterPropertiesSet();
        mapping.addConsumer(new EndpointMappingKey(EndpointMappingType.SOAP_ACTION, ACTION, null),
                messageContext -> received.incrementAndGet());

        dispatcher.setEndpointMappings(List.of(mapping));
        dispatcher.setEndpointAdapters(List.of(new MessageEndpointAdapter()));

        SaajSoapMessageFactory messageFactory = new SaajSoapMessageFactory();
        messageFactory.afterPropertiesSet();
        receiver.setMessageFactory(messageFactory);
        receiver.afterPropertiesSet();
    }

    @Test
    public void singleQuoteIsNotFound() throws Exception {
        assertEquals(404, send("\""), "There is no endpoint for this SOAP action");

        assertEquals("\"", soapAction.get(), "Spring WS gives the header of the request as it is");
        assertEquals(0, received.get());
    }

    @Test
    public void singleQuoteIsFoundByAnotherMappingType() throws Exception {
        AtomicInteger receivedByRootQName = new AtomicInteger();
        mapping.addConsumer(
                new EndpointMappingKey(EndpointMappingType.ROOT_QNAME, "{http://www.stockquotes.edu/}GetQuote", null),
                messageContext -> receivedByRootQName.incrementAndGet());

        assertEquals(202, send("\""));

        assertEquals(1, receivedByRootQName.get());
        assertEquals(0, received.get());
    }

    @ParameterizedTest
    @ValueSource(strings = { "\"" + ACTION + "\"", ACTION })
    public void actionIsFoundWithAndWithoutQuotes(String header) throws Exception {
        assertEquals(202, send(header));

        assertEquals(header, soapAction.get());
        assertEquals(1, received.get());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "\"\"", "\"\"\"", "\"" + ACTION, ACTION + "\"", "http://www.stockquotes.edu/Other" })
    public void otherActionIsNotFound(String header) throws Exception {
        assertEquals(404, send(header));

        assertEquals(0, received.get());
    }

    @Test
    public void missingActionIsNotFound() throws Exception {
        assertEquals(404, send(null));

        assertEquals("\"\"", soapAction.get(), "Spring WS gives the empty action when there is no header");
        assertEquals(0, received.get());
    }

    private int send(String soapActionHeader) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/services");
        request.setContentType("text/xml; charset=utf-8");
        request.setContent(REQUEST.getBytes(StandardCharsets.UTF_8));
        if (soapActionHeader != null) {
            request.addHeader("SOAPAction", soapActionHeader);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertNull(receiver.handle(request, response, dispatcher));
        return response.getStatus();
    }
}
