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

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.component.properties.BooleanPropertiesFunction;
import org.apache.camel.component.properties.DefaultPropertiesFunctionResolver;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.support.service.ServiceHelper;

/**
 * Auto downloaded needed JARs when resolving properties functions.
 */
public class DependencyDownloaderPropertiesFunctionResolver extends DefaultPropertiesFunctionResolver {

    /**
     * The JAR of each properties function of a component: the function of a JAR that is not on the classpath is not
     * found, and its placeholder is read as a property with a default value, such as {@code {{sql:dbPassword}}} as the
     * property sql with the default value dbPassword (CAMEL-28296). The bean function is in camel-bean, which is always
     * there, and spring-config needs Spring Cloud Config.
     */
    static final Map<String, String> FUNCTION_ARTIFACTS = Map.ofEntries(
            Map.entry("base64", "camel-base64"),
            Map.entry("configmap", "camel-kubernetes"),
            Map.entry("configmap-binary", "camel-kubernetes"),
            Map.entry("secret", "camel-kubernetes"),
            Map.entry("secret-binary", "camel-kubernetes"),
            Map.entry("aws", "camel-aws-secrets-manager"),
            Map.entry("aws-parameterstore", "camel-aws-parameter-store"),
            Map.entry("azure", "camel-azure-key-vault"),
            Map.entry("gcp", "camel-google-secret-manager"),
            Map.entry("hashicorp", "camel-hashicorp-vault"),
            Map.entry("cyberark", "camel-cyberark-vault"),
            Map.entry("ibm", "camel-ibm-secrets-manager"),
            Map.entry("sql", "camel-sql"));

    private final boolean export;
    private final boolean transform;

    public DependencyDownloaderPropertiesFunctionResolver(CamelContext camelContext, boolean export, boolean transform) {
        super();
        setCamelContext(camelContext);
        this.export = export;
        this.transform = transform;
    }

    @Override
    public PropertiesFunction resolvePropertiesFunction(String name) {
        PropertiesFunction answer = null;

        if (transform) {
            if ("boolean".equals(name)) {
                // ensure boolean function can fallback and return a value as we just want to transform
                answer = new ExportBooleanFunction();
                CamelContextAware.trySetCamelContext(answer, getCamelContext());
                ServiceHelper.startService(answer);
                addPropertiesFunction(answer);
            } else {
                // use a dummy function as we are transforming route
                answer = new TransformDummyFunction(name);
                addPropertiesFunction(answer);
            }
        } else {
            // for both run and export we must auto-download the JAR that backs the properties
            // function (e.g. camel-kubernetes for secret/configmap) so the function can be resolved;
            // otherwise the placeholder is silently parsed as a key with a default value (CAMEL-24776)
            downloadPropertiesFunctionDependency(name);
        }

        if (answer == null) {
            answer = super.resolvePropertiesFunction(name);
        }
        if (answer != null && export) {
            answer = new ExportPropertiesFunction(answer);
        }
        return answer;
    }

    private void downloadPropertiesFunctionDependency(String name) {
        String artifactId = FUNCTION_ARTIFACTS.get(name);
        DependencyDownloader downloader = getCamelContext().hasService(DependencyDownloader.class);
        if (artifactId != null && downloader != null
                && !downloader.alreadyOnClasspath("org.apache.camel", artifactId, getCamelContext().getVersion())) {
            downloader.downloadDependency("org.apache.camel", artifactId, getCamelContext().getVersion());
        }
    }

    private static class ExportBooleanFunction extends BooleanPropertiesFunction {

        @Override
        public String apply(String remainder) {
            try {
                return super.apply(remainder);
            } catch (Exception e) {
                return "true";
            }
        }
    }

    private static class TransformDummyFunction implements PropertiesFunction {

        private final String name;

        public TransformDummyFunction(String name) {
            this.name = name;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String apply(String remainder) {
            return remainder == null || remainder.isBlank() ? "dummy" : remainder;
        }
    }

    private static class ExportPropertiesFunction implements PropertiesFunction {

        private final PropertiesFunction delegate;

        private ExportPropertiesFunction(PropertiesFunction delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean lookupFirst(String remainder) {
            try {
                return delegate.lookupFirst(remainder);
            } catch (Exception e) {
                // ignore
            }
            return false;
        }

        @Override
        public String apply(String remainder) {
            try {
                return delegate.apply(remainder);
            } catch (Exception e) {
                // ignore
            }
            return null;
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public boolean optional(String remainder) {
            return true;
        }
    }

}
