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

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.optaplanner.examples.cloudbalancing.domain.CloudBalance;
import org.optaplanner.examples.cloudbalancing.persistence.CloudBalancingGenerator;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The solver config of the configFile is loaded with the application context class loader of the CamelContext, not with
 * the thread context class loader.
 */
public class OptaPlannerApplicationClassLoaderTest extends CamelTestSupport {

    private static final String CONFIG_FILE = "camel27841/solverConfig.xml";

    @TempDir
    Path tempDir;

    @Test
    public void testConfigFileFromApplicationContextClassLoader() throws Exception {
        Path config = tempDir.resolve(CONFIG_FILE);
        Files.createDirectories(config.getParent());
        try (InputStream is = getClass().getResourceAsStream("solverConfigQuick.xml")) {
            Files.copy(is, config);
        }
        // the thread context class loader of this thread does not see the solver config
        assertNull(Thread.currentThread().getContextClassLoader().getResource(CONFIG_FILE));

        try (URLClassLoader classLoader
                = new URLClassLoader(new URL[] { tempDir.toUri().toURL() }, getClass().getClassLoader())) {
            context.setApplicationContextClassLoader(classLoader);

            CloudBalance planningProblem = new CloudBalancingGenerator(true).createCloudBalance(4, 12);
            CloudBalance bestSolution = template.requestBody("direct:in", planningProblem, CloudBalance.class);

            assertNotNull(bestSolution.getScore());
            assertTrue(bestSolution.getScore().isFeasible());
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:in")
                        .to("optaplanner:myName?configFile=" + CONFIG_FILE);
            }
        };
    }
}
