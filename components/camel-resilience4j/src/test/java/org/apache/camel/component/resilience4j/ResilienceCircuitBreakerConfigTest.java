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
package org.apache.camel.component.resilience4j;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.concurrent.TimeoutException;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.apache.camel.BindToRegistry;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.CircuitBreakerConstants;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The config option refers to a CircuitBreakerConfig that is used as the base, and the other options configured on the
 * EIP are applied on top of it (CAMEL-27989).
 */
public class ResilienceCircuitBreakerConfigTest extends CamelTestSupport {

    @BindToRegistry
    public CircuitBreakerConfig myConfig() {
        // values that differ from the resilience4j defaults (50, 100, no ignored exceptions)
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(30)
                .slidingWindowSize(7)
                .ignoreExceptions(IllegalStateException.class)
                .build();
    }

    @BindToRegistry
    public CircuitBreakerConfig checkedIgnoreConfig() {
        return CircuitBreakerConfig.custom().ignoreExceptions(IOException.class).build();
    }

    @BindToRegistry
    public CircuitBreakerConfig checkedRecordConfig() {
        return CircuitBreakerConfig.custom().recordExceptions(IOException.class).build();
    }

    @Test
    public void testConfigIsUsed() {
        ResilienceProcessor rp = context.getProcessor("base", ResilienceProcessor.class);
        assertNotNull(rp);
        assertEquals(30f, rp.getCircuitBreakerFailureRateThreshold());
        assertEquals(7, rp.getCircuitBreakerSlidingWindowSize());
    }

    @Test
    public void testOptionsOverrideConfig() {
        ResilienceProcessor rp = context.getProcessor("override", ResilienceProcessor.class);
        assertNotNull(rp);
        // set on the EIP, so it wins over the referenced config
        assertEquals(80f, rp.getCircuitBreakerFailureRateThreshold());
        // not set on the EIP, so it comes from the referenced config
        assertEquals(7, rp.getCircuitBreakerSlidingWindowSize());
    }

    @Test
    public void testIgnoredExceptionOfConfigSkipsFallback() throws Exception {
        // the referenced config ignores IllegalStateException, so Camel must not run the fallback for it
        getMockEndpoint("mock:result").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:result").expectedPropertyReceived(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION, false);
        getMockEndpoint("mock:result").expectedPropertyReceived(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK, false);
        getMockEndpoint("mock:result").expectedPropertyReceived(CircuitBreakerConstants.RESPONSE_IGNORED, true);

        template.sendBody("direct:base", "Hello World");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testIgnoredCheckedExceptionOfConfigSkipsFallback() throws Exception {
        // a checked exception reaches resilience4j wrapped in a RuntimeCamelException, it must still be ignored
        getMockEndpoint("mock:result").expectedMessageCount(0);
        getMockEndpoint("mock:checkedIgnoreResult").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:checkedIgnoreResult").expectedPropertyReceived(CircuitBreakerConstants.RESPONSE_IGNORED, true);
        getMockEndpoint("mock:checkedIgnoreResult").expectedPropertyReceived(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK,
                false);

        template.sendBody("direct:checkedIgnore", "Hello World");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testRecordedCheckedExceptionOfConfigRunsFallback() throws Exception {
        // a checked exception in the record list of the base config is a failure, so the fallback must run
        getMockEndpoint("mock:checkedRecordResult").expectedBodiesReceived("Fallback message");
        getMockEndpoint("mock:checkedRecordResult").expectedPropertyReceived(
                CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION, false);
        getMockEndpoint("mock:checkedRecordResult").expectedPropertyReceived(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK,
                true);

        template.sendBody("direct:checkedRecord", "Hello World");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUnrecordedExceptionOfConfigIsNotAFailure() throws Exception {
        // only IOException is recorded by the base config, so another checked exception is not a failure
        getMockEndpoint("mock:checkedRecordResult").expectedMessageCount(0);
        getMockEndpoint("mock:unrecordedResult").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:unrecordedResult").expectedPropertyReceived(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK,
                false);

        template.sendBody("direct:unrecorded", "Hello World");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUnknownConfigFails() {
        // like the circuitBreaker option, a reference that is not in the registry fails the route instead of
        // silently using the defaults
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:unknown")
                        .circuitBreaker().resilience4jConfiguration().config("myUnknownConfig").end()
                        .to("mock:unknown")
                        .end();
            }
        }));
        NoSuchBeanException cause = ObjectHelper.getException(NoSuchBeanException.class, e);
        assertNotNull(cause, "Expected NoSuchBeanException in the cause chain of " + e);
        assertEquals("myUnknownConfig", cause.getName());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:base")
                        .circuitBreaker().id("base").resilience4jConfiguration().config("myConfig").end()
                        .throwException(new IllegalStateException("Forced"))
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end()
                        .to("mock:result");

                from("direct:checkedIgnore")
                        .circuitBreaker().resilience4jConfiguration().config("checkedIgnoreConfig").end()
                        .throwException(new IOException("Forced"))
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end()
                        .to("mock:checkedIgnoreResult");

                from("direct:checkedRecord")
                        .circuitBreaker().resilience4jConfiguration().config("checkedRecordConfig").end()
                        .throwException(new FileNotFoundException("Forced"))
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end()
                        .to("mock:checkedRecordResult");

                from("direct:unrecorded")
                        .circuitBreaker().resilience4jConfiguration().config("checkedRecordConfig").end()
                        .throwException(new TimeoutException("Forced"))
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end()
                        .to("mock:unrecordedResult");

                from("direct:override")
                        .circuitBreaker().id("override").resilience4jConfiguration().config("myConfig")
                        .failureRateThreshold(80).end()
                        .to("mock:override")
                        .end();
            }
        };
    }

}
