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
package org.apache.camel.component.xj;

import java.io.StringWriter;

import javax.xml.transform.Result;
import javax.xml.transform.stream.StreamResult;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.xslt.ResultHandler;
import org.apache.camel.component.xslt.ResultHandlerFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The resultHandlerFactory option is used instead of the output option, in both transform directions.
 */
public class XJResultHandlerFactoryTest extends CamelTestSupport {

    @BindToRegistry("customResultHandlerFactory")
    private final ResultHandlerFactory customFactory = exchange -> new ResultHandler() {
        private final StringWriter writer = new StringWriter();

        @Override
        public Result getResult() {
            return new StreamResult(writer);
        }

        @Override
        public void setBody(Message in) {
            in.setBody("custom:" + writer);
        }
    };

    @Test
    public void testXml2Json() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:xml2json");
        mock.expectedMessageCount(1);

        template.sendBody("direct:xml2json", "<hello>world!</hello>");

        MockEndpoint.assertIsSatisfied(context);
        String body = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        // the custom handler gets the XML that the stylesheet writes, instead of the JSON of the default handler
        assertThat(body).startsWith("custom:").contains("world!").doesNotContain("{\"hello\"");
    }

    @Test
    public void testJson2Xml() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:json2xml");
        mock.expectedMessageCount(1);

        template.sendBody("direct:json2xml", "{\"hello\": \"world!\"}");

        MockEndpoint.assertIsSatisfied(context);
        String body = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertThat(body).startsWith("custom:").contains("<hello>world!</hello>");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:xml2json")
                        .to("xj:helloxml2json.xsl?transformDirection=XML2JSON"
                            + "&resultHandlerFactory=#customResultHandlerFactory")
                        .to("mock:xml2json");

                from("direct:json2xml")
                        .to("xj:hellojson2xml.xsl?transformDirection=JSON2XML"
                            + "&resultHandlerFactory=#customResultHandlerFactory")
                        .to("mock:json2xml");
            }
        };
    }
}
