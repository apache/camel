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

import java.util.LinkedHashSet;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Processor;
import org.apache.camel.model.CircuitBreakerDefinition;
import org.apache.camel.model.FaultToleranceConfigurationDefinition;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.Resilience4jConfigurationDefinition;
import org.apache.camel.reifier.ProcessorReifier;
import org.apache.camel.spi.ProcessorFactory;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.PluginHelper;

/**
 * When using circuit breakers then we need to download the runtime implementation
 */
public final class CircuitBreakerDownloader {

    private static final String RESILIENCE4J = "camel-resilience4j";
    private static final String FAULT_TOLERANCE = "camel-microprofile-fault-tolerance";
    // not null, as a route needs at least one processor
    private static final Processor NOOP = exchange -> {
    };

    private CircuitBreakerDownloader() {
    }

    public static void registerDownloadReifiers() {
        ProcessorReifier.registerReifier(CircuitBreakerDefinition.class,
                (route, processorDefinition) -> {
                    if (processorDefinition instanceof CircuitBreakerDefinition) {
                        CircuitBreakerDefinition cb = (CircuitBreakerDefinition) processorDefinition;
                        DependencyDownloader downloader = route.getCamelContext().hasService(DependencyDownloader.class);
                        if (downloader != null) {
                            Set<String> artifactIds = implementations(route.getCamelContext(), cb);
                            if (artifactIds.isEmpty() && !isModelOnly(route.getCamelContext())) {
                                // the configuration is not found: the implementation fails with the name of it
                                artifactIds = Set.of(RESILIENCE4J);
                            }
                            for (String artifactId : artifactIds) {
                                downloader.downloadDependency("org.apache.camel", artifactId,
                                        route.getCamelContext().getVersion());
                            }
                        }
                        // circuit breakers uses a processor factory (which supports using downloaded JARs)
                        return new ProcessorReifier<>(route, cb) {
                            @Override
                            public Processor createProcessor() throws Exception {
                                boolean modelOnly = isModelOnly(getCamelContext());
                                if (modelOnly && implementations(getCamelContext(), cb).isEmpty()) {
                                    // the configuration can be a bean that only the exported application has
                                    return NOOP;
                                }
                                final ProcessorFactory processorFactory
                                        = PluginHelper.getProcessorFactory(getCamelContext());
                                Processor answer
                                        = processorFactory != null ? processorFactory.createProcessor(route, cb) : null;
                                if (answer == null) {
                                    if (modelOnly) {
                                        return NOOP;
                                    }
                                    // without a processor the route would silently skip the steps of the circuit breaker
                                    throw new IllegalStateException(
                                            "Cannot find camel-resilience4j or camel-microprofile-fault-tolerance on the classpath.");
                                }
                                return answer;
                            }
                        };
                    }
                    return null;
                });
    }

    /**
     * The artifacts that implement the circuit breaker: of its own configuration, and of the configuration that it
     * refers to by name, which is in the model or a bean in the registry. This is empty when that configuration is not
     * found. Resilience4j is the default without any configuration.
     */
    static Set<String> implementations(CamelContext camelContext, CircuitBreakerDefinition cb) {
        Set<String> answer = new LinkedHashSet<>();
        if (cb.getResilience4jConfiguration() != null) {
            answer.add(RESILIENCE4J);
        }
        if (cb.getFaultToleranceConfiguration() != null) {
            answer.add(FAULT_TOLERANCE);
        }
        if (cb.getConfiguration() != null) {
            String id = camelContext.resolvePropertyPlaceholders(cb.getConfiguration());
            ModelCamelContext model = (ModelCamelContext) camelContext;
            Registry registry = camelContext.getRegistry();
            if (model.getResilience4jConfiguration(id) != null
                    || registry.lookupByNameAndType(id, Resilience4jConfigurationDefinition.class) != null) {
                answer.add(RESILIENCE4J);
            }
            if (model.getFaultToleranceConfiguration(id) != null
                    || registry.lookupByNameAndType(id, FaultToleranceConfigurationDefinition.class) != null) {
                answer.add(FAULT_TOLERANCE);
            }
        }
        if (answer.isEmpty() && cb.getConfiguration() == null) {
            answer.add(RESILIENCE4J);
        }
        return answer;
    }

    /**
     * Whether the routes are only loaded for their model, to export or transform them.
     */
    private static boolean isModelOnly(CamelContext camelContext) {
        return TransactedDownloader.isExport(camelContext)
                || "true".equals(camelContext.getGlobalOption(ProcessorReifier.DISABLE_BEAN_OR_PROCESS_PROCESSORS));
    }

}
