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

import java.util.List;

import com.example.soapheaders.Comment;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dataformat.soap.name.TypeNameStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A route sets the SOAP headers to send in the UNMARSHALLED_HEADER_LIST header, and ignoreUnmarshalledHeaders turns
 * that off on marshal (the SOAP headers section of soap-dataformat.adoc).
 */
public class SoapMarshalSetHeadersTest extends CamelTestSupport {

    private static final String CONTEXT_PATH = "com.example.contact:com.example.soapheaders";

    @Test
    public void testMarshalHeadersSetByRoute() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.sendBody("direct:start", getClass().getResourceAsStream("SoapMarshalHeadersTest.xml"));

        MockEndpoint.assertIsSatisfied(context);
        String xml = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertTrue(xml.contains("Header"), "Expected a SOAP header: " + xml);
        assertTrue(xml.contains("set by the route"), "Expected the comment set by the route: " + xml);
        assertFalse(xml.contains("gotcha"), "Expected no header of the request: " + xml);
    }

    @Test
    public void testIgnoreUnmarshalledHeadersOnMarshal() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:ignore");
        mock.expectedMessageCount(1);

        template.sendBody("direct:ignore", getClass().getResourceAsStream("SoapMarshalHeadersTest.xml"));

        MockEndpoint.assertIsSatisfied(context);
        String xml = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertFalse(xml.contains("Header"), "Expected no SOAP header: " + xml);
        assertFalse(xml.contains("set by the route"), "Expected no comment: " + xml);
    }

    private static SoapDataFormat soap(boolean ignoreUnmarshalledHeaders) {
        SoapDataFormat soap = new SoapDataFormat(CONTEXT_PATH);
        soap.setElementNameStrategy(new TypeNameStrategy());
        soap.setIgnoreUnmarshalledHeaders(ignoreUnmarshalledHeaders);
        return soap;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                Comment comment = new Comment();
                comment.setValue("set by the route");

                // the request headers are not stored, the route sets its own
                from("direct:start")
                        .unmarshal(soap(true))
                        .process(e -> e.getIn().setHeader(SoapDataFormat.SOAP_UNMARSHALLED_HEADER_LIST, List.of(comment)))
                        .marshal(soap(false))
                        .to("mock:result");

                from("direct:ignore")
                        .unmarshal(soap(true))
                        .process(e -> e.getIn().setHeader(SoapDataFormat.SOAP_UNMARSHALLED_HEADER_LIST, List.of(comment)))
                        .marshal(soap(true))
                        .to("mock:ignore");
            }
        };
    }
}
