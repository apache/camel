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
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.client.KubernetesClient;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.component.kubernetes.KubernetesInformerLoop;
import org.apache.camel.component.kubernetes.properties.ConfigMapBinaryPropertiesFunction;
import org.apache.camel.component.kubernetes.properties.ConfigMapPropertiesFunction;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PeriodicTask("kubernetes-configmaps-refresh")
public class ConfigmapsReloadTriggerTask extends ServiceSupport implements CamelContextAware, Runnable {

    private CamelContext camelContext;
    @Metadata(defaultValue = "true",
              description = "Whether to reload the CamelContext when a watched config map is updated")
    private boolean reloadEnabled = true;
    private String configmaps;
    private KubernetesClient kubernetesClient;
    private ConfigMapPropertiesFunction propertiesFunction;
    private volatile Instant startingTime;
    private volatile KubernetesInformerLoop<ConfigMap> informerLoop;

    private static final Logger LOG = LoggerFactory.getLogger(ConfigmapsReloadTriggerTask.class);

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public boolean isReloadEnabled() {
        return reloadEnabled;
    }

    public void setReloadEnabled(boolean reloadEnabled) {
        this.reloadEnabled = reloadEnabled;
    }

    /**
     * The time when this task started to watch the config maps for updates
     */
    public Instant getStartingTime() {
        return startingTime;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // the config map properties function, whose Kubernetes client watches the config maps (matchSecret reads the
        // config maps in use when a config map is updated)
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        PropertiesFunction pf = pc.getPropertiesFunction("configmap");
        if (pf instanceof ConfigMapPropertiesFunction configmappropertiesfunction) {
            propertiesFunction = configmappropertiesfunction;
            LOG.info("Auto-detecting configmaps from properties-function: {}", pf.getName());
        }
        // specific config maps
        configmaps = camelContext.getVaultConfiguration().kubernetesConfigmaps().getConfigmaps();
        if (ObjectHelper.isEmpty(configmaps) && propertiesFunction == null) {
            throw new IllegalArgumentException("Configmaps must be configured on Kubernetes configmaps vault configuration");
        }

        kubernetesClient = propertiesFunction.getClient();
        informerLoop = new KubernetesInformerLoop<>(
                this, "ConfigMaps", ConfigMap.class, kubernetesClient.configMaps().inNamespace(kubernetesClient.getNamespace()),
                kubernetesClient.getKubernetesSerialization(), this::matchSecret, this::onUpdate);
    }

    @Override
    protected void doShutdown() throws Exception {
        super.doShutdown();

        if (kubernetesClient != null && !propertiesFunction.isAutowiredClient()) {
            try {
                kubernetesClient.close();
            } catch (Exception e) {
                // ignore
            }
            kubernetesClient = null;
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        // ends the watch, or the wait before the next watch, of the thread that runs this task
        KubernetesInformerLoop<ConfigMap> loop = informerLoop;
        if (loop != null) {
            loop.stop();
        }
    }

    /**
     * Watches the config maps until this task is stopped, with an informer that lists them again when the Kubernetes
     * client closes its watch (for example with 410 Gone, when the resource version of the watch is too old), so an
     * update made while the config maps were not watched is not missed. See {@link KubernetesInformerLoop}.
     */
    @Override
    public void run() {
        startingTime = Instant.now();
        informerLoop.run();
    }

    private void onUpdate(ConfigMap configMap) {
        if (isReloadEnabled()) {
            LOG.info("Update for Kubernetes Configmaps: {} detected, triggering CamelContext reload",
                    configMap.getMetadata().getName());
            ContextReloadStrategy reload = camelContext.hasService(ContextReloadStrategy.class);
            if (reload != null) {
                // trigger reload
                reload.onReload(this);
            }
        }
    }

    protected boolean matchSecret(String name) {
        // a config map that a placeholder looked up is matched by its name, not as a pattern that other names contain
        if (configMapsInUse(camelContext).contains(name)) {
            LOG.trace("Matching configmap id: {} in use -> true", name);
            return true;
        }

        Set<String> set = new HashSet<>();
        if (configmaps != null) {
            for (String entry : configmaps.split(",")) {
                if (!entry.isBlank()) {
                    set.add(entry.trim());
                }
            }
        }

        for (String part : set) {
            boolean result = name.contains(part) || PatternHelper.matchPattern(name, part);
            LOG.trace("Matching configmap id: {}={} -> {}", name, part, result);
            if (result) {
                return true;
            }
        }

        return false;
    }

    /**
     * The names of the config maps in use, sorted: the ones that the configmap and configmap-binary properties
     * functions looked up with the Kubernetes client
     */
    static Set<String> configMapsInUse(CamelContext camelContext) {
        Set<String> answer = new TreeSet<>();
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        // only a function that is there already, as getPropertiesFunction creates a missing one
        if (pc.hasPropertiesFunction("configmap")
                && pc.getPropertiesFunction("configmap") instanceof ConfigMapPropertiesFunction function) {
            answer.addAll(function.getConfigMaps());
        }
        if (pc.hasPropertiesFunction("configmap-binary")
                && pc.getPropertiesFunction("configmap-binary") instanceof ConfigMapBinaryPropertiesFunction function) {
            answer.addAll(function.getConfigMaps());
        }
        return answer;
    }
}
