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
package org.apache.camel.component.file;

import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Property placeholders in the options of a file endpoint, with toD, wireTap, enrich, poll and pollEnrich.
 */
class FileDynamicPropertyPlaceholderTest extends ContextTestSupport {

    @Override
    protected Properties useOverridePropertiesWithPropertiesComponent() {
        Properties properties = new Properties();
        properties.setProperty("myFileName", "hello.txt");
        properties.setProperty("myFolder", "old");
        return properties;
    }

    @Test
    void toD() throws Exception {
        template.sendBody("direct:toD", "Hello World");

        assertFileExists(testFile("hello.txt"), "Hello World");
    }

    @Test
    void toDWithFunction() throws Exception {
        template.sendBodyAndHeader("direct:toDWithFunction", "Hello World", "id", "7");

        assertFileExists(testFile("7/7-hello.txt"), "Hello World");
    }

    @Test
    void toDWithPlaceholderInHeader() throws Exception {
        template.sendBodyAndHeader("direct:toDWithFunction", "Hello World", "id", "{{myFileName}}");

        // only the placeholder of the route is resolved, and the value of the header is used as it is
        assertFileExists(testFile("{{myFileName}}/{{myFileName}}-hello.txt"), "Hello World");
    }

    @Test
    void toDMoveExisting() throws Exception {
        template.sendBody("direct:toDMoveExisting", "Bye World");
        template.sendBody("direct:toDMoveExisting", "Hello World");

        assertFileExists(testFile("old/hello.txt"), "Bye World");
        assertFileExists(testFile("hello.txt"), "Hello World");
    }

    @Test
    void wireTap() {
        template.sendBodyAndHeader("direct:wireTap", "Hello World", "id", "7");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertFileExists(testFile("7-hello.txt"), "Hello World"));
    }

    @Test
    void enrich() throws Exception {
        template.sendBody("direct:enrich", "Hello World");

        assertFileExists(testFile("hello.txt"), "Hello World");
    }

    @Test
    void poll() {
        createFiles("");

        assertEquals("Hello World", template.requestBody("direct:poll", "", String.class));
    }

    @Test
    void pollMove() throws Exception {
        createFiles("");

        template.sendBody("direct:pollMove", "");

        assertFileExists(testFile("old/hello.txt"), "Hello World");
    }

    @Test
    void pollEnrichWithPlaceholderInHeader() {
        createFiles("{{myFileName}}-");

        assertEquals("Hello World",
                template.requestBodyAndHeader("direct:pollEnrichWithFunction", "", "id", "{{myFileName}}", String.class));
    }

    private void createFiles(String prefix) {
        // without the fileName option, preSort=true would select the file with Bye World
        template.sendBodyAndHeader(fileUri(), "Bye World", Exchange.FILE_NAME, prefix + "bye.txt");
        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, prefix + "hello.txt");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:toD").toD(fileUri("?fileName={{myFileName}}"));
                from("direct:toDWithFunction").toD(fileUri("${header.id}?fileName=${header.id}-{{myFileName}}"));
                from("direct:toDMoveExisting")
                        .toD(fileUri("?fileName=hello.txt&fileExist=Move&moveExisting={{myFolder}}/${file:onlyname}"));
                from("direct:wireTap").wireTap(fileUri("?fileName=${header.id}-{{myFileName}}"));
                from("direct:enrich").enrich().simple(fileUri("?fileName={{myFileName}}"));
                // the files are there before the poll, so it does not wait
                from("direct:poll").poll(fileUri("?fileName={{myFileName}}&preSort=true"), 0);
                from("direct:pollMove").poll(fileUri("?fileName=hello.txt&move={{myFolder}}/${file:onlyname}"), 0);
                from("direct:pollEnrichWithFunction")
                        .pollEnrich().simple(fileUri("?fileName=${header.id}-{{myFileName}}&preSort=true")).timeout(0);
            }
        };
    }
}
