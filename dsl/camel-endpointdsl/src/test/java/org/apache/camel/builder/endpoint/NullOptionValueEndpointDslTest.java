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
package org.apache.camel.builder.endpoint;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.WaitForTaskToComplete;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.seda.SedaEndpoint;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.apache.camel.builder.endpoint.StaticEndpointBuilders.file;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * An option that an Endpoint DSL builder sets to null is left out of the endpoint uri, instead of stopping the route
 * with a NullPointerException that does not name the option. Each test adds only its own route, so a failure of one
 * case cannot mask the others in a shared route builder.
 */
public class NullOptionValueEndpointDslTest extends BaseEndpointDslTest {

    @TempDir
    Path dir;

    public NullOptionValueEndpointDslTest() {
        // each test adds only its own route
        testConfiguration().withUseRouteBuilder(false);
    }

    @Test
    public void toFileWithNullFileName() throws Exception {
        context.addRoutes(new EndpointRouteBuilder() {
            @Override
            public void configure() {
                String name = null;

                from(direct("start"))
                        .to(file(dir.toString()).fileName(name));
            }
        });
        context.start();

        template.sendBody("direct:start", "Hello");

        List<Path> files;
        try (Stream<Path> stream = Files.list(dir)) {
            files = stream.toList();
        }
        assertEquals(1, files.size(), "the file producer must use its default file name: " + files);
        assertEquals("Hello", Files.readString(files.get(0)));
    }

    @Test
    public void toDynamicWithNullObjectOption() throws Exception {
        context.addRoutes(new EndpointRouteBuilder() {
            @Override
            public void configure() {
                BlockingQueue<Exchange> queue = null;

                from(direct("dynamic"))
                        .toD(seda("dynamic").waitForTaskToComplete(WaitForTaskToComplete.Never).advanced().queue(queue));
            }
        });
        context.start();

        String uri = "seda://dynamic?waitForTaskToComplete=Never";
        // hasEndpoint only looks, it does not create the endpoint as getEndpoint would
        assertNull(context.hasEndpoint(uri), "the dynamic endpoint exists before the first message");

        template.sendBody("direct:dynamic", "Hello");

        assertSedaEndpointReceived(uri);
    }

    @Test
    public void enrichWithNullObjectOption() throws Exception {
        context.addRoutes(new EndpointRouteBuilder() {
            @Override
            public void configure() {
                BlockingQueue<Exchange> queue = null;

                from(direct("enrich"))
                        .enrich(seda("enrich").waitForTaskToComplete(WaitForTaskToComplete.Never).advanced().queue(queue));
            }
        });
        context.start();

        String uri = "seda://enrich?waitForTaskToComplete=Never";
        // hasEndpoint only looks, it does not create the endpoint as getEndpoint would
        assertNull(context.hasEndpoint(uri), "the enrich endpoint exists before the first message");

        template.sendBody("direct:enrich", "Hello");

        assertSedaEndpointReceived(uri);
    }

    @Test
    public void wireTapWithNullObjectOption() throws Exception {
        context.addRoutes(new EndpointRouteBuilder() {
            @Override
            public void configure() {
                BlockingQueue<Exchange> queue = null;

                from(direct("wireTap"))
                        .wireTap(seda("wireTap").waitForTaskToComplete(WaitForTaskToComplete.Never).advanced().queue(queue))
                        .to("mock:result");
            }
        });
        context.start();

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Hello");

        template.sendBody("direct:wireTap", "Hello");

        mock.assertIsSatisfied();
        assertSedaEndpointReceived("seda://wireTap?waitForTaskToComplete=Never");
    }

    @Test
    public void nullOptionIsLeftOutOfTheUri() throws Exception {
        context.start();

        AbstractEndpointBuilder builder = (AbstractEndpointBuilder) file(dir.toString()).fileName(null);

        assertEquals("file://" + dir, builder.getRawUri());
        assertEquals(builder.getRawUri(), builder.getUri(context));
        assertFalse(builder.getUri(context).contains("fileName"), builder.getUri(context));
        assertFalse(builder.getUri(context).contains("hash"), builder.getUri(context));
        // toD and pollEnrich build their uri through expr
        assertEquals(builder.getUri(context),
                builder.expr(context).evaluate(new DefaultExchange(context), String.class));
    }

    @Test
    public void nullMultiValueOptionIsLeftOutOfTheUri() throws Exception {
        context.start();

        AbstractEndpointBuilder builder = (AbstractEndpointBuilder) file(dir.toString());
        builder.doSetMultiValueProperty("schedulerProperties", "scheduler.foo", null);

        assertEquals("file://" + dir, builder.getRawUri());
        assertEquals("file://" + dir, builder.getUri(context));
    }

    @Test
    public void nullMultiValuePropertiesAreLeftOutOfTheUri() throws Exception {
        context.start();

        AbstractEndpointBuilder builder = (AbstractEndpointBuilder) file(dir.toString());
        // a null map of multi-value options counts as no options, it does not fail
        builder.doSetMultiValueProperties("schedulerProperties", "scheduler.", null);

        assertEquals("file://" + dir, builder.getRawUri());
        assertEquals("file://" + dir, builder.getUri(context));
    }

    private void assertSedaEndpointReceived(String uri) throws Exception {
        Endpoint endpoint = context.hasEndpoint(uri);
        assertNotNull(endpoint,
                "no endpoint was created for " + uri + ", the context has " + context.getEndpoints());
        // the null queue option is left out, with no queue or hash parameter in its place
        assertEquals(uri, endpoint.getEndpointUri());

        // the wire tap sends on another thread, so wait for the message on the queue
        Exchange queued = ((SedaEndpoint) endpoint).getQueue().poll(10, TimeUnit.SECONDS);
        assertNotNull(queued, "the seda endpoint " + uri + " got no message");
        assertEquals("Hello", queued.getMessage().getBody(String.class));
    }

}
