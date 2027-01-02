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
package org.apache.camel.processor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.xml.transform.sax.SAXSource;

import org.xml.sax.InputSource;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Route;
import org.apache.camel.StreamCache;
import org.apache.camel.StreamCacheException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.support.RoutePolicySupport;
import org.apache.camel.support.processor.DelegateAsyncProcessor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * When stream caching of the message body fails, the body may be partly read, so the next step must not get the message
 * with the default error handler (no redelivery, no onException), and the caller must get the cause of the failure.
 */
public class StreamCacheFailureDefaultErrorHandlerTest extends ContextTestSupport {

    // the steps that ran
    private final List<String> steps = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // the failure origin comes from the message history
        context.setMessageHistory(true);
        return context;
    }

    @Test
    public void testNotWellFormedSaxSource() {
        assertNoStepRuns(notWellFormed());
    }

    @Test
    public void testInputStreamThatFailsWhileRead() {
        assertNoStepRuns(new BrokenInputStream());
    }

    @Test
    public void testStreamCacheThatCannotBeReset() {
        assertNoStepRuns(new BrokenStreamCache());
    }

    private void assertNoStepRuns(Object body) {
        Exchange out = template.request("direct:start", e -> e.getIn().setBody(body));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of(), steps);
        // the first step did not run, so the failure is reported at the route input
        assertEquals("start", out.getProperty(Exchange.FAILURE_ROUTE_ID));
        assertEquals("start", out.getProperty(Exchange.FAILURE_NODE_ID));
    }

    @Test
    public void testFailureInTheMiddleOfTheRoute() {
        Exchange out = template.request("direct:middle", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        // the step after the one that sets the body does not run
        assertEquals(List.of("before"), steps);
        assertEquals("middle", out.getProperty(Exchange.FAILURE_ROUTE_ID));
    }

    @Test
    public void testFailureInSubRoute() {
        Exchange out = template.request("direct:parent", e -> e.getIn().setBody(notWellFormed()));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("parent"), steps);
        assertEquals("sub", out.getProperty(Exchange.FAILURE_ROUTE_ID));
    }

    @Test
    public void testFileStepKeepsTheCause() {
        Exchange out = template.request("direct:file", e -> {
            e.getIn().setBody(notWellFormed());
            e.getIn().setHeader(Exchange.FILE_NAME, "out.xml");
        });

        // not the failure of the file producer to convert the body
        assertInstanceOf(StreamCacheException.class, out.getException());
        assertFalse(Files.exists(testFile("out.xml")));
    }

    @Test
    public void testOnCompletionStillRuns() {
        Exchange out = template.request("direct:completion", e -> e.getIn().setBody(notWellFormed()));

        assertInstanceOf(StreamCacheException.class, out.getException());
        // the onCompletion is a step of the route that registers itself, but it must run even if the steps do not
        assertEquals(List.of("onCompletion"), steps);
    }

    @Test
    public void testOnCompletionStillRunsWhenStreamCacheCannotBeReset() {
        // the reset fails again before the step of the onCompletion, which must run anyway
        Exchange out = template.request("direct:completion", e -> e.getIn().setBody(new BrokenStreamCache()));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("onCompletion"), steps);
    }

    @Test
    public void testAllOnCompletionsAreUsedWhenRouteInputFails() throws Exception {
        // the onCompletion to run is not the first step, as it is after the interceptFrom and another onCompletion
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                interceptFrom().process(e -> steps.add("intercept"));

                from("direct:completions")
                        .onCompletion().onCompleteOnly().process(e -> steps.add("onComplete")).end()
                        .onCompletion().onFailureOnly().process(e -> steps.add("onFailure")).end()
                        .process(e -> steps.add("one"));
            }
        });

        Exchange out = template.request("direct:completions", e -> e.getIn().setBody(notWellFormed()));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("onFailure"), steps);
    }

    @Test
    public void testMulticastBranchesDoNotRun() {
        Exchange out = template.request("direct:multicast", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("before"), steps);
    }

    @Test
    public void testOnExceptionOccurredIsCalled() {
        Exchange out = template.request("direct:occurred", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("before", "occurred"), steps);
    }

    @Test
    public void testOnCompletionStillRunsWhenFirstStepFails() {
        // the route policy sets the body after the stream caching of the route input, so it fails at the first step,
        // which is the onCompletion
        Exchange out = template.request("direct:policy", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("onCompletion"), steps);
    }

    @Test
    public void testOnCompletionStillRunsWithInterceptStrategy() throws Exception {
        // the steps of the routes added from now on are wrapped, and the route policy makes the first step fail
        context.getCamelContextExtension()
                .addInterceptStrategy((ctx, definition, target, next) -> new DelegateAsyncProcessor(target));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:intercepted").routePolicy(notWellFormedBodyPolicy())
                        .onCompletion().onFailureOnly().process(e -> steps.add("onCompletion")).end()
                        .process(e -> steps.add("one"));
            }
        });

        Exchange out = template.request("direct:intercepted", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("onCompletion"), steps);
    }

    @Test
    public void testRouteCalledFromDoCatchRunsWhenStreamCacheCannotBeReset() {
        Exchange out = template.request("direct:try", e -> e.getIn().setBody(new BrokenStreamCache()));

        assertNull(out.getException());
        assertEquals(List.of("recover"), steps);
        assertEquals("recovered", out.getMessage().getBody());
    }

    @Test
    public void testDeadLetterChannelOfTheCalledRouteIsNotUsed() {
        // the failure is of the route where it happens, as for any other failure before a step
        Exchange out = template.request("direct:callsDlc", e -> e.getIn().setBody(notWellFormed()));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of(), steps);
        assertEquals("callsDlc", out.getProperty(Exchange.FAILURE_ROUTE_ID));
    }

    @Test
    public void testDoTry() {
        Exchange out = template.request("direct:doTry", e -> e.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals(List.of("before", "catch", "finally", "after"), steps);
    }

    @Test
    public void testDoTryWithSeveralSteps() {
        Exchange out = template.request("direct:doTrySteps", e -> e.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals(List.of("before", "catch"), steps);
    }

    @Test
    public void testDoTryFailureInsideTheBlock() {
        Exchange out = template.request("direct:doTryInside", e -> e.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals(List.of("one", "catch"), steps);
    }

    @Test
    public void testNestedDoTry() {
        // the inner doTry has no matching doCatch, so its doFinally runs, and then the doCatch of the outer doTry
        Exchange out = template.request("direct:doTryNested", e -> e.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals(List.of("before", "innerFinally", "outerCatch"), steps);
    }

    @Test
    public void testDoTryWithMulticast() {
        Exchange out = template.request("direct:doTryMulticast", e -> e.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals(List.of("before", "catch"), steps);
    }

    @Test
    public void testNewFailureInsideDoCatch() {
        Exchange out = template.request("direct:doCatchFails", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("one", "catch", "finally"), steps);
    }

    @Test
    public void testDoFinallyRunsWhenItsBodyCannotBeCached() {
        // the failure is at the doFinally itself, as the last step in the doTry sets the body
        Exchange out = template.request("direct:doFinally", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("one", "finally"), steps);
    }

    @Test
    public void testNoErrorHandler() {
        Exchange out = template.request("direct:noErrorHandler", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("before"), steps);
    }

    @Test
    public void testNoErrorHandlerOnCompletionStillRunsWhenFirstStepFails() {
        Exchange out = template.request("direct:noErrorHandlerPolicy", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("onCompletion"), steps);
    }

    @Test
    public void testNoErrorHandlerOnCompletionBeforeConsumerStillRuns() {
        Exchange out = template.request("direct:noErrorHandlerBeforeConsumer", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("before", "onCompletion"), steps);
    }

    @Test
    public void testNoErrorHandlerLetsTheCallerHandleTheFailure() {
        Exchange out = template.request("direct:callsNoErrorHandler", e -> e.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals(List.of("before", "onException"), steps);
    }

    @Test
    public void testNotInheritErrorHandler() {
        Exchange out = template.request("direct:notInherit", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        assertEquals(List.of("before"), steps);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("start")
                        .process(e -> steps.add("one")).id("one")
                        .process(e -> steps.add("two")).id("two");

                from("direct:middle").routeId("middle")
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .process(e -> steps.add("after"));

                from("direct:multicast")
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .multicast()
                            .process(e -> steps.add("branch1"))
                            .process(e -> steps.add("branch2"))
                        .end()
                        .process(e -> steps.add("after"));

                from("direct:occurred")
                        .errorHandler(defaultErrorHandler().onExceptionOccurred(e -> steps.add("occurred")))
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .process(e -> steps.add("after"));

                from("direct:parent").routeId("parent").noStreamCaching()
                        .process(e -> steps.add("parent"))
                        .to("direct:sub")
                        .process(e -> steps.add("parentAfter"));
                from("direct:sub").routeId("sub")
                        .process(e -> steps.add("sub"));

                from("direct:file").to(fileUri());

                from("direct:completion")
                        .onCompletion().onFailureOnly().process(e -> steps.add("onCompletion")).end()
                        .process(e -> steps.add("one"));

                from("direct:policy").routePolicy(notWellFormedBodyPolicy())
                        .onCompletion().onFailureOnly().process(e -> steps.add("onCompletion")).end()
                        .process(e -> steps.add("one"));

                // no stream caching, so the failure is in the route that the doTry calls, and not before the doTry
                from("direct:try").noStreamCaching()
                        .doTry()
                            .to("direct:sub")
                        .doCatch(StreamCacheException.class)
                            .to("direct:recover")
                        .end();
                from("direct:recover")
                        .process(e -> {
                            steps.add("recover");
                            // replace the body that cannot be read
                            e.getMessage().setBody("recovered");
                        });

                from("direct:callsDlc").routeId("callsDlc").to("direct:withDlc");
                from("direct:withDlc").errorHandler(deadLetterChannel("direct:dead"))
                        .process(e -> steps.add("withDlc"));
                from("direct:dead").process(e -> steps.add("dead"));

                from("direct:doTry")
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .doTry()
                            .process(e -> steps.add("try"))
                        .doCatch(StreamCacheException.class)
                            .process(e -> recover("catch", e))
                        .doFinally()
                            .process(e -> steps.add("finally"))
                        .end()
                        .process(e -> steps.add("after"));

                from("direct:doTrySteps")
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(new BrokenInputStream()))
                        .doTry()
                            .process(e -> steps.add("try1"))
                            .process(e -> steps.add("try2"))
                        .doCatch(StreamCacheException.class)
                            .process(e -> recover("catch", e))
                        .end();

                from("direct:doTryInside")
                        .doTry()
                        .process(e -> {
                            steps.add("one");
                            e.getMessage().setBody(notWellFormed());
                        })
                        .process(e -> steps.add("two"))
                        .doCatch(StreamCacheException.class)
                        .process(e -> recover("catch", e))
                        .end();

                from("direct:doTryNested")
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .doTry()
                            .doTry()
                                .process(e -> steps.add("try"))
                            .doCatch(IllegalStateException.class)
                                .process(e -> steps.add("innerCatch"))
                            .doFinally()
                                .process(e -> steps.add("innerFinally"))
                            .end()
                            .process(e -> steps.add("afterInner"))
                        .endDoTry()
                        .doCatch(StreamCacheException.class)
                            .process(e -> recover("outerCatch", e))
                        .end();

                from("direct:doTryMulticast")
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .doTry()
                            .multicast()
                                .process(e -> steps.add("branch1"))
                                .process(e -> steps.add("branch2"))
                            .end()
                        .endDoTry()
                        .doCatch(StreamCacheException.class)
                            .process(e -> recover("catch", e))
                        .end();

                from("direct:doCatchFails")
                        .doTry()
                        .process(e -> steps.add("one"))
                        .throwException(new IllegalStateException("Forced"))
                        .doCatch(IllegalStateException.class)
                        .process(e -> {
                            steps.add("catch");
                            e.getMessage().setBody(notWellFormed());
                        })
                        .process(e -> steps.add("catch2"))
                        .doFinally()
                        .process(e -> steps.add("finally"))
                        .end();

                from("direct:doFinally")
                        .doTry()
                        .process(e -> {
                            steps.add("one");
                            e.getMessage().setBody(notWellFormed());
                        })
                        .doFinally()
                        .process(e -> steps.add("finally"))
                        .end()
                        .process(e -> steps.add("after"));

                from("direct:noErrorHandler").errorHandler(noErrorHandler())
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .process(e -> steps.add("after"));

                from("direct:noErrorHandlerPolicy").errorHandler(noErrorHandler())
                        .routePolicy(notWellFormedBodyPolicy())
                        .onCompletion().onFailureOnly().process(e -> steps.add("onCompletion")).end()
                        .process(e -> steps.add("one"));

                from("direct:noErrorHandlerBeforeConsumer").errorHandler(noErrorHandler())
                        .onCompletion().modeBeforeConsumer().onFailureOnly()
                            .process(e -> steps.add("onCompletion"))
                        .end()
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .process(e -> steps.add("after"));

                from("direct:callsNoErrorHandler")
                        .onException(StreamCacheException.class).handled(true)
                            .process(e -> recover("onException", e))
                        .end()
                        .to("direct:noErrorHandler");

                RouteDefinition notInherit = from("direct:notInherit")
                        .process(e -> steps.add("before"))
                        .process(e -> e.getMessage().setBody(notWellFormed()))
                        .process(e -> steps.add("after"));
                notInherit.getOutputs().get(2).setInheritErrorHandler("false");
            }
        };
    }

    private void recover(String step, Exchange exchange) {
        steps.add(step);
        // replace the body that cannot be read
        exchange.getMessage().setBody("recovered");
    }

    private static RoutePolicySupport notWellFormedBodyPolicy() {
        return new RoutePolicySupport() {
            @Override
            public void onExchangeBegin(Route route, Exchange exchange) {
                exchange.getIn().setBody(notWellFormed());
            }
        };
    }

    private static SAXSource notWellFormed() {
        return new SAXSource(new InputSource(new StringReader("<foo>")));
    }

    private static class BrokenInputStream extends InputStream {
        private int count;

        @Override
        public int read() throws IOException {
            if (count++ < 10) {
                return 'a';
            }
            throw new IOException("Connection reset");
        }
    }

    private static class BrokenStreamCache extends ByteArrayInputStream implements StreamCache {

        BrokenStreamCache() {
            super(new byte[] { 'a' });
        }

        @Override
        public synchronized void reset() {
            throw new IllegalStateException("Cannot reset");
        }

        @Override
        public void writeTo(OutputStream os) throws IOException {
            os.write('a');
        }

        @Override
        public StreamCache copy(Exchange exchange) {
            return this;
        }

        @Override
        public boolean inMemory() {
            return true;
        }

        @Override
        public long length() {
            return 1;
        }

        @Override
        public long position() {
            return 0;
        }
    }
}
