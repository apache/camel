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
package org.apache.camel.component.kubernetes.config_maps.vault;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import io.fabric8.kubernetes.api.model.ConfigMapBuilder;
import io.fabric8.kubernetes.api.model.SecretBuilder;
import io.fabric8.kubernetes.client.NamespacedKubernetesClient;
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient;
import org.apache.camel.component.kubernetes.properties.ConfigMapPropertiesFunction;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnableKubernetesMockClient(crud = true)
public class ConfigmapsDevConsoleTest extends CamelTestSupport {

    NamespacedKubernetesClient client;

    @Test
    public void testConfigmapsConsoleResolves() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("kubernetes-configmaps");
        assertNotNull(con);
        assertEquals("camel", con.getGroup());
        assertEquals("kubernetes-configmaps", con.getId());
    }

    @ParameterizedTest
    @NullAndEmptySource
    public void testJsonWithoutConfiguredNames(String names) throws Exception {
        context.getVaultConfiguration().kubernetesConfigmaps().setConfigmaps(names);
        DevConsole con = startConsole();
        Map<?, ?> out = (Map<?, ?>) con.call(DevConsole.MediaType.JSON);
        assertEquals(List.of(), out.get("configmaps"));
        assertFalse(out.containsKey("masterUrl"));
        assertFalse(out.containsKey("login"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    public void testTextWithoutConfiguredNames(String names) throws Exception {
        context.getVaultConfiguration().kubernetesConfigmaps().setConfigmaps(names);
        DevConsole con = startConsole();
        String out = (String) con.call(DevConsole.MediaType.TEXT);
        assertTrue(out.contains("Config maps in use:"));
        assertFalse(out.contains("Master Url:"));
        assertFalse(out.contains("Login:"));
    }

    @Test
    public void testConfigMapsInUseJson() throws Exception {
        context.getVaultConfiguration().kubernetesConfigmaps().setRefreshEnabled(true);
        context.getVaultConfiguration().kubernetes().setRefreshEnabled(false);
        DevConsole con = startConsoleWithConfigMapsInUse();
        Map<?, ?> out = (Map<?, ?>) con.call(DevConsole.MediaType.JSON);
        assertEquals(true, out.get("refreshEnabled"));
        assertEquals(List.of(Map.of("name", "alpha"), Map.of("name", "zulu")), out.get("configmaps"));
    }

    @Test
    public void testConfigMapsInUseText() throws Exception {
        DevConsole con = startConsoleWithConfigMapsInUse();
        String out = (String) con.call(DevConsole.MediaType.TEXT);
        int inUse = out.indexOf("Config maps in use:");
        assertTrue(inUse >= 0);
        assertTrue(out.indexOf("alpha") > inUse);
        assertTrue(out.indexOf("zulu") > out.indexOf("alpha"));
        assertFalse(out.contains("unrelated"));
    }

    @Test
    public void testJsonWithoutVaultConfiguration() throws Exception {
        context.getVaultConfiguration().setKubernetesConfigMapVaultConfiguration(null);
        DevConsole con = startConsole();
        Map<?, ?> out = (Map<?, ?>) con.call(DevConsole.MediaType.JSON);
        assertEquals(List.of(), out.get("configmaps"));
        assertFalse(out.containsKey("refreshEnabled"));
    }

    @Test
    public void testTextWithoutVaultConfiguration() throws Exception {
        context.getVaultConfiguration().setKubernetesConfigMapVaultConfiguration(null);
        DevConsole con = startConsole();
        String out = (String) con.call(DevConsole.MediaType.TEXT);
        assertFalse(out.contains("Refresh Enabled:"));
    }

    private DevConsole startConsole() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("camel.kubernetes-config.local-mode", "true");
        context.getPropertiesComponent().setInitialProperties(properties);
        context.getPropertiesComponent().addPropertiesFunction(new ConfigMapPropertiesFunction());
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("kubernetes-configmaps");
        ServiceHelper.startService(con);
        return con;
    }

    /**
     * Starts the console once a configmap placeholder looked up the config map zulu, a configmap-binary placeholder the
     * config map alpha, and a secret placeholder the secret unrelated
     */
    private DevConsole startConsoleWithConfigMapsInUse() throws Exception {
        client.configMaps().resource(new ConfigMapBuilder().withNewMetadata().withName("zulu").endMetadata()
                .addToData("key", "value").build()).create();
        client.configMaps().resource(new ConfigMapBuilder().withNewMetadata().withName("alpha").endMetadata()
                .addToBinaryData("key", Base64.getEncoder().encodeToString("value".getBytes())).build()).create();
        client.secrets().resource(new SecretBuilder().withNewMetadata().withName("unrelated").endMetadata()
                .addToData("key", Base64.getEncoder().encodeToString("value".getBytes())).build()).create();
        // the properties functions use the client of the application
        context.getRegistry().bind("kubernetesClient", client);
        context.resolvePropertyPlaceholders("{{configmap:zulu/key}}");
        context.resolvePropertyPlaceholders("{{configmap-binary:alpha/key}}");
        context.resolvePropertyPlaceholders("{{secret:unrelated/key}}");
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("kubernetes-configmaps");
        ServiceHelper.startService(con);
        return con;
    }
}
