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
import org.apache.camel.builder.LambdaRouteBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.processor.PollEnricher;
import org.apache.camel.processor.SendDynamicProcessor;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * toD, wireTap, enrich, poll and pollEnrich with a second file component, which has the name myfile.
 */
class FileDynamicComponentNameTest extends ContextTestSupport {

    @Override
    protected Properties useOverridePropertiesWithPropertiesComponent() {
        Properties properties = new Properties();
        properties.setProperty("myFileName", "hello.txt");
        return properties;
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void toD() throws Exception {
        context.addComponent("myfile", new FileComponent());
        startWith(rb -> rb.from("direct:start").toD(myFileUri("?fileName=${header.id}-{{myFileName}}")).id("toD"));
        assertNotNull(context.getProcessor("toD", SendDynamicProcessor.class).getDynamicAware(), "toD should be optimised");

        template.sendBodyAndHeader("direct:start", "Hello World", "id", "1");
        template.sendBodyAndHeader("direct:start", "Bye World", "id", "2");

        assertFileExists(testFile("1-hello.txt"), "Hello World");
        assertFileExists(testFile("2-hello.txt"), "Bye World");
        assertEquals(1, countMyFileEndpoints(), "both messages should use the same endpoint");
    }

    @Test
    void toDAfterRestartOfTheRoute() throws Exception {
        // a bean, as in the documentation: Camel creates the component when the route starts, so the second start is the
        // first one that finds it
        context.getRegistry().bind("myfile", new FileComponent());
        startWith(rb -> rb.from("direct:start").routeId("myRoute")
                .toD(myFileUri("?fileName=${header.id}-{{myFileName}}")).id("toD"));

        template.sendBodyAndHeader("direct:start", "Hello World", "id", "1");
        context.getRouteController().stopRoute("myRoute");
        context.getRouteController().startRoute("myRoute");
        assertNotNull(context.getProcessor("toD", SendDynamicProcessor.class).getDynamicAware(), "toD should be optimised");
        template.sendBodyAndHeader("direct:start", "Bye World", "id", "2");
        long endpoints = countMyFileEndpoints();
        template.sendBodyAndHeader("direct:start", "Hi World", "id", "3");

        assertFileExists(testFile("1-hello.txt"), "Hello World");
        assertFileExists(testFile("2-hello.txt"), "Bye World");
        assertFileExists(testFile("3-hello.txt"), "Hi World");
        assertEquals(endpoints, countMyFileEndpoints(), "both messages after the restart should use the same endpoint");
    }

    @Test
    void wireTap() throws Exception {
        context.addComponent("myfile", new FileComponent());
        startWith(rb -> rb.from("direct:start").wireTap(myFileUri("?fileName=${header.id}-{{myFileName}}")));

        template.sendBodyAndHeader("direct:start", "Hello World", "id", "7");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertFileExists(testFile("7-hello.txt"), "Hello World"));
    }

    @Test
    void enrich() throws Exception {
        context.addComponent("myfile", new FileComponent());
        startWith(rb -> rb.from("direct:start").enrich().simple(myFileUri("?fileName=${header.id}-{{myFileName}}")));

        template.sendBodyAndHeader("direct:start", "Hello World", "id", "7");

        assertFileExists(testFile("7-hello.txt"), "Hello World");
    }

    @Test
    void poll() throws Exception {
        context.addComponent("myfile", new FileComponent());
        // the files are there before the poll, so it does not wait
        startWith(rb -> rb.from("direct:start").poll(myFileUri("?fileName=${header.id}-{{myFileName}}"), 0).id("poll"));
        assertNotNull(context.getProcessor("poll", PollEnricher.class).getDynamicAware(), "poll should be optimised");

        assertPolled();
    }

    @Test
    void pollEnrich() throws Exception {
        context.addComponent("myfile", new FileComponent());
        startWith(rb -> rb.from("direct:start")
                .pollEnrich().simple(myFileUri("?fileName=${header.id}-{{myFileName}}")).timeout(0));

        assertPolled();
    }

    @Test
    void pollEnrichNotOptimised() throws Exception {
        context.addComponent("myfile", new FileComponent());
        // without FilePollDynamicAware, so only DynamicUriTemplate keeps the text of fileName
        startWith(rb -> rb.from("direct:start").pollEnrich().simple(myFileUri("?fileName=${header.id}-{{myFileName}}"))
                .allowOptimisedComponents(false).timeout(0));

        assertPolled();
    }

    @Test
    void pollEnrichWithStaticUri() throws Exception {
        context.addComponent("myfile", new FileComponent());
        startWith(rb -> rb.from("direct:start").pollEnrich(myFileUri("?fileName={{myFileName}}"), 0));

        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");

        assertEquals("Hello World", template.requestBody("direct:start", "", String.class));
    }

    private void assertPolled() {
        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "1-hello.txt");
        template.sendBodyAndHeader(fileUri(), "Bye World", Exchange.FILE_NAME, "2-hello.txt");

        assertEquals("Bye World", template.requestBodyAndHeader("direct:start", "", "id", "2", String.class));
        assertEquals("Hello World", template.requestBodyAndHeader("direct:start", "", "id", "1", String.class));
        assertEquals(1, countMyFileEndpoints(), "both messages should use the same endpoint");
    }

    private long countMyFileEndpoints() {
        return context.getEndpoints().stream().filter(e -> e.getEndpointUri().startsWith("myfile:")).count();
    }

    private void startWith(LambdaRouteBuilder route) throws Exception {
        RouteBuilder.addRoutes(context, route);
        context.start();
    }

    private String myFileUri(String query) {
        return "my" + fileUri(query);
    }
}
