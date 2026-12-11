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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.support.DefaultMessage;
import org.apache.camel.support.ExchangeHelper;
import org.apache.cxf.jaxrs.client.WebClient;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.Test;

import static org.apache.cxf.message.Message.ENCODING;
import static org.apache.cxf.message.Message.HTTP_REQUEST_METHOD;
import static org.apache.cxf.message.Message.PATH_INFO;
import static org.apache.cxf.message.Message.QUERY_STRING;
import static org.apache.cxf.message.Message.REQUEST_URI;
import static org.apache.cxf.message.Message.RESPONSE_CODE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class DefaultCxfRsBindingTest {

    private DefaultCamelContext context = new DefaultCamelContext();

    @Test
    public void testSetCharsetWithContentType() {
        DefaultCxfRsBinding cxfRsBinding = new DefaultCxfRsBinding();
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(Exchange.CONTENT_TYPE, "text/xml;charset=ISO-8859-1");
        cxfRsBinding.setCharsetWithContentType(exchange);

        String charset = ExchangeHelper.getCharsetName(exchange);
        assertEquals("ISO-8859-1", charset, "Get a wrong charset");

        exchange.getIn().setHeader(Exchange.CONTENT_TYPE, "text/xml");
        cxfRsBinding.setCharsetWithContentType(exchange);
        charset = ExchangeHelper.getCharsetName(exchange);
        assertEquals("UTF-8", charset, "Get a worng charset name");
    }

    @Test
    public void testContentLanguagePerRequest() throws Exception {
        DefaultCxfRsBinding binding = new DefaultCxfRsBinding();
        Exchange exchange = new DefaultExchange(context);
        Message camelMessage = exchange.getIn();
        camelMessage.setBody("test");

        WebClient frClient = WebClient.create("http://localhost");
        frClient.header(HttpHeaders.CONTENT_LANGUAGE, "fr");
        Entity<Object> frEntity = binding.bindCamelMessageToRequestEntity("body", camelMessage, exchange, frClient);
        assertEquals(Locale.FRENCH, frEntity.getVariant().getLanguage());

        WebClient deClient = WebClient.create("http://localhost");
        deClient.header(HttpHeaders.CONTENT_LANGUAGE, "de");
        Entity<Object> deEntity = binding.bindCamelMessageToRequestEntity("body", camelMessage, exchange, deClient);
        assertEquals(Locale.GERMAN, deEntity.getVariant().getLanguage());
    }

    @Test
    public void testContentLanguageDefaultsToUS() throws Exception {
        DefaultCxfRsBinding binding = new DefaultCxfRsBinding();
        Exchange exchange = new DefaultExchange(context);
        Message camelMessage = exchange.getIn();

        Entity<Object> entity = binding.bindCamelMessageToRequestEntity("body", camelMessage, exchange, null);
        assertEquals(Locale.US, entity.getVariant().getLanguage());
    }

    @Test
    public void testCopyProtocolHeader() {
        DefaultCxfRsBinding cxfRsBinding = new DefaultCxfRsBinding();
        cxfRsBinding.setHeaderFilterStrategy(new DefaultHeaderFilterStrategy());
        Exchange exchange = new DefaultExchange(context);
        Message camelMessage = new DefaultMessage(context);
        org.apache.cxf.message.Message cxfMessage = new MessageImpl();
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("emptyList", Collections.<String> emptyList());
        headers.put("zeroSizeList", new ArrayList<String>(0));
        cxfMessage.put(org.apache.cxf.message.Message.PROTOCOL_HEADERS, headers);
        cxfRsBinding.copyProtocolHeader(cxfMessage, camelMessage, exchange);
        assertNull(camelMessage.getHeader("emptyList"), "We should get nothing here");
        assertNull(camelMessage.getHeader("zeroSizeList"), "We should get nothing here");
    }

    @Test
    public void testResponseHeadersNamedAfterCxfPropertiesSetNoCamelHeaders() throws Exception {
        DefaultCxfRsBinding binding = new DefaultCxfRsBinding();
        binding.setHeaderFilterStrategy(new CxfRsHeaderFilterStrategy());
        Response response = Response.ok()
                .header(REQUEST_URI, "http://localhost/other")
                .header(HTTP_REQUEST_METHOD, "DELETE")
                .header(PATH_INFO, "/other")
                .header(QUERY_STRING, "other=true")
                .header(ENCODING, "ISO-8859-1")
                .header(RESPONSE_CODE, "500")
                .build();

        Map<String, Object> headers = binding.bindResponseHeadersToCamelHeaders(response, new DefaultExchange(context));

        assertNull(headers.get(Exchange.HTTP_URI));
        assertNull(headers.get(Exchange.HTTP_METHOD));
        assertNull(headers.get(Exchange.HTTP_PATH));
        assertNull(headers.get(Exchange.HTTP_QUERY));
        assertNull(headers.get(Exchange.HTTP_CHARACTER_ENCODING));
        assertNull(headers.get(Exchange.HTTP_RESPONSE_CODE));
        // the headers named after the request properties keep their names
        assertEquals("http://localhost/other", headers.get(REQUEST_URI));
        assertEquals("DELETE", headers.get(HTTP_REQUEST_METHOD));
        assertEquals("/other", headers.get(PATH_INFO));
        assertEquals("other=true", headers.get(QUERY_STRING));
    }

    @Test
    public void testResponseContentTypeAndOtherHeadersAreMapped() throws Exception {
        DefaultCxfRsBinding binding = new DefaultCxfRsBinding();
        binding.setHeaderFilterStrategy(new CxfRsHeaderFilterStrategy());
        Response response = Response.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/plain")
                .header("CustomerCount", "2")
                .build();

        Map<String, Object> headers = binding.bindResponseHeadersToCamelHeaders(response, new DefaultExchange(context));

        assertEquals("text/plain", headers.get(Exchange.CONTENT_TYPE));
        assertEquals("2", headers.get("CustomerCount"));
    }

}
