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
package org.apache.camel.dsl.jbang.core.commands.kubernetes.traits;

import java.util.Arrays;
import java.util.Map;
import java.util.Properties;

import org.apache.camel.dsl.jbang.core.commands.kubernetes.KubernetesHelper;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.model.Traits;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class TraitHelperTest {

    @Test
    public void mergeTraitsTest() {
        String[] defaultGroup = new String[] {
                "container.port=8080",
                "container.port-name=custom",
                "container.service-port-name=custom-port",
                "container.service-port=8443" };
        String[] overridesGroup = new String[] {
                "container.port=80",
                "container.service-port=443",
                "container.image-pull-policy=IfNotPresent" };
        String[] result = TraitHelper.mergeTraits(overridesGroup, defaultGroup);
        Assertions.assertNotNull(result);
        Assertions.assertEquals(5, result.length);
        Assertions.assertEquals("container.port=80", result[0]);
        Assertions.assertEquals("container.service-port-name=custom-port", result[4]);

        String[] resultEmptyDefault = TraitHelper.mergeTraits(overridesGroup, new String[0]);
        Assertions.assertNotNull(resultEmptyDefault);
        Assertions.assertEquals(3, resultEmptyDefault.length);
        Assertions.assertArrayEquals(overridesGroup, resultEmptyDefault);

        String[] resultNull = TraitHelper.mergeTraits();
        Assertions.assertNotNull(resultNull);
    }

    @Test
    public void extractTraitsFromAnnotationsTest() {
        String[] annotations = new String[] {
                "trait.camel.apache.org/container.port=8080",
                "trait.camel.apache.org/container.port-name=custom",
                "camel.apache.org/name=MyRoute" };
        String[] result = TraitHelper.extractTraitsFromAnnotations(annotations);
        Assertions.assertNotNull(result);
        Assertions.assertEquals(2, result.length);
        Assertions.assertEquals("container.port-name=custom", result[1]);

        String[] resultEmpty = TraitHelper.extractTraitsFromAnnotations(new String[0]);
        Assertions.assertNotNull(resultEmpty);

        String[] resultNull = TraitHelper.extractTraitsFromAnnotations(null);
        Assertions.assertNotNull(resultNull);
    }

    @Test
    public void extractTraitsFromPropertiesTest() {
        Properties properties = new Properties();
        properties.setProperty("camel.jbang.trait.container.port", "8080");
        properties.setProperty("camel.jbang.trait.container.port-name", "custom");
        properties.setProperty("camel.jbang.trait.environment.FOO", "my value");
        properties.setProperty("camel.jbang.name", "MyRoute");
        String[] result = TraitHelper.extractTraitsFromProperties(properties);
        Assertions.assertNotNull(result);
        Assertions.assertEquals(3, result.length);
        Assertions.assertTrue(Arrays.asList(result).contains("container.port-name=custom"));
        Assertions.assertTrue(Arrays.asList(result).contains("environment.FOO=my value"));

        String[] resultEmpty = TraitHelper.extractTraitsFromProperties(new Properties());
        Assertions.assertNotNull(resultEmpty);

        String[] resultNull = TraitHelper.extractTraitsFromProperties(null);
        Assertions.assertNotNull(resultNull);
    }

    @Test
    public void parseTraitsTest() {
        String[] traits = new String[] {
                "my-prop=my-val",
                "custom.property=custom",
                "container.port=8080",
                "container.port-name=custom" };
        Traits traitsSpec = TraitHelper.parseTraits(traits);
        Assertions.assertNotNull(traitsSpec);
        Assertions.assertEquals(8080L, traitsSpec.getContainer().getPort());
        // not a trait: skipped, as the application properties are parsed with the traits (CAMEL-28923: no addons)
        Assertions.assertFalse(KubernetesHelper.toJsonMap(traitsSpec).containsKey("custom"));

        Traits traitsSpecEmpty = TraitHelper.parseTraits(new String[0]);
        Assertions.assertNotNull(traitsSpecEmpty);

        Traits traitsSpecNull = TraitHelper.parseTraits(null);
        Assertions.assertNotNull(traitsSpecNull);
    }

    @Test
    public void anAnnotationAsKeyValue() {
        // CAMEL-26934: ingress.annotations=k=v was a string where the trait takes a map, which exited with 70
        Traits traits = TraitHelper.parseTraits(new String[] { "ingress.annotations=team=ops" });

        Assertions.assertEquals(Map.of("team", "ops"), traits.getIngress().getAnnotations());
    }

    @Test
    public void anAnnotationAsItsOwnKey() {
        // the form of the docs, with a key that has dots in it
        Traits traits = TraitHelper.parseTraits(new String[] {
                "route.annotations.'haproxy.router.openshift.io/balance'=roundrobin", "route.annotations=team=ops" });

        Assertions.assertEquals(Map.of("haproxy.router.openshift.io/balance", "roundrobin", "team", "ops"),
                traits.getRoute().getAnnotations());
    }

    @Test
    public void aCronScheduleWithACommaIsOneValue() {
        // CAMEL-26934: the schedule was split at the comma into a list, which failed with a Jackson error (exit 70)
        Traits traits = TraitHelper.parseTraits(new String[] { "cronjob.schedule=0 1,13 * * *" });

        Assertions.assertEquals("0 1,13 * * *", traits.getCronjob().getSchedule());
    }

    @Test
    public void aQuotedValueWithACommaIsOneValue() {
        Traits traits = TraitHelper.parseTraits(new String[] { "cronjob.timezone=\"Europe/Paris,Europe/Rome\"" });

        Assertions.assertEquals("Europe/Paris,Europe/Rome", traits.getCronjob().getTimezone());
    }

    @Test
    public void theTraitOptionsAreOptionsOfATrait() {
        Assertions.assertNull(TraitHelper.traitsError("--trait ", null));
        Assertions.assertNull(TraitHelper.traitsError("--trait ", new String[] {
                "container.port=8080", "container.request-cpu=0.5", "container.requestCPU=0.5", "container.REQUEST-CPU=0.5",
                "knative-service.class=hpa.autoscaling.knative.dev", "ingress.annotations=team=ops",
                "route.annotations.'haproxy.router.openshift.io/balance'=roundrobin", "route.tls-ca-certificate=file:/ca.crt",
                "cronjob.enabled=true", "environment.vars=A=1" }));
    }

    @Test
    public void aRemovedTraitOptionIsAnError() {
        // CAMEL-28923: options of Camel K that no trait applied, which were ignored
        for (String expression : new String[] {
                "container.allow-privilege-escalation=false", "container.auto=true", "container.capabilities-add=NET_ADMIN",
                "container.capabilities-drop=ALL", "container.expose=true", "container.run-as-non-root=true",
                "container.run-as-user=1000", "container.seccomp-profile-type=RuntimeDefault",
                "route.tls-key-secret=s", "route.tls-certificate-secret=s", "route.tls-ca-certificate-secret=s",
                "route.tls-destination-ca-certificate-secret=s", "mount.empty-dirs=tmp:/tmp", "mount.hot-reload=true",
                "mount.scan-kamelets-implicit-label-secrets=false", "mount.enabled=true", "knative.config={}",
                "knative.auto=true", "knative-service.auto=true", "ingress.auto=true", "service.auto=true",
                "camel.enabled=true", "openapi.enabled=true" }) {
            String error = TraitHelper.traitsError("--trait ", new String[] { "container.port=8080", expression });
            Assertions.assertNotNull(error, expression);
            String trait = expression.substring(0, expression.indexOf('.'));
            String option = expression.substring(expression.indexOf('.') + 1, expression.indexOf('='));
            Assertions.assertEquals(
                    "Unknown option %s of the %s trait in --trait %s (camel kubernetes traits %s lists its options)"
                            .formatted(option, trait, expression, trait),
                    error);
        }
    }

    @Test
    public void anUnknownTraitIsAnError() {
        Assertions.assertEquals("Unknown trait service-binding in camel.jbang.trait.service-binding.services=a:b:c"
                                + " (camel kubernetes traits lists the traits)",
                TraitHelper.traitsError("camel.jbang.trait.", new String[] { "service-binding.services=a:b:c" }));
        Assertions.assertTrue(TraitHelper.traitsError("--trait ", new String[] { "addons.foo=bar" })
                .startsWith("Unknown trait addons"));
    }

    @Test
    public void anExpressionWithoutOptionOrValueIsAnError() {
        for (String expression : new String[] { "container", "container.port", "container.=1", ".port=1", "my-key=my-val" }) {
            Assertions.assertEquals("Invalid trait --trait %s: the syntax is <trait>.<option>=<value>".formatted(expression),
                    TraitHelper.traitsError("--trait ", new String[] { expression }), expression);
        }
    }
}
