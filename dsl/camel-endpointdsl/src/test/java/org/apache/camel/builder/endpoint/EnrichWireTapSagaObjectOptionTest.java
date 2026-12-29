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

import java.net.URI;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.WaitForTaskToComplete;
import org.apache.camel.builder.EndpointProducerBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.seda.SedaEndpoint;
import org.apache.camel.model.SagaDefinition;
import org.apache.camel.saga.InMemorySagaService;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.util.URISupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The enrich, wireTap and saga EIPs keep an object-valued option of an Endpoint DSL builder. The object is the queue of
 * a seda endpoint. Each test reads that queue or the endpoint uri.
 */
public class EnrichWireTapSagaObjectOptionTest extends BaseEndpointDslTest {

    private static final String SENT_BODY = "sentBody";

    private final BlockingQueue<Exchange> enrichQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> enrichWithQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> enrichSimpleQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> enrichTemplateQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> wireTapQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> wireTapTemplateQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> completionQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> compensationQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> completionTemplateQueue = new LinkedBlockingQueue<>();
    private final BlockingQueue<Exchange> compensationTemplateQueue = new LinkedBlockingQueue<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.addService(new InMemorySagaService());
        return context;
    }

    @Test
    public void enrichKeepsTheObjectOption() {
        template.sendBody("direct:enrich", "Hello");

        assertQueued("Hello", enrichQueue.poll());
    }

    @Test
    public void enrichEndpointUriRefersToTheObject() throws Exception {
        template.sendBody("direct:enrich", "Hello");

        // the enrich EIP creates the endpoint for the first message
        Endpoint endpoint = context.getEndpoints().stream().filter(e -> e.getEndpointUri().startsWith("seda://enrich?"))
                .findFirst().orElse(null);
        assertNotNull(endpoint, "The enrich EIP created no seda endpoint");
        String uri = endpoint.getEndpointUri();
        Map<String, Object> options = URISupport.parseParameters(URI.create(uri));
        assertFalse(options.containsKey("hash"), "The uri has a hash parameter: " + uri);
        Object queue = options.get("queue");
        assertNotNull(queue, "The uri has no queue option: " + uri);
        // the value of the option is a reference to an object of the registry
        assertSame(enrichQueue, EndpointHelper.resolveReferenceParameter(context, queue.toString(), Object.class),
                "The uri does not refer to the queue of the builder: " + uri);
    }

    @Test
    public void enrichWithKeepsTheObjectOption() {
        template.sendBody("direct:enrichWith", "Hello");

        assertQueued("Hello", enrichWithQueue.poll());
    }

    @Test
    public void enrichWithSimpleFunctionKeepsTheObjectOption() {
        template.sendBodyAndHeader("direct:enrichSimple", "Hello", "name", "dynamic");

        assertQueued("Hello", enrichSimpleQueue.poll());
        assertSedaEndpoint("dynamic", enrichSimpleQueue);
    }

    @Test
    public void enrichInRouteTemplateKeepsTheObjectOption() {
        template.sendBody("direct:enrichTemplate", "Hello");

        assertQueued("Hello", enrichTemplateQueue.poll());
        assertSedaEndpoint("fromTemplate", enrichTemplateQueue);
    }

    @Test
    public void wireTapKeepsTheObjectOption() throws Exception {
        template.sendBody("direct:wireTap", "Hello");

        // the wire tap sends on another thread
        assertQueued("Hello", wireTapQueue.poll(10, TimeUnit.SECONDS));
    }

    @Test
    public void wireTapInRouteTemplateKeepsTheObjectOption() throws Exception {
        template.sendBody("direct:wireTapTemplate", "Hello");

        // the wire tap sends on another thread
        assertQueued("Hello", wireTapTemplateQueue.poll(10, TimeUnit.SECONDS));
        assertSedaEndpoint("wireTapFromTemplate", wireTapTemplateQueue);
    }

    @Test
    public void sagaCompletionKeepsTheObjectOption() throws Exception {
        template.sendBody("direct:sagaCompletion", "Hello");

        // the saga service calls the completion on another thread
        assertSagaCall("Hello", completionQueue.poll(10, TimeUnit.SECONDS));
    }

    @Test
    public void sagaCompensationKeepsTheObjectOption() throws Exception {
        template.send("direct:sagaCompensation", exchange -> exchange.getMessage().setBody("Hello"));

        // the saga service calls the compensation on another thread
        assertSagaCall("Hello", compensationQueue.poll(10, TimeUnit.SECONDS));
    }

    @Test
    public void sagaCompletionInRouteTemplateKeepsTheObjectOption() throws Exception {
        template.sendBody("direct:sagaCompletionTemplate", "Hello");

        // the saga service calls the completion on another thread
        assertSagaCall("Hello", completionTemplateQueue.poll(10, TimeUnit.SECONDS));
        assertSedaEndpoint("completionFromTemplate", completionTemplateQueue);
    }

    @Test
    public void sagaCompensationInRouteTemplateKeepsTheObjectOption() throws Exception {
        template.send("direct:sagaCompensationTemplate", exchange -> exchange.getMessage().setBody("Hello"));

        // the saga service calls the compensation on another thread
        assertSagaCall("Hello", compensationTemplateQueue.poll(10, TimeUnit.SECONDS));
        assertSedaEndpoint("compensationFromTemplate", compensationTemplateQueue);
    }

    private static void assertQueued(String expectedBody, Exchange queued) {
        assertNotNull(queued, "The queue of the builder got no message");
        assertEquals(expectedBody, queued.getMessage().getBody(String.class));
    }

    private static void assertSagaCall(String expectedSentBody, Exchange queued) {
        assertNotNull(queued, "The queue of the builder got no message");
        // the saga service sends the options of the saga as headers
        assertEquals(expectedSentBody, queued.getMessage().getHeader(SENT_BODY));
    }

    private void assertSedaEndpoint(String name, BlockingQueue<Exchange> queue) {
        // the Simple function or the template parameter gives the endpoint its name
        Endpoint endpoint = context.getEndpoints().stream().filter(e -> e.getEndpointUri().startsWith("seda://" + name + "?"))
                .findFirst().orElse(null);
        assertNotNull(endpoint, "No seda endpoint has the name " + name);
        assertSame(queue, ((SedaEndpoint) endpoint).getQueue(), "The endpoint " + name + " has another queue");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new EndpointRouteBuilder() {
            @Override
            public void configure() {
                from(direct("enrich"))
                        .enrich(sedaWithQueue("enrich", enrichQueue));

                from(direct("enrichWith"))
                        .enrichWith(sedaWithQueue("enrichWith", enrichWithQueue)).body((a, b) -> a);

                from(direct("enrichSimple"))
                        .enrich(sedaWithQueue("${header.name}", enrichSimpleQueue));

                routeTemplate("enrichTemplate").templateParameter("queueName")
                        .from(direct("enrichTemplate"))
                        .enrich(sedaWithQueue("{{queueName}}", enrichTemplateQueue));
                templatedRoute("enrichTemplate").parameter("queueName", "fromTemplate");

                from(direct("wireTap"))
                        .wireTap(sedaWithQueue("wireTap", wireTapQueue));

                routeTemplate("wireTapTemplate").templateParameter("queueName")
                        .from(direct("wireTapTemplate"))
                        .wireTap(sedaWithQueue("{{queueName}}", wireTapTemplateQueue));
                templatedRoute("wireTapTemplate").parameter("queueName", "wireTapFromTemplate");

                // the saga has no fluent method for a builder
                SagaDefinition completed = from(direct("sagaCompletion")).saga().option(SENT_BODY, body());
                completed.setCompletion(sedaWithQueue("completion", completionQueue));
                completed.setBody(constant("done")).end();

                SagaDefinition failed = from(direct("sagaCompensation")).saga().option(SENT_BODY, body());
                failed.setCompensation(sedaWithQueue("compensation", compensationQueue));
                failed.throwException(new IllegalStateException("Forced")).end();

                // with a text uri and a builder, the builder counts, and the text is not resolved
                SagaDefinition completedTemplate = routeTemplate("sagaCompletionTemplate").templateParameter("queueName")
                        .from(direct("sagaCompletionTemplate")).saga().option(SENT_BODY, body());
                completedTemplate.setCompletion("seda:{{missing}}");
                completedTemplate.setCompletion(sedaWithQueue("{{queueName}}", completionTemplateQueue));
                completedTemplate.setBody(constant("done")).end();
                templatedRoute("sagaCompletionTemplate").parameter("queueName", "completionFromTemplate");

                SagaDefinition failedTemplate = routeTemplate("sagaCompensationTemplate").templateParameter("queueName")
                        .from(direct("sagaCompensationTemplate")).saga().option(SENT_BODY, body());
                failedTemplate.setCompensation("seda:{{missing}}");
                failedTemplate.setCompensation(sedaWithQueue("{{queueName}}", compensationTemplateQueue));
                failedTemplate.throwException(new IllegalStateException("Forced")).end();
                templatedRoute("sagaCompensationTemplate").parameter("queueName", "compensationFromTemplate");
            }

            private EndpointProducerBuilder sedaWithQueue(String name, BlockingQueue<Exchange> queue) {
                // the producer does not wait for a consumer, as the test reads the queue itself
                return seda(name).waitForTaskToComplete(WaitForTaskToComplete.Never).advanced().queue(queue);
            }
        };
    }

}
