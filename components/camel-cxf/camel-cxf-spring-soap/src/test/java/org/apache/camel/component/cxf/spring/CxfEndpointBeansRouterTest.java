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
package org.apache.camel.component.cxf.spring;

import java.util.ArrayList;
import java.util.List;

import javax.xml.namespace.QName;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.component.cxf.common.message.CxfConstants;
import org.apache.camel.component.cxf.jaxws.CxfEndpoint;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.util.URISupport;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.transport.http.HTTPException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CxfEndpointBeansRouterTest extends AbstractSpringBeanTestSupport {

    private static AvailablePortFinder.Port PORT1;
    private static AvailablePortFinder.Port PORT2;

    @BeforeAll
    static void allocateCxfEndpointBeansRouterTestPorts() {
        PORT1 = AvailablePortFinder.find();
        System.setProperty("CxfEndpointBeansRouter.port1", PORT1.toString());
        PORT2 = AvailablePortFinder.find();
        System.setProperty("CxfEndpointBeansRouter.port2", PORT2.toString());
    }

    @AfterAll
    static void releaseCxfEndpointBeansRouterTestPorts() {
        System.clearProperty("CxfEndpointBeansRouter.port1");
        if (PORT1 != null) {
            PORT1.release();
        }
        System.clearProperty("CxfEndpointBeansRouter.port2");
        if (PORT2 != null) {
            PORT2.release();
        }
    }

    @Override
    protected String[] getApplicationContextFiles() {
        return new String[] { "org/apache/camel/component/cxf/spring/CxfEndpointBeansRouter.xml" };
    }

    @Test
    public void testCxfEndpointBeanDefinitionParser() {
        CxfEndpoint routerEndpoint = ctx.getBean("routerEndpoint", CxfEndpoint.class);
        assertEquals(routerEndpoint.getAddress(),
                "http://localhost:" + PORT1.getPort() + "/CxfEndpointBeansRouterTest/router",
                "Got the wrong endpoint address");
        assertEquals("org.apache.camel.component.cxf.HelloService",
                routerEndpoint.getServiceClass().getName(), "Got the wrong endpont service class");
    }

    @Test
    public void testCreateCxfEndpointFromURI() throws Exception {
        CamelContext camelContext = ctx.getBean("camel", CamelContext.class);

        CxfEndpoint endpoint1
                = camelContext.getEndpoint("cxf:bean:routerEndpoint?address=http://localhost:9000/test1", CxfEndpoint.class);
        CxfEndpoint endpoint2
                = camelContext.getEndpoint("cxf:bean:routerEndpoint?address=http://localhost:8000/test2", CxfEndpoint.class);
        assertEquals("http://localhost:9000/test1", endpoint1.getAddress(), "Get a wrong endpoint address.");
        assertEquals("http://localhost:8000/test2", endpoint2.getAddress(), "Get a wrong endpoint address.");

        // the uri will always be normalized
        String uri1 = URISupport.normalizeUri("cxf://bean:routerEndpoint?address=http://localhost:9000/test1");
        String uri2 = URISupport.normalizeUri("cxf://bean:routerEndpoint?address=http://localhost:8000/test2");
        assertEquals(uri1, endpoint1.getEndpointKey(), "Get a wrong endpoint key.");
        assertEquals(uri2, endpoint2.getEndpointKey(), "Get a wrong endpoint key.");
    }

    // CAMEL-28155: a hang fails only this test instead of the whole fork (camel.surefire.forkTimeout),
    // and junit-platform.properties prints a thread dump to show where it hangs
    @Test
    @Timeout(value = 30, threadMode = ThreadMode.SEPARATE_THREAD)
    public void testCxfBusConfiguration() throws Exception {
        // get the camelContext from application context
        CamelContext camelContext = ctx.getBean("camel", CamelContext.class);
        ProducerTemplate template = camelContext.createProducerTemplate();

        // CAMEL-28155: synchronous=true, as nothing listens on the address of serviceEndpoint and with the CXF async
        // client the callback sometimes never completes when the connection is refused (CXF-9272)
        Exchange reply = template.request("cxf:bean:serviceEndpoint?synchronous=true", new Processor() {
            public void process(final Exchange exchange) {
                final List<String> params = new ArrayList<>();
                params.add("hello");
                exchange.getIn().setBody(params);
                exchange.getIn().setHeader(CxfConstants.OPERATION_NAME, "echo");
            }
        });

        Exception ex = reply.getException();
        assertTrue(ex instanceof Fault
                || ex instanceof HTTPException, "Should get the fault here");
    }

    @Test
    public void testCxfBeanWithCamelPropertiesHolder() throws Exception {
        // get the camelContext from application context
        CamelContext camelContext = ctx.getBean("camel", CamelContext.class);
        CxfEndpoint testEndpoint = camelContext.getEndpoint("cxf:bean:testEndpoint", CxfEndpoint.class);
        QName endpointName = QName.valueOf("{http://org.apache.camel.component.cxf}myEndpoint");
        QName serviceName = QName.valueOf("{http://org.apache.camel.component.cxf}myService");

        assertEquals("http://localhost:9000/testEndpoint", testEndpoint.getAddress(), "Got a wrong address");
        assertEquals("http://schemas.xmlsoap.org/wsdl/soap12/", testEndpoint.getBindingId(), "Got a wrong bindingId");
        assertEquals("http://cxf.apache.org/transports/http", testEndpoint.getTransportId(), "Got a wrong transportId");
        assertEquals(endpointName, testEndpoint.getPortNameAsQName(), "Got a wrong endpointName");
        assertEquals("wsdl/test.wsdl", testEndpoint.getWsdlURL(), "Got a wrong WsdlURL");
        assertEquals(serviceName, testEndpoint.getServiceNameAsQName(), "Got a wrong serviceName");
    }

}
