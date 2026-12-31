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
package org.apache.camel.main.download;

import java.util.Properties;
import java.util.Set;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.main.KameletMain;
import org.apache.camel.model.CircuitBreakerDefinition;
import org.apache.camel.model.FaultToleranceConfigurationDefinition;
import org.apache.camel.model.Resilience4jConfigurationDefinition;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Which implementation of the Circuit Breaker EIP camel run downloads.
 */
public class CircuitBreakerDownloaderTest {

    private static final Set<String> RESILIENCE4J = Set.of("camel-resilience4j");
    private static final Set<String> FAULT_TOLERANCE = Set.of("camel-microprofile-fault-tolerance");

    @Test
    public void theConfigurationOfTheCircuitBreakerItself() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            CircuitBreakerDefinition cb = new CircuitBreakerDefinition();
            assertEquals(RESILIENCE4J, CircuitBreakerDownloader.implementations(context, cb));

            cb.setFaultToleranceConfiguration(new FaultToleranceConfigurationDefinition());
            assertEquals(FAULT_TOLERANCE, CircuitBreakerDownloader.implementations(context, cb));
        }
    }

    @Test
    public void aNamedConfigurationInTheModel() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addResilience4jConfiguration("one", new Resilience4jConfigurationDefinition());
            context.addFaultToleranceConfiguration("two", new FaultToleranceConfigurationDefinition());

            assertEquals(RESILIENCE4J, CircuitBreakerDownloader.implementations(context, named("one")));
            assertEquals(FAULT_TOLERANCE, CircuitBreakerDownloader.implementations(context, named("two")));
        }
    }

    @Test
    public void aNamedConfigurationThatIsABean() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("one", new Resilience4jConfigurationDefinition());
            context.getRegistry().bind("two", new FaultToleranceConfigurationDefinition());
            Properties properties = new Properties();
            properties.put("breaker", "two");
            context.getPropertiesComponent().setInitialProperties(properties);

            assertEquals(RESILIENCE4J, CircuitBreakerDownloader.implementations(context, named("one")));
            assertEquals(FAULT_TOLERANCE, CircuitBreakerDownloader.implementations(context, named("two")));
            assertEquals(FAULT_TOLERANCE, CircuitBreakerDownloader.implementations(context, named("{{breaker}}")));
            assertEquals(Set.of(), CircuitBreakerDownloader.implementations(context, named("unknown")));
        }
    }

    @Test
    public void aCircuitBreakerWithoutAnImplementationFailsTheStart() throws Exception {
        // without a downloader, as it finds camel-resilience4j in the local Maven repository when it is built or used before
        CircuitBreakerDownloader.registerDownloadReifiers();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").circuitBreaker().to("direct:service").end();
                }
            });

            // before, the route started without the circuit breaker and its steps
            Exception e = assertThrows(Exception.class, context::start);
            IllegalStateException cause = ObjectHelper.getException(IllegalStateException.class, e);
            assertNotNull(cause, "Expected IllegalStateException in cause chain of " + e);
            assertEquals("Cannot find camel-resilience4j or camel-microprofile-fault-tolerance on the classpath.",
                    cause.getMessage());
        }
    }

    @Test
    public void exportAllowsAConfigurationThatIsNotFound() {
        KameletMain main = new KameletMain("camel.jbang");
        main.setDownload(false);
        main.setSilent(true);
        main.addInitialProperty("camel.jbang.export", "true");
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").circuitBreaker().configuration("myBean").to("direct:service").end();
            }
        });
        try {
            assertDoesNotThrow(main::start);
        } finally {
            main.stop();
        }
    }

    private static CircuitBreakerDefinition named(String configuration) {
        CircuitBreakerDefinition answer = new CircuitBreakerDefinition();
        answer.setConfiguration(configuration);
        return answer;
    }

}
