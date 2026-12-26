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
package org.apache.camel.component.gson;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * For a file endpoint with a charset, the type converter can return an {@code IOHelper.EncodingInputStream}. The
 * unmarshal reads this stream with the default charset of the JVM. It reads every other stream with the charset of the
 * exchange, or else with the default charset of Camel.
 */
class GsonUnmarshalCharsetTest extends CamelTestSupport {

    private static final String NAME = "J\u00f6rg M\u00fcller";

    private static final String JSON = "{\"name\":\"" + NAME + "\"}";

    @TempDir
    Path dir;

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:unmarshal").unmarshal(new GsonDataFormat(TestPojo.class));

                from("direct:property").setProperty(Exchange.CHARSET_NAME, constant("ISO-8859-1")).to("direct:unmarshal");

                from("direct:header").setHeader(Exchange.CHARSET_NAME, constant("ISO-8859-1")).to("direct:unmarshal");
            }
        };
    }

    @Test
    void aStreamIsReadWithTheCharsetPropertyOfTheExchange() {
        InputStream body = new ByteArrayInputStream(JSON.getBytes(StandardCharsets.ISO_8859_1));

        assertEquals(person(), template.requestBody("direct:property", body));
    }

    @Test
    void bytesAreReadWithTheCharsetHeader() {
        byte[] body = JSON.getBytes(StandardCharsets.ISO_8859_1);

        assertEquals(person(), template.requestBody("direct:header", body));
    }

    @Test
    void bytesAreReadAsUtf8WhenTheExchangeHasNoCharset() {
        byte[] body = JSON.getBytes(StandardCharsets.UTF_8);

        assertEquals(person(), template.requestBody("direct:unmarshal", body));
    }

    @Test
    void aFileOfAFileEndpointWithACharsetIsReadWithThatCharset() throws Exception {
        Files.writeString(dir.resolve("person.json"), JSON, StandardCharsets.ISO_8859_1);
        // the mock checks a body when it arrives, so it gets its expectation before the route starts
        MockEndpoint mock = getMockEndpoint("mock:file");
        mock.expectedBodiesReceived(person());

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                fromF("file:%s?charset=ISO-8859-1&noop=true&initialDelay=0&delay=10", dir)
                        .unmarshal(new GsonDataFormat(TestPojo.class)).to("mock:file");
            }
        });

        mock.assertIsSatisfied();
    }

    private static TestPojo person() {
        TestPojo pojo = new TestPojo();
        pojo.setName(NAME);
        return pojo;
    }
}
