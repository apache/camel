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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.fabric8.kubernetes.client.KubernetesClient;
import org.apache.camel.component.kubernetes.properties.ConfigMapPropertiesFunction;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.PeriodTaskScheduler;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;
import org.apache.camel.vault.KubernetesConfigMapVaultConfiguration;

@DevConsole(name = "kubernetes-configmaps", displayName = "Kubernetes Config Maps",
            description = "Shows the Kubernetes config map properties function: the master URL, whether Camel reloads on config map updates, and the config maps watched for updates")
public class ConfigmapsDevConsole extends AbstractDevConsole {

    public record ConfigMapEntry(@Metadata(description = "A config map name or pattern to watch for updates") String name) {
    }

    public record Response(
            @Metadata(description = "The master URL of the Kubernetes client of the configmap properties function (only present when known)") String masterUrl,
            @Metadata(description = "Always OAuth Token when masterUrl is present; it does not tell how the client authenticates") String login,
            @Metadata(description = "Whether the Kubernetes config map vault configuration reloads Camel when a config map is updated (only present when that configuration exists)") Boolean refreshEnabled,
            @Metadata(description = "When the task that watches the config maps for updates started, in milliseconds since the epoch (only present when it started)") Long startCheckTimestamp,
            @Metadata(description = "The config map names or patterns to watch for updates, from the Kubernetes config map vault configuration, sorted") List<ConfigMapEntry> configmaps) {
    }

    private ConfigMapPropertiesFunction propertiesFunction;
    private ConfigmapsReloadTriggerTask cmRefreshTask;

    public ConfigmapsDevConsole() {
        super("camel", "kubernetes-configmaps", "Kubernetes Config Maps",
              "Shows the Kubernetes config map properties function: the master URL, whether Camel reloads on config map updates, and the config maps watched for updates");
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (getCamelContext().getPropertiesComponent().hasPropertiesFunction("configmap")) {
            PropertiesFunction pf = getCamelContext().getPropertiesComponent().getPropertiesFunction("configmap");
            if (pf instanceof ConfigMapPropertiesFunction configmappropertiesfunction) {
                propertiesFunction = configmappropertiesfunction;
            }
        }
        KubernetesConfigMapVaultConfiguration kubernetes
                = getCamelContext().getVaultConfiguration().getKubernetesConfigMapVaultConfiguration();
        if (kubernetes != null && kubernetes.isRefreshEnabled()) {
            PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(getCamelContext());
            cmRefreshTask = scheduler.getTaskByType(ConfigmapsReloadTriggerTask.class);
        }
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        if (propertiesFunction != null) {
            sb.append("Kubernetes Config maps Cluster:");
            KubernetesClient client = propertiesFunction.getClient();
            if (client != null && client.getMasterUrl() != null) {
                sb.append(String.format("%n    Master Url: %s", client.getMasterUrl().toString()));
                sb.append("\n    Login: OAuth Token");
            }
            KubernetesConfigMapVaultConfiguration kubernetes
                    = getCamelContext().getVaultConfiguration().getKubernetesConfigMapVaultConfiguration();
            if (kubernetes != null) {
                sb.append(String.format("%n    Refresh Enabled: %s", kubernetes.isRefreshEnabled()));
            }
            if (cmRefreshTask != null) {
                Instant start = cmRefreshTask.getStartingTime();
                String s = start != null ? TimeUtils.printSince(start.toEpochMilli()) : "none";
                sb.append(String.format("%n    Running Since: %s", s));
            }
            List<String> sorted = new ArrayList<>();
            if (kubernetes != null) {
                sb.append("\n\nConfig maps in use:");

                if (kubernetes.getConfigmaps() != null && !kubernetes.getConfigmaps().isEmpty()) {
                    sorted = new ArrayList<>(List.of(kubernetes.getConfigmaps().split(",")));
                    Collections.sort(sorted);
                }
            }

            for (String sec : sorted) {
                sb.append(String.format("%n    %s", sec));
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String masterUrl = null;
        String login = null;
        if (propertiesFunction != null) {
            KubernetesClient client = propertiesFunction.getClient();
            if (client != null && client.getMasterUrl() != null) {
                masterUrl = client.getMasterUrl().toString();
                login = "OAuth Token";
            }
        }

        KubernetesConfigMapVaultConfiguration kubernetes
                = getCamelContext().getVaultConfiguration().getKubernetesConfigMapVaultConfiguration();
        Boolean refreshEnabled = kubernetes != null ? kubernetes.isRefreshEnabled() : null;

        Long startCheckTimestamp = null;
        if (cmRefreshTask != null) {
            Instant start = cmRefreshTask.getStartingTime();
            if (start != null) {
                startCheckTimestamp = start.toEpochMilli();
            }
        }

        List<String> sorted = new ArrayList<>();
        if (kubernetes != null && kubernetes.getConfigmaps() != null && !kubernetes.getConfigmaps().isEmpty()) {
            sorted.addAll(List.of(kubernetes.getConfigmaps().split(",")));
            Collections.sort(sorted);
        }

        List<ConfigMapEntry> configmaps = new ArrayList<>();
        for (String sec : sorted) {
            configmaps.add(new ConfigMapEntry(sec));
        }

        Response response = new Response(masterUrl, login, refreshEnabled, startCheckTimestamp, configmaps);
        return JsonRecordSupport.toJsonObject(response);
    }
}
