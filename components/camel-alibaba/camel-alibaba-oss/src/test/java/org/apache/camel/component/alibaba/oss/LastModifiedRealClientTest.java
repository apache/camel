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
package org.apache.camel.component.alibaba.oss;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The time of the last change of an object, with the SDK client that the component creates, not a mock. The client
 * sends its requests to a local server on 127.0.0.1, which each test starts and stops. The test uses a made-up region
 * and AccessKey pair.
 */
class LastModifiedRealClientTest extends CamelTestSupport {

    private static final String BUCKET = "test-bucket";
    private static final String OTHER_BUCKET = "other-bucket";
    private static final byte[] CONTENT = "a,b".getBytes(StandardCharsets.UTF_8);
    // the time of the last change of the object of most tests
    private static final Instant TIME = Instant.parse("2026-12-15T10:00:00Z");

    private FakeOssServer server;

    @Override
    protected void setupResources() throws Exception {
        super.setupResources();
        server = new FakeOssServer();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (server != null) {
            server.close();
        }
        super.cleanupResources();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:getObject").to(server.uri(BUCKET) + "&operation=getObject");
                from("direct:headObject").to(server.uri(BUCKET) + "&operation=headObject");
                from("direct:listObjects").to(server.uri(BUCKET) + "&operation=listObjects");
                // the copy goes to the bucket of the endpoint, as the exchange has no header CamelAlibabaOssBucketName
                from("direct:copyObject").to(server.uri(OTHER_BUCKET) + "&operation=copyObject");
                from("direct:formatTheDay").to(server.uri(BUCKET) + "&operation=getObject")
                        .setBody(simple("${date:header.CamelAlibabaOssLastModified:yyyy-MM-dd}"));
                from("direct:chooseByAge").to(server.uri(BUCKET) + "&operation=getObject")
                        .choice()
                        .when(simple("${header.CamelAlibabaOssLastModified} > ${date:now-24h}")).setBody(constant("newer"))
                        .otherwise().setBody(constant("older"))
                        .end();
            }
        };
    }

    @Test
    void getObjectSetsTheHeaderToTheDateOfTheTimeOfTheObject() {
        server.putObject(BUCKET, "a.txt", CONTENT, TIME);

        Message message = send("getObject", Map.of(OSSHeaders.OBJECT_NAME, "a.txt"));

        assertThat(message.getHeader(OSSHeaders.LAST_MODIFIED)).isEqualTo(Date.from(TIME));
    }

    @Test
    void consumerSetsTheHeaderToTheDateOfTheTimeOfTheObject() throws Exception {
        server.putObject(BUCKET, "a.txt", CONTENT, TIME);
        MockEndpoint mock = getMockEndpoint("mock:consumed");
        mock.expectedMessageCount(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // one poll of the objects of the bucket
                from(server.uri(BUCKET) + "&initialDelay=0&delay=10&repeatCount=1").to("mock:consumed");
            }
        });

        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertThat(mock.getExchanges().get(0).getIn().getHeader(OSSHeaders.LAST_MODIFIED)).isEqualTo(Date.from(TIME));
    }

    @Test
    void headObjectHasTheDateOfTheTimeOfTheObject() {
        server.putObject(BUCKET, "a.txt", CONTENT, TIME);

        Message message = send("headObject", Map.of(OSSHeaders.OBJECT_NAME, "a.txt"));

        @SuppressWarnings("unchecked")
        Map<String, Object> head = message.getBody(Map.class);
        assertThat(head).containsEntry("lastModified", Date.from(TIME));
    }

    @Test
    void copyObjectHasTheDateOfTheTimeOfTheCopy() {
        server.putObject(BUCKET, "a.txt", CONTENT, TIME);

        Message message = send("copyObject", Map.of(
                OSSHeaders.SOURCE_BUCKET_NAME, BUCKET,
                OSSHeaders.SOURCE_OBJECT_NAME, "a.txt",
                OSSHeaders.OBJECT_NAME, "copy.txt"));

        @SuppressWarnings("unchecked")
        Map<String, Object> copy = message.getBody(Map.class);
        assertThat(copy).containsEntry("lastModified", Date.from(server.lastModified(OTHER_BUCKET, "copy.txt")));
    }

    @Test
    void listObjectsHasTheDateOfTheTimeOfEachObject() {
        Instant later = Instant.parse("2026-12-16T11:30:00.456Z");
        server.putObject(BUCKET, "a.txt", CONTENT, TIME);
        server.putObject(BUCKET, "b.txt", CONTENT, later);

        Message message = send("listObjects", Map.of());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> objects = message.getBody(List.class);
        assertThat(objects).extracting(object -> object.get("objectKey"), object -> object.get("lastModified"))
                .containsExactly(tuple("a.txt", Date.from(TIME)), tuple("b.txt", Date.from(later)));
    }

    @Test
    void dateFunctionOfSimpleFormatsTheHeader() {
        server.putObject(BUCKET, "a.txt", CONTENT, TIME);

        Message message = send("formatTheDay", Map.of(OSSHeaders.OBJECT_NAME, "a.txt"));

        // the day of the time in the default time zone of the JVM, as the date function formats it
        assertThat(message.getBody()).isEqualTo(new SimpleDateFormat("yyyy-MM-dd").format(Date.from(TIME)));
    }

    @Test
    void comparisonWithADateOfSimpleTellsAnOldObjectFromANewOne() {
        // a Wednesday: before the change, Simple compared texts, as "Wed, 16 Dec 2020 ..." with "Sat Dec 19 ... 2026".
        // "Wed," is greater than the first four characters of each date text, so the old object counted as newer
        server.putObject(BUCKET, "old.txt", CONTENT, Instant.parse("2020-12-16T10:00:00Z"));
        server.putObject(BUCKET, "new.txt", CONTENT);

        assertThat(send("chooseByAge", Map.of(OSSHeaders.OBJECT_NAME, "old.txt")).getBody()).isEqualTo("older");
        assertThat(send("chooseByAge", Map.of(OSSHeaders.OBJECT_NAME, "new.txt")).getBody()).isEqualTo("newer");
    }

    /**
     * Sends the headers to the route. Asserts that the exchange did not fail, and returns its message.
     */
    private Message send(String route, Map<String, Object> headers) {
        Exchange exchange = template.send("direct:" + route, e -> e.getIn().getHeaders().putAll(headers));
        assertThat(exchange.getException()).as("the exception of the exchange").isNull();
        return exchange.getMessage();
    }
}
