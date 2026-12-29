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
package org.apache.camel.model;

import java.util.Arrays;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.FailedToCreateRouteException;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * A route that is written wrong in the Java DSL fails with a message that says what to write instead (CAMEL-28621).
 */
public class JavaDslMisuseMessageTest extends ContextTestSupport {

    @FunctionalInterface
    private interface RouteBody {
        void configure(RouteBuilder rb);
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    private void addRoute(RouteBody body) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                body.configure(this);
            }
        });
    }

    /** The route is refused while it is built, so the stack trace has the line of the route. */
    private String refused(RouteBody body) {
        IllegalArgumentException e = catchThrowableOfType(IllegalArgumentException.class, () -> addRoute(body));
        assertThat(e).isNotNull();
        assertThat(Arrays.stream(e.getStackTrace()))
                .anyMatch(s -> s.getClassName().startsWith(JavaDslMisuseMessageTest.class.getName())
                        && "configure".equals(s.getMethodName()));
        return e.getMessage();
    }

    /** The route is built, and fails when it is created. */
    private String notCreated(RouteBody body) throws Exception {
        context.start();
        FailedToCreateRouteException e
                = catchThrowableOfType(FailedToCreateRouteException.class, () -> addRoute(body));
        assertThat(e).isNotNull();
        assertThat(e.getCause()).isInstanceOf(IllegalArgumentException.class);
        return e.getCause().getMessage();
    }

    @Test
    public void testEipWithoutSteps() throws Exception {
        assertThat(notCreated(rb -> rb
                .from("direct:start").split(rb.body()).end().to("mock:result")))
                .isEqualTo("split has no steps: add at least one step inside the block (in Java DSL before .end()):"
                           + " Split[simple{${body}} -> []]");
    }

    @Test
    public void testDoTryWithoutSteps() throws Exception {
        assertThat(notCreated(rb -> rb
                .from("direct:start").doTry().doCatch(Exception.class).to("mock:catch").end()))
                .isEqualTo("doTry has no steps: add at least one step inside the block, before doCatch or doFinally:"
                           + " DoTry[[DoCatch[java.lang.Exception -> [to[mock:catch]]]]]");
    }

    @Test
    public void testNullProcessor() {
        assertThat(refused(rb -> rb.from("direct:start").process((Processor) null)))
                .isEqualTo("process(Processor) needs a Processor, and it is null:"
                           + " set the field or variable before the route is built");
    }

    @Test
    public void testEndDoTryWithoutDoTry() {
        String expected = "endDoTry() has no doTry to go back to: call it only inside a doTry block";
        assertThat(refused(rb -> rb.from("direct:start").to("mock:a").endDoTry())).isEqualTo(expected);
        assertThat(refused(rb -> rb.from("direct:start").filter(rb.body()).to("mock:a").endDoTry())).isEqualTo(expected);
        assertThat(refused(rb -> rb
                .from("direct:start").split(rb.body()).filter(rb.body()).to("mock:a").endDoTry()))
                .isEqualTo(expected);
        // the first one stays on the doTry, and the second one ends it and reaches the route
        assertThat(refused(rb -> rb.from("direct:start").doTry().to("mock:a").endDoTry().endDoTry())).isEqualTo(expected);
    }

    @Test
    public void testEndDoTryWithInnerBlockOpen() {
        assertThat(refused(
                rb -> rb.from("direct:start").doTry().split(rb.body()).filter(rb.body()).to("mock:a").endDoTry()))
                .isEqualTo("endDoTry() reached split, which is not a doTry: close the inner blocks with end() first,"
                           + " such as end().endDoTry()");
    }

    /** The steps can have values such as a token, so the message names only the EIP that was reached. */
    @Test
    public void testMessageHasNoValuesOfTheSteps() {
        assertThat(refused(rb -> rb
                .from("direct:start").doTry().split(rb.body())
                .setHeader("Authorization", rb.constant("Bearer secret")).filter(rb.body()).to("mock:a").endDoTry()))
                .contains("reached split,").doesNotContain("secret");
    }

    @Test
    public void testEndDoCatchWithoutDoCatch() {
        String expected = "endDoCatch() has no doCatch to go back to: call it only inside a doCatch block";
        assertThat(refused(rb -> rb.from("direct:start").to("mock:a").endDoCatch())).isEqualTo(expected);
        assertThat(refused(rb -> rb
                .from("direct:start").doTry().filter(rb.body()).to("mock:a").endDoCatch()))
                .isEqualTo(expected);
        assertThat(refused(
                rb -> rb.from("direct:start").doTry().to("mock:a").doFinally().filter(rb.body()).to("mock:b").endDoCatch()))
                .isEqualTo(expected);
    }

    @Test
    public void testEndDoCatchWithoutInnerBlock() {
        assertThat(refused(rb -> rb
                .from("direct:start").doTry().to("mock:a").doCatch(Exception.class).to("mock:b")
                .endDoCatch()))
                .isEqualTo("endDoCatch() closes a block inside doCatch, such as a filter, and no such block is open:"
                           + " remove endDoCatch(), and use end() to end the doTry");
    }

    @Test
    public void testEndDoCatchWithInnerBlockOpen() {
        assertThat(refused(rb -> rb
                .from("direct:start").doTry().to("mock:a").doCatch(Exception.class)
                .split(rb.body()).filter(rb.body()).to("mock:b").endDoCatch()))
                .startsWith("endDoCatch() reached split, ")
                .endsWith("which is not a doCatch: close the inner blocks with end() first, such as end().endDoCatch()");
    }

    /** The current block is a doTry here too, but there are blocks to close in the outer doCatch. */
    @Test
    public void testEndDoCatchWithInnerDoTryOpen() {
        assertThat(refused(rb -> rb
                .from("direct:start").doTry().to("mock:a").doCatch(Exception.class)
                .split(rb.body()).doTry().to("mock:b").endDoCatch()))
                .isEqualTo("endDoCatch() reached split, which is not a doCatch: close the inner blocks with end() first,"
                           + " such as end().endDoCatch()");
    }

    @Test
    public void testEndChoice() {
        assertThat(refused(rb -> rb
                .from("direct:start").filter(rb.body()).to("mock:a").endChoice()))
                .isEqualTo("endChoice() has no choice to go back to: call it only inside a choice block");
        assertThat(refused(rb -> rb
                .from("direct:start").choice().when(rb.body()).split(rb.body()).filter(rb.body())
                .to("mock:a").endChoice()))
                .startsWith("endChoice() reached split, ")
                .endsWith("which is not a choice: close the inner blocks with end() first, such as end().endChoice()");
    }

    @Test
    public void testEndCircuitBreaker() {
        assertThat(refused(rb -> rb
                .from("direct:start").to("mock:a").endCircuitBreaker()))
                .isEqualTo("endCircuitBreaker() has no circuitBreaker to go back to:"
                           + " call it only inside a circuitBreaker block");
        assertThat(refused(rb -> rb
                .from("direct:start").circuitBreaker().split(rb.body()).filter(rb.body())
                .to("mock:a").endCircuitBreaker()))
                .startsWith("endCircuitBreaker() reached split, ")
                .endsWith("which is not a circuitBreaker: close the inner blocks with end() first,"
                          + " such as end().endCircuitBreaker()");
    }

    /** What the messages say to write gets back to the block that is still open, and the next step is added there. */
    @Test
    public void testTheAdviceWorks() throws Exception {
        addRoute(rb -> {
            TryDefinition doTry = rb.from("direct:try").doTry();
            assertThat(doTry.split(rb.body()).filter(rb.body()).to("mock:a").end().endDoTry()).isSameAs(doTry);

            TryDefinition outer = rb.from("direct:catch").doTry().to("mock:a").doCatch(Exception.class);
            CatchDefinition doCatch = outer.split(rb.body()).filter(rb.body()).to("mock:b").end().endDoCatch();
            assertThat(doCatch.getParent()).isSameAs(outer);
            doCatch.to("mock:after");
            assertThat(doCatch.getOutputs()).hasSize(2).last().hasToString("to[mock:after]");

            // a doTry inside a doCatch
            outer = rb.from("direct:nested").doTry().to("mock:a").doCatch(Exception.class);
            doCatch = outer.split(rb.body()).doTry().to("mock:b").doFinally().to("mock:c").end().endDoCatch();
            assertThat(doCatch.getParent()).isSameAs(outer);

            ChoiceDefinition choice = rb.from("direct:choice").choice().when(rb.body());
            assertThat(choice.split(rb.body()).filter(rb.body()).to("mock:a").end().endChoice()).isSameAs(choice);

            CircuitBreakerDefinition breaker = rb.from("direct:breaker").circuitBreaker();
            assertThat(breaker.split(rb.body()).filter(rb.body()).to("mock:a").end().endCircuitBreaker())
                    .isSameAs(breaker);

            breaker = rb.from("direct:fallback").circuitBreaker().to("mock:a").onFallback();
            assertThat(breaker.filter(rb.body()).to("mock:b").endCircuitBreaker()).isSameAs(breaker);
        });
    }
}
