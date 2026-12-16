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
package org.apache.camel.component.quartz;

import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.spring.junit6.CamelSpringTestSupport;
import org.apache.camel.util.IOHelper;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.support.AbstractXmlApplicationContext;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests a Quartz based cluster setup of two Camel Apps being triggered through with recoverableJob option is true
 * {@link QuartzConsumer}.
 */
public class SpringQuartzConsumerTwoAppsClusteredRecoveryTest {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    @Test
    public void testQuartzPersistentStoreClusteredApp() throws Exception {
        AbstractXmlApplicationContext db = null;
        AbstractXmlApplicationContext app = null;
        AbstractXmlApplicationContext app2 = null;

        try {
            // boot up the database the two apps are going to share inside a clustered quartz setup
            db = newAppContext("SpringQuartzConsumerClusteredAppDatabase.xml");

            // now launch the first clustered app which will acquire the quartz database lock and become the master
            app = newAppContext("SpringQuartzConsumerRecoveryClusteredAppOne.xml");
            CamelContext camel = app.getBean("camelContext-" + getClass().getSimpleName(), CamelContext.class);
            camel.getShutdownStrategy().setTimeout(2);
            app.start();

            // wait for the first app to process the job and crash mid-flight via MyProcessor
            final AbstractXmlApplicationContext appOne = app;
            Awaitility.await().atMost(10, TimeUnit.SECONDS).until(() -> !appOne.isActive());

            log.warn("Crashed...");
            log.warn("Crashed...");
            log.warn("Crashed...");

            // launch the second app which will recover the failed in-progress job and take over
            app2 = newAppContext("SpringQuartzConsumerRecoveryClusteredAppTwo.xml");
            app2.start();

            // Quartz only declares app-one failed after its check-in interval plus a fixed 7.5s grace period, so the
            // recovery alone takes most of Awaitility's 10s default; allow enough time on a loaded CI machine
            final AbstractXmlApplicationContext appTwo = app2;
            Awaitility.await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
                CamelContext camel2 = appTwo.getBean("camelContext2-" + getClass().getSimpleName(), CamelContext.class);

                MockEndpoint mock2 = camel2.getEndpoint("mock:result", MockEndpoint.class);
                mock2.expectedMinimumMessageCount(2);
                mock2.expectedMessagesMatches(new ClusteringPredicate(false));

                mock2.assertIsSatisfied();

                boolean hasRecoveredMessage = mock2.getReceivedExchanges().stream()
                        .anyMatch(e -> Scheduler.DEFAULT_RECOVERY_GROUP
                                .equals(e.getIn().getHeader(QuartzConstants.TRIGGER_GROUP)));
                assertTrue(hasRecoveredMessage,
                        "Expected at least one recovered message with triggerGroup=" + Scheduler.DEFAULT_RECOVERY_GROUP);
            });
            // inside the logs one can then clearly see how the route of the second app ('app-two') starts consuming:
            // 2013-09-30 11:22:20,349 [main           ] WARN  erTwoAppsClusteredFailoverTest - Crashed...
            // 2013-09-30 11:22:20,349 [main           ] WARN  erTwoAppsClusteredFailoverTest - Crashed...
            // 2013-09-30 11:22:20,349 [main           ] WARN  erTwoAppsClusteredFailoverTest - Crashed...
            // 2013-09-30 11:22:35,340 [_ClusterManager] INFO  LocalDataSourceJobStore        - ClusterManager: detected 1 failed or restarted instances.
            // 2013-09-30 11:22:35,340 [_ClusterManager] INFO  LocalDataSourceJobStore        - ClusterManager: Scanning for instance "app-one"'s failed in-progress jobs.
            // 2013-09-30 11:22:35,369 [eduler_Worker-1] INFO  triggered                      - Exchange[ExchangePattern: InOnly, BodyType: String, Body: clustering PONGS!]
        } finally {
            IOHelper.close(app, app2, db);
        }
    }

    private AbstractXmlApplicationContext newAppContext(String config) {
        return CamelSpringTestSupport.newAppContext(config, getClass());
    }

    private static class ClusteringPredicate implements Predicate {

        private final String expectedPayload;

        ClusteringPredicate(boolean pings) {
            expectedPayload = pings ? "clustering PINGS!" : "clustering PONGS!";
        }

        @Override
        public boolean matches(Exchange exchange) {
            return exchange.getIn().getBody().equals(expectedPayload);
        }

    }

    public static class MyProcessor implements Processor, ApplicationContextAware {
        ApplicationContext applicationContext;

        @Override
        public void process(Exchange exchange) throws Exception {
            // shutdown the application context asynchronously on another thread to simulate a crash
            new Thread(() -> ((AbstractXmlApplicationContext) applicationContext).close(), "app-one-crash").start();
            // block in process() until applicationContext is no longer active so that the exchange
            // remains in-flight and does not complete normally before the context is closed
            while (((AbstractXmlApplicationContext) applicationContext).isActive()) {
                Thread.sleep(100);
            }
        }

        @Override
        public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
            this.applicationContext = applicationContext;
        }

    }

}
