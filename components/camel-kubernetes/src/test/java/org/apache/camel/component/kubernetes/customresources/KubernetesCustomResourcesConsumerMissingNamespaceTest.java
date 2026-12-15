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
package org.apache.camel.component.kubernetes.customresources;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.NamespacedKubernetesClient;
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient;
import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.kubernetes.KubernetesTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests that the custom-resources consumer fails fast with an {@link IllegalArgumentException} when no namespace is
 * specified, instead of silently continuing and calling {@code inNamespace(null)} (CAMEL-27910).
 */
@EnableKubernetesMockClient
public class KubernetesCustomResourcesConsumerMissingNamespaceTest extends KubernetesTestSupport {

    KubernetesMockServer server;
    NamespacedKubernetesClient client;

    @BindToRegistry("kubernetesClient")
    public KubernetesClient getClient() {
        return client;
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void missingNamespaceThrowsIllegalArgumentException() throws Exception {
        // CAMEL-27910: when no namespace is set the consumer task used to log "namespace is not specified"
        // and then call inNamespace(null), potentially looping forever.
        // Now it throws IllegalArgumentException immediately.

        // Build a consumer for an endpoint with no namespace configured
        KubernetesCustomResourcesEndpoint endpoint
                = (KubernetesCustomResourcesEndpoint) context.getEndpoint(
                        "kubernetes-custom-resources:foo"
                                                                          + "?crdName=githubsources.sources.knative.dev"
                                                                          + "&crdGroup=sources.knative.dev"
                                                                          + "&crdScope=Namespaced"
                                                                          + "&crdVersion=v1alpha1"
                                                                          + "&crdPlural=githubsources");
        // namespace is intentionally not set
        KubernetesCustomResourcesConsumer consumer
                = new KubernetesCustomResourcesConsumer(endpoint, e -> {
                });

        KubernetesCustomResourcesConsumer.CustomResourcesConsumerTask task
                = consumer.new CustomResourcesConsumerTask();

        ExecutorService exec = Executors.newSingleThreadExecutor();
        Future<?> future = exec.submit(task);
        exec.shutdown();

        ExecutionException ex = assertThrows(ExecutionException.class, future::get,
                "Expected the task to fail with an exception when namespace is not set");
        assertInstanceOf(IllegalArgumentException.class, ex.getCause(),
                "Root cause must be IllegalArgumentException, got: " + ex.getCause());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
            }
        };
    }
}
