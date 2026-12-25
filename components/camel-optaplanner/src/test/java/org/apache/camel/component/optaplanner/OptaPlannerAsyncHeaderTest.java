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
package org.apache.camel.component.optaplanner;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.optaplanner.examples.cloudbalancing.domain.CloudBalance;
import org.optaplanner.examples.cloudbalancing.persistence.CloudBalancingGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The CamelOptaPlannerIsAsync header on an endpoint without async, and the CamelOptaPlannerProblemId header to solve
 * several problems at the same time on one endpoint.
 */
public class OptaPlannerAsyncHeaderTest extends CamelTestSupport {

    private static final String CONFIG_FILE = "org/apache/camel/component/optaplanner/solverConfigQuick.xml";

    @Test
    public void testAsyncHeaderOnSyncEndpoint() {
        CloudBalance planningProblem = new CloudBalancingGenerator(true).createCloudBalance(4, 12);

        CloudBalance bestSolution = template.requestBodyAndHeader("direct:sync", planningProblem,
                OptaPlannerConstants.IS_ASYNC, true, CloudBalance.class);

        assertSolved(bestSolution);
    }

    @Test
    public void testProblemIdHeaderSolvesProblemsAtTheSameTime() throws Exception {
        CloudBalancingGenerator generator = new CloudBalancingGenerator(true);
        CloudBalance problem1 = generator.createCloudBalance(4, 12);
        CloudBalance problem2 = generator.createCloudBalance(4, 12);

        // both exchanges are solving at the same time on the thread pool of the endpoint
        CompletableFuture<CloudBalance> solution1 = template.asyncRequestBodyAndHeader("direct:async", problem1,
                OptaPlannerConstants.PROBLEM_ID, 1L, CloudBalance.class);
        CompletableFuture<CloudBalance> solution2 = template.asyncRequestBodyAndHeader("direct:async", problem2,
                OptaPlannerConstants.PROBLEM_ID, 2L, CloudBalance.class);

        assertSolved(solution1.get(30, TimeUnit.SECONDS));
        assertSolved(solution2.get(30, TimeUnit.SECONDS));
    }

    private static void assertSolved(CloudBalance bestSolution) {
        assertNotNull(bestSolution);
        assertEquals(12, bestSolution.getProcessList().size());
        assertNotNull(bestSolution.getScore());
        assertTrue(bestSolution.getScore().isFeasible());
        assertNotNull(bestSolution.getProcessList().get(0).getComputer());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:sync")
                        .to("optaplanner:sync?configFile=" + CONFIG_FILE);

                from("direct:async")
                        .to("optaplanner:async?async=true&configFile=" + CONFIG_FILE);
            }
        };
    }
}
