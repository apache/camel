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

import java.util.Map;
import java.util.Optional;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.engine.DefaultPeriodTaskResolver;
import org.apache.camel.spi.FactoryFinder;
import org.apache.camel.spi.PeriodTaskResolver;
import org.apache.camel.support.ResolverHelper;
import org.apache.camel.util.ObjectHelper;

public class DependencyDownloaderPeriodTaskResolver extends DefaultPeriodTaskResolver {

    /**
     * The JAR of each task that checks a vault for changed secrets. A task whose JAR is not on the classpath is not
     * found, and the refresh is then not started, without an error.
     */
    static final Map<String, String> VAULT_REFRESH_ARTIFACTS = Map.of(
            "aws-secret-refresh", "camel-aws-secrets-manager",
            "azure-secret-refresh", "camel-azure-key-vault",
            "cyberark-secret-refresh", "camel-cyberark-vault",
            "gcp-secret-refresh", "camel-google-secret-manager",
            "hashicorp-secret-refresh", "camel-hashicorp-vault",
            "ibm-secret-refresh", "camel-ibm-secrets-manager",
            "kubernetes-secret-refresh", "camel-kubernetes",
            "kubernetes-configmaps-refresh", "camel-kubernetes",
            "spring-config-refresh", "camel-spring-cloud-config");

    private final DependencyDownloader downloader;
    private final CamelContext camelContext;
    private final String camelVersion;
    private final boolean export;

    public DependencyDownloaderPeriodTaskResolver(FactoryFinder finder, CamelContext camelContext, String camelVersion,
                                                  boolean export) {
        super(finder);
        this.camelContext = camelContext;
        this.camelVersion = camelVersion;
        this.downloader = camelContext.hasService(DependencyDownloader.class);
        this.export = export;
    }

    @Override
    public Optional<Object> newInstance(String key) {
        maybeDownload(key);

        if (export && skip(key)) {
            return Optional.empty();
        }

        Optional<Object> answer = super.newInstance(key);
        if (answer.isEmpty()) {
            // need to use regular factory finder as bootstrap has already marked as a miss
            final FactoryFinder finder
                    = camelContext.getCamelContextExtension().getFactoryFinder(PeriodTaskResolver.RESOURCE_PATH);
            Object obj = ResolverHelper.resolveService(camelContext, finder, key, Object.class).orElse(null);
            return Optional.ofNullable(obj);
        }
        return answer;
    }

    @Override
    public <T> Optional<T> newInstance(String key, Class<T> type) {
        maybeDownload(key);

        if (export && skip(key)) {
            return Optional.empty();
        }

        Optional<T> answer = super.newInstance(key, type);
        if (answer.isEmpty()) {
            // need to use regular factory finder as bootstrap has already marked as a miss
            final FactoryFinder finder
                    = camelContext.getCamelContextExtension().getFactoryFinder(PeriodTaskResolver.RESOURCE_PATH);
            T obj = ResolverHelper.resolveService(camelContext, finder, key, type).orElse(null);
            return Optional.ofNullable(obj);
        }
        return answer;
    }

    private void maybeDownload(String key) {
        String artifactId = VAULT_REFRESH_ARTIFACTS.get(key);
        if (artifactId != null) {
            downloadLoader(artifactId);
        }
    }

    private void downloadLoader(String artifactId) {
        String resolvedCamelVersion = camelContext.getVersion();
        if (ObjectHelper.isEmpty(resolvedCamelVersion)) {
            resolvedCamelVersion = camelVersion;
        }

        if (!downloader.alreadyOnClasspath("org.apache.camel", artifactId, resolvedCamelVersion)) {
            downloader.downloadDependency("org.apache.camel", artifactId, resolvedCamelVersion);
        }
    }

    private boolean skip(String key) {
        // skip all vault refresh during export as they will attempt to connect to remote system
        return VAULT_REFRESH_ARTIFACTS.containsKey(key);
    }

}
