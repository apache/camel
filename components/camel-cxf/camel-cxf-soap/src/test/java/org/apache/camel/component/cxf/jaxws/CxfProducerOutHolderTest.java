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
package org.apache.camel.component.cxf.jaxws;

import java.util.ArrayList;
import java.util.List;

import jakarta.xml.ws.Holder;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.cxf.common.message.CxfConstants;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.cxf.BusFactory;
import org.apache.cxf.endpoint.Server;
import org.apache.cxf.jaxws.JaxWsServerFactoryBean;
import org.apache.cxf.message.MessageContentsList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CxfProducerOutHolderTest extends CamelTestSupport {

    private static AvailablePortFinder.Port port;
    private static String serverAddress;
    private static Server server;
    private static final CxfProducerOutHolderServiceImpl SERVICE = new CxfProducerOutHolderServiceImpl();

    @BeforeAll
    public static void startServer() {
        port = AvailablePortFinder.find();
        serverAddress = "http://localhost:" + port.getPort() + "/CxfProducerOutHolderTest/service";

        JaxWsServerFactoryBean factory = new JaxWsServerFactoryBean();
        factory.setAddress(serverAddress);
        factory.setServiceClass(CxfProducerOutHolderService.class);
        factory.setServiceBean(SERVICE);
        factory.setBus(BusFactory.getDefaultBus());
        server = factory.create();
    }

    @AfterAll
    public static void stopServer() {
        if (server != null) {
            server.stop();
            server.destroy();
        }
        if (port != null) {
            port.release();
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:invoke").to("cxf://" + serverAddress
                                         + "?serviceClass=" + CxfProducerOutHolderService.class.getName()
                                         + "&dataFormat=POJO");
                from("direct:invokeWrapped").to("cxf://" + serverAddress
                                                + "?serviceClass=" + CxfProducerOutHolderService.class.getName()
                                                + "&dataFormat=POJO&wrapped=true");
            }
        };
    }

    @Test
    public void testOutHolderIsRequiredBeforeInvokingService() {
        int invocationCount = SERVICE.getInvocationCount();
        List<Object> parameters = new ArrayList<>();
        parameters.add("input");

        Exchange exchange = invoke("echoWithOutHolder", parameters);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("Holder at argument position 2"));
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testPlainValueForOutParameterIsRejected() {
        int invocationCount = SERVICE.getInvocationCount();
        List<Object> parameters = new ArrayList<>();
        parameters.add("input");
        parameters.add("not a Holder");

        Exchange exchange = invoke("echoWithOutHolder", parameters);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("requires a jakarta.xml.ws.Holder"));
        assertTrue(exchange.getException().getMessage().contains("argument position 2"));
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testMissingHolderIsRejectedWhenOutParameterPrecedesInput() {
        int invocationCount = SERVICE.getInvocationCount();

        Exchange exchange = invoke("outBeforeInput", List.of("input"));

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("Holder at argument position 1"));
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testOutHolderIsPopulatedWhenOutParameterPrecedesInput() {
        int invocationCount = SERVICE.getInvocationCount();
        Holder<String> output = new Holder<>();
        List<Object> parameters = new ArrayList<>();
        parameters.add(output);
        parameters.add("input");

        Exchange exchange = invoke("outBeforeInput", parameters);

        assertNull(exchange.getException());
        assertEquals("out before input", output.value);
        assertEquals(invocationCount + 1, SERVICE.getInvocationCount());
    }

    @Test
    public void testOutHolderIsPopulatedWhenWrappedOutParameterIsFirst() {
        CxfProducerOutBeforeInputRequest request = new CxfProducerOutBeforeInputRequest();
        request.setInput("input");
        int invocationCount = SERVICE.getInvocationCount();

        Exchange exchange = invokeWrapped("outBeforeInput", request);

        assertNull(exchange.getException());
        assertEquals(invocationCount + 1, SERVICE.getInvocationCount());
        MessageContentsList result = exchange.getMessage().getBody(MessageContentsList.class);
        assertNotNull(result);
        assertTrue(result.contains("out before input"), result.toString());
    }

    @Test
    public void testMissingHolderIsRejectedWhenWrappedOutParameterFollowsMultipleInputs() {
        CxfProducerOutHolderTwoInputRequest request = new CxfProducerOutHolderTwoInputRequest();
        request.setFirst("first");
        request.setSecond("second");
        int invocationCount = SERVICE.getInvocationCount();
        List<Object> parameters = new ArrayList<>();
        parameters.add(request);
        parameters.add(new Holder<>());

        Exchange exchange = invokeWrapped("echoTwoInputsWithOutHolder", parameters);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("Holder at argument position 3"));
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testOutHolderIsPopulatedWhenWrappedOutParameterFollowsMultipleInputs() {
        CxfProducerOutHolderTwoInputRequest request = new CxfProducerOutHolderTwoInputRequest();
        request.setFirst("first");
        request.setSecond("second");
        int invocationCount = SERVICE.getInvocationCount();
        Holder<String> interveningPlaceholder = new Holder<>();
        Holder<String> output = new Holder<>();
        List<Object> parameters = new ArrayList<>();
        parameters.add(request);
        parameters.add(interveningPlaceholder);
        parameters.add(output);

        Exchange exchange = invokeWrapped("echoTwoInputsWithOutHolder", parameters);

        assertNull(exchange.getException());
        assertEquals("out first second", output.value);
        assertEquals(invocationCount + 1, SERVICE.getInvocationCount());
    }

    @Test
    public void testInOutParametersAcceptPlainValues() {
        int invocationCount = SERVICE.getInvocationCount();
        List<Object> parameters = List.of("part", 2, "customer");

        Exchange exchange = invoke("echoWithInOutHolders", parameters);

        assertNull(exchange.getException());
        assertEquals(invocationCount + 1, SERVICE.getInvocationCount());
        MessageContentsList result = exchange.getMessage().getBody(MessageContentsList.class);
        assertNotNull(result);
        assertEquals("amount 2", result.get(0));
        assertEquals("updated part", result.get(1));
        assertEquals("updated customer", result.get(3));
    }

    @Test
    public void testInOutHoldersArePopulatedWhenUnwrapped() {
        int invocationCount = SERVICE.getInvocationCount();
        Holder<String> part = new Holder<>("part");
        Holder<String> customer = new Holder<>("customer");
        List<Object> parameters = new ArrayList<>();
        parameters.add(part);
        parameters.add(2);
        parameters.add(customer);

        Exchange exchange = invoke("echoWithInOutHolders", parameters);

        assertNull(exchange.getException());
        assertEquals(invocationCount + 1, SERVICE.getInvocationCount());
        assertEquals("updated part", part.value);
        assertEquals("updated customer", customer.value);
    }

    @Test
    public void testMissingInOutArgumentIsRejectedWhenWrapped() {
        int invocationCount = SERVICE.getInvocationCount();

        // Validation must reject the missing later INOUT argument before CXF marshals the request.
        CxfProducerInOutHoldersRequest request = new CxfProducerInOutHoldersRequest();
        request.setPart("part");
        request.setAmount(2);
        request.setCustomer("customer");
        Exchange exchange = invokeWrapped("echoWithInOutHolders", request);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("Holder at argument position 3"),
                exchange.getException().getMessage());
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testInOutHoldersArePopulatedWhenWrapped() {
        int invocationCount = SERVICE.getInvocationCount();
        CxfProducerInOutHoldersRequest request = new CxfProducerInOutHoldersRequest();
        request.setPart("part");
        request.setAmount(2);
        request.setCustomer("customer");

        Holder<String> customer = new Holder<>();
        List<Object> parameters = new ArrayList<>();
        parameters.add(request);
        parameters.add(new Holder<>());
        parameters.add(customer);

        Exchange exchange = invokeWrapped("echoWithInOutHolders", parameters);

        assertNull(exchange.getException());
        assertEquals(invocationCount + 1, SERVICE.getInvocationCount());
        assertEquals("updated customer", customer.value);

        MessageContentsList result = exchange.getMessage().getBody(MessageContentsList.class);
        assertNotNull(result);
        assertTrue(result.contains("updated part"), result.toString());
    }

    @Test
    public void testMissingInOutSoapHeaderHolderIsRejectedWhenWrapped() {
        int invocationCount = SERVICE.getInvocationCount();
        CxfProducerInOutSoapHeaderRequest request = new CxfProducerInOutSoapHeaderRequest();
        request.setAmount(2);

        Exchange exchange = invokeWrapped("echoWithInOutSoapHeader", request);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("wrong parameter size to invoke the out service"),
                exchange.getException().getMessage());
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testInOutSoapHeaderHolderIsPopulatedWhenWrapped() {
        int invocationCount = SERVICE.getInvocationCount();
        CxfProducerInOutSoapHeaderRequest request = new CxfProducerInOutSoapHeaderRequest();
        request.setAmount(2);

        Holder<String> envelopeHeader = new Holder<>("input header");
        List<Object> parameters = new ArrayList<>();
        parameters.add(request);
        parameters.add(envelopeHeader);

        Exchange exchange = invokeWrapped("echoWithInOutSoapHeader", parameters);

        assertNull(exchange.getException());
        assertEquals(invocationCount + 1, SERVICE.getInvocationCount());
        assertEquals("updated input header", envelopeHeader.value);
    }

    @Test
    public void testOutOnlyHolderIsRequiredForNullBody() {
        int invocationCount = SERVICE.getInvocationCount();

        Exchange exchange = invoke("outOnly", null);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("Holder at argument position 1"));
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testInOutArgumentIsRequiredForNullBody() {
        int invocationCount = SERVICE.getInvocationCount();

        Exchange exchange = invoke("echoWithInOutHolders", null);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("requires an argument at position 1"),
                exchange.getException().getMessage());
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testOutHolderIsPopulated() {
        Holder<String> output = new Holder<>();
        List<Object> parameters = new ArrayList<>();
        parameters.add("input");
        parameters.add(output);

        Exchange exchange = invoke("echoWithOutHolder", parameters);

        assertNull(exchange.getException());
        assertEquals("out input", output.value);
        MessageContentsList result = exchange.getMessage().getBody(MessageContentsList.class);
        assertNotNull(result);
        assertEquals("echo input", result.get(0));
    }

    @Test
    public void testOutHolderIsRequiredBeforeInvokingServiceWhenWrapped() {
        CxfProducerOutHolderRequest request = new CxfProducerOutHolderRequest();
        request.setText("input");
        int invocationCount = SERVICE.getInvocationCount();

        Exchange exchange = invokeWrapped("echoWithOutHolder", request);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("Holder at argument position 2"));
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testOutHolderIsPopulatedWhenWrapped() {
        CxfProducerOutHolderRequest request = new CxfProducerOutHolderRequest();
        request.setText("input");
        int invocationCount = SERVICE.getInvocationCount();
        Holder<String> output = new Holder<>();
        List<Object> parameters = new ArrayList<>();
        parameters.add(request);
        parameters.add(output);

        Exchange exchange = invokeWrapped("echoWithOutHolder", parameters);

        assertNull(exchange.getException());
        assertEquals(invocationCount + 1, SERVICE.getInvocationCount());
        assertEquals("out input", output.value);
    }

    @Test
    public void testOutOnlyHolderIsPopulated() {
        Holder<String> output = new Holder<>();
        List<Object> parameters = new ArrayList<>();
        parameters.add(output);

        Exchange exchange = invoke("outOnly", parameters);

        assertNull(exchange.getException());
        assertEquals("out only", output.value);
    }

    private Exchange invoke(String operationName, Object body) {
        Exchange exchange = new DefaultExchange(context, ExchangePattern.InOut);
        exchange.getIn().setBody(body);
        exchange.getIn().setHeader(CxfConstants.OPERATION_NAME, operationName);
        return template.send("direct:invoke", exchange);
    }

    private Exchange invokeWrapped(String operationName, Object body) {
        Exchange exchange = new DefaultExchange(context, ExchangePattern.InOut);
        exchange.getIn().setBody(body);
        exchange.getIn().setHeader(CxfConstants.OPERATION_NAME, operationName);
        return template.send("direct:invokeWrapped", exchange);
    }
}
