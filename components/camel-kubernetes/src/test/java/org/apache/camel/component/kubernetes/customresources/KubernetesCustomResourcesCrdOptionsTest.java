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

import java.io.InputStream;
import java.net.URL;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.CatalogCamelContext;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.kubernetes.KubernetesConfiguration;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import static org.apache.camel.component.kubernetes.KubernetesConstants.CUSTOM_RESOURCES_ONLY_OPTIONS;
import static org.apache.camel.component.kubernetes.KubernetesConstants.SCHEME_CUSTOM_RESOURCES;
import static org.apache.camel.component.kubernetes.KubernetesConstants.SCHEME_PODS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The crd options are part of the configuration that all the kubernetes and openshift components share, but only
 * kubernetes-custom-resources uses them, and both its consumer and its producer do (the producer prefers them over the
 * matching CamelKubernetesCRD* headers). The catalog must therefore list them as common options of
 * kubernetes-custom-resources, so that tools accept them on a producer endpoint, and must not list them for the other
 * components, where they do nothing (CAMEL-28267).
 */
class KubernetesCustomResourcesCrdOptionsTest extends CamelTestSupport {

    private static final List<String> CRD_OPTIONS = Arrays.asList(CUSTOM_RESOURCES_ONLY_OPTIONS.split(","));

    @Test
    void crdOptionsAreCommonOptionsOfCustomResources() throws Exception {
        JsonObject properties = parameters(SCHEME_CUSTOM_RESOURCES);

        for (String name : CRD_OPTIONS) {
            JsonObject option = (JsonObject) properties.get(name);
            assertNotNull(option, name + " must be an option of " + SCHEME_CUSTOM_RESOURCES);
            assertEquals("common", option.getString("group"), name + " is used by the consumer and the producer");
        }
    }

    @Test
    void excludedOptionsAreAllTheCrdOptions() throws Exception {
        // the other endpoints exclude the options of this list: a new crd option of KubernetesConfiguration that is
        // missing from it would show up on all of them
        Set<String> crdOptionsOfCustomResources = parameters(SCHEME_CUSTOM_RESOURCES).keySet().stream()
                .filter(name -> name.startsWith("crd"))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(crdOptionsOfCustomResources, new TreeSet<>(CRD_OPTIONS));
    }

    @ParameterizedTest
    @MethodSource("otherSchemes")
    void crdOptionsAreNotOptionsOfTheOtherComponents(String scheme) throws Exception {
        JsonObject properties = parameters(scheme);

        // the shared options are still there, so the schema of the right component was read
        assertNotNull(properties.get("namespace"), scheme);
        for (String name : CRD_OPTIONS) {
            assertNull(properties.get(name), name + " has no effect on " + scheme);
        }
    }

    @Test
    void crdOptionsBindOnCustomResources() {
        // the producer reads these options before the matching CamelKubernetesCRD* headers, so
        // kubernetes-custom-resources must keep binding them
        KubernetesCustomResourcesEndpoint endpoint = context.getEndpoint(SCHEME_CUSTOM_RESOURCES
                                                                         + ":local?operation=listCustomResources&namespace=ns"
                                                                         + "&crdName=githubsources.sources.knative.dev"
                                                                         + "&crdGroup=sources.knative.dev&crdScope=Namespaced"
                                                                         + "&crdVersion=v1alpha1&crdPlural=githubsources",
                KubernetesCustomResourcesEndpoint.class);
        KubernetesConfiguration configuration = endpoint.getConfiguration();

        assertEquals("githubsources.sources.knative.dev", configuration.getCrdName());
        assertEquals("sources.knative.dev", configuration.getCrdGroup());
        assertEquals("Namespaced", configuration.getCrdScope());
        assertEquals("v1alpha1", configuration.getCrdVersion());
        assertEquals("githubsources", configuration.getCrdPlural());
    }

    @Test
    void crdOptionsAreUnknownParametersOfTheOtherComponents() {
        // they have no effect there, so a route that sets them fails instead of ignoring them
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint(SCHEME_PODS + ":local?namespace=ns&crdName=githubsources.sources.knative.dev"));

        assertTrue(e.getMessage().contains("Unknown parameters"), e.getMessage());
        assertTrue(e.getMessage().contains("crdName"), e.getMessage());
    }

    /**
     * All the components of camel-kubernetes but kubernetes-custom-resources, as the build lists them, so that a new
     * endpoint is checked too.
     */
    static Stream<String> otherSchemes() throws Exception {
        for (URL url : Collections.list(KubernetesCustomResourcesCrdOptionsTest.class.getClassLoader()
                .getResources("META-INF/services/org/apache/camel/component.properties"))) {
            Properties properties = new Properties();
            try (InputStream in = url.openStream()) {
                properties.load(in);
            }
            if ("camel-kubernetes".equals(properties.getProperty("artifactId"))) {
                List<String> schemes = Arrays.asList(properties.getProperty("components").split(" "));
                assertTrue(schemes.contains(SCHEME_CUSTOM_RESOURCES), schemes.toString());
                return schemes.stream().filter(scheme -> !SCHEME_CUSTOM_RESOURCES.equals(scheme));
            }
        }
        throw new IllegalStateException("no component.properties of camel-kubernetes on the classpath");
    }

    private JsonObject parameters(String scheme) throws Exception {
        String json = ((CatalogCamelContext) context).getComponentParameterJsonSchema(scheme);
        assertNotNull(json, "no JSON schema for " + scheme);
        return (JsonObject) ((JsonObject) Jsoner.deserialize(json)).get("properties");
    }
}
