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

import org.apache.camel.CamelContext;
import org.apache.camel.NamedNode;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.main.KameletMain;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.spi.TransactedPolicy;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-26850: camel run has no transaction manager unless one is declared, so a route with transacted runs its steps
 * without a transaction. The policy bound for it before returned null, and the route dropped every message.
 */
public class TransactedDownloaderTest {

    @Test
    public void aTransactedRouteWithoutATransactionManagerRunsItsSteps() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            assertTrue(TransactedDownloader.bindPassThroughPolicies(context, new TransactedDefinition()));
            context.addRoutes(orders());
            context.start();

            MockEndpoint mock = context.getEndpoint("mock:stored", MockEndpoint.class);
            mock.expectedBodiesReceived("ORD-1001");
            context.createProducerTemplate().sendBody("direct:orders", "ORD-1001");
            mock.assertIsSatisfied();
        }
    }

    @Test
    public void aPolicyOfTheUsersOwnIsKept() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            CountingPolicy own = new CountingPolicy();
            context.getRegistry().bind("PROPAGATION_REQUIRED", own);
            assertFalse(TransactedDownloader.bindPassThroughPolicies(context, new TransactedDefinition()));
            assertSame(own, context.getRegistry().lookupByName("PROPAGATION_REQUIRED"));
            assertNull(context.getRegistry().lookupByName("PROPAGATION_REQUIRES_NEW"));
            context.addRoutes(orders());
            context.start();

            MockEndpoint mock = context.getEndpoint("mock:stored", MockEndpoint.class);
            mock.expectedBodiesReceived("ORD-1001");
            context.createProducerTemplate().sendBody("direct:orders", "ORD-1001");
            mock.assertIsSatisfied();
            assertEquals(1, own.wrapped);
        }
    }

    @Test
    public void aTransactedWithAReferenceIsLeftAsItIs() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            TransactedDefinition transacted = new TransactedDefinition();
            transacted.setRef("myPolicy");
            assertFalse(TransactedDownloader.bindPassThroughPolicies(context, transacted));
            assertNull(context.getRegistry().lookupByName("PROPAGATION_REQUIRED"));
        }
    }

    @Test
    public void oneDataSourceWithSpringJdbcGetsALocalTransactionManager() throws Exception {
        // CAMEL-26851: Camel makes a local transaction manager for it, so no placeholder is bound
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("orders", new DriverManagerDataSource("jdbc:h2:mem:orders"));
            assertTrue(TransactedDownloader.usesLocalTransactionManager(context, new TransactedDefinition()));
        }
    }

    @Test
    public void noLocalTransactionManagerWithoutExactlyOneDataSource() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            assertFalse(TransactedDownloader.usesLocalTransactionManager(context, new TransactedDefinition()));
            context.getRegistry().bind("orders", new DriverManagerDataSource("jdbc:h2:mem:orders"));
            context.getRegistry().bind("audit", new DriverManagerDataSource("jdbc:h2:mem:audit"));
            assertFalse(TransactedDownloader.usesLocalTransactionManager(context, new TransactedDefinition()));
        }
    }

    @Test
    public void noLocalTransactionManagerForAPolicyOfItsOwn() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("orders", new DriverManagerDataSource("jdbc:h2:mem:orders"));
            TransactedDefinition transacted = new TransactedDefinition();
            transacted.setRef("myPolicy");
            assertFalse(TransactedDownloader.usesLocalTransactionManager(context, transacted));
            context.getRegistry().bind("PROPAGATION_REQUIRED", new CountingPolicy());
            assertFalse(TransactedDownloader.usesLocalTransactionManager(context, new TransactedDefinition()));
        }
    }

    @Test
    public void exportBindsOnlyNamedStandardPropagationPolicyWhenMissing() throws Exception {
        // CAMEL-28093: during export, bind a pass-through policy under a standard PROPAGATION_* ref that has no bean
        try (CamelContext context = new DefaultCamelContext()) {
            context.getGlobalOptions().put(TransactedDownloader.EXPORT_MODE, "true");
            assertTrue(TransactedDownloader.isExport(context));

            TransactedDefinition transacted = new TransactedDefinition();
            transacted.setRef("PROPAGATION_REQUIRED");
            assertTrue(TransactedDownloader.bindExportPropagationPolicy(context, transacted));

            Object required = context.getRegistry().lookupByName("PROPAGATION_REQUIRED");
            assertTrue(required instanceof TransactedPolicy);
            assertNull(context.getRegistry().lookupByName("PROPAGATION_REQUIRES_NEW"));
        }
    }

    @Test
    public void exportKeepsUsersOwnPropagationPolicyBean() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            CountingPolicy own = new CountingPolicy();
            context.getRegistry().bind("PROPAGATION_REQUIRED", own);

            TransactedDefinition transacted = new TransactedDefinition();
            transacted.setRef("PROPAGATION_REQUIRED");
            assertFalse(TransactedDownloader.bindExportPropagationPolicy(context, transacted));
            assertSame(own, context.getRegistry().lookupByName("PROPAGATION_REQUIRED"));
        }
    }

    @Test
    public void exportIgnoresNonStandardPolicyRef() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            TransactedDefinition transacted = new TransactedDefinition();
            transacted.setRef("myPolicy");
            assertFalse(TransactedDownloader.bindExportPropagationPolicy(context, transacted));
            assertNull(context.getRegistry().lookupByName("myPolicy"));
        }
    }

    @Test
    public void nonExportContextIsNotMarkedAsExport() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            assertFalse(TransactedDownloader.isExport(context));
        }
    }

    @Test
    public void kameletMainExportAllowsPropagationRefWhileSubsequentRunStillFails() throws Exception {
        // Because ProcessorReifier registers TransactedDefinition statically for the JVM, verify that exporting in
        // one KameletMain does not leak the export behavior into a subsequent non-export KameletMain
        KameletMain exportMain = new KameletMain("camel.jbang");
        exportMain.setDownload(false);
        exportMain.setSilent(true);
        exportMain.addInitialProperty("camel.jbang.export", "true");
        exportMain.configure().addRoutesBuilder(transactedWithRef("PROPAGATION_REQUIRED"));
        try {
            exportMain.start();
            assertNotNull(exportMain.getCamelContext().getRegistry().lookupByName("PROPAGATION_REQUIRED"));
        } finally {
            exportMain.stop();
        }

        KameletMain runMain = new KameletMain("camel.jbang");
        runMain.setDownload(false);
        runMain.setSilent(true);
        runMain.configure().addRoutesBuilder(transactedWithRef("PROPAGATION_REQUIRED"));
        try {
            Exception e = assertThrows(Exception.class, runMain::start);
            NoSuchBeanException cause = ObjectHelper.getException(NoSuchBeanException.class, e);
            assertNotNull(cause, "Expected NoSuchBeanException in cause chain of " + e);
            assertEquals("PROPAGATION_REQUIRED", cause.getName());
        } finally {
            runMain.stop();
        }
    }

    private static RouteBuilder transactedWithRef(String ref) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:orders").routeId("orders")
                        .transacted(ref)
                        .to("mock:stored");
            }
        };
    }

    private static RouteBuilder orders() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:orders").routeId("orders")
                        .transacted()
                        .to("mock:stored");
            }
        };
    }

    private static final class CountingPolicy implements TransactedPolicy {

        private int wrapped;

        @Override
        public void beforeWrap(Route route, NamedNode definition) {
        }

        @Override
        public Processor wrap(Route route, Processor processor) {
            wrapped++;
            return processor;
        }
    }
}
