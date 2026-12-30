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
        assertTrue(exchange.getException().getMessage().contains("argument position 2"));
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testNonHolderValueIsRejectedBeforeInvokingService() {
        int invocationCount = SERVICE.getInvocationCount();
        List<Object> parameters = new ArrayList<>();
        parameters.add("input");
        parameters.add("not a Holder");

        Exchange exchange = invoke("echoWithOutHolder", parameters);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("argument position 2"));
        assertEquals(invocationCount, SERVICE.getInvocationCount());
    }

    @Test
    public void testOutOnlyHolderIsRequiredForNullBody() {
        int invocationCount = SERVICE.getInvocationCount();

        Exchange exchange = invoke("outOnly", null);

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("argument position 1"));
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
}
