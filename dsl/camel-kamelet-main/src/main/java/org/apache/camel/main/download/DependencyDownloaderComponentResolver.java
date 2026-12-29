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

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Component;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.component.stub.StubComponent;
import org.apache.camel.impl.engine.DefaultComponentResolver;
import org.apache.camel.main.util.SuggestSimilarHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.OtherModel;

/**
 * Auto downloaded needed JARs when resolving components.
 */
public final class DependencyDownloaderComponentResolver extends DefaultComponentResolver {

    private static final String[] ACCEPTED_STUB_NAMES = {
            "stub", "bean", "class", "direct", "kamelet", "log", "platform-http", "rest", "seda"
    };

    private static final String[] ACCEPTED_TRANSFORM_NAMES = {
            "stub", "direct", "log", "seda"
    };

    /**
     * A class that a component needs, from a library that is not a dependency of the component, by component name. The
     * class is resolved through the class resolver when the component is resolved, which downloads its library from the
     * third-party known dependencies (known-third-party-libraries.properties) in the version Camel manages. As the
     * download is recorded, camel export adds the library to the exported project too.
     * <p/>
     * The JDBC drivers of the Debezium connectors that their license keeps out of the component are here (CAMEL-27447):
     * Debezium loads the driver itself with Class.forName, which does not go through the class resolver.
     */
    private static final Map<String, String> NEEDED_CLASSES = Map.of(
            // the JMS connection pool
            "activemq", "org.messaginghub.pooled.jms.JmsPoolConnectionFactory",
            "activemq6", "org.messaginghub.pooled.jms.JmsPoolConnectionFactory",
            // the MySQL JDBC driver is GPL licensed
            "debezium-mysql", "com.mysql.cj.jdbc.Driver",
            // the Db2 JDBC driver is under the IBM International Program License Agreement
            "debezium-db2", "com.ibm.db2.jcc.DB2Driver");

    private final CamelCatalog catalog = new DefaultCamelCatalog();
    private final CamelContext camelContext;
    private final DependencyDownloader downloader;
    private final String stubPattern;
    private final boolean silent;
    private final boolean transform;
    private final GenAiObservabilityDownloader genAiObservability;

    public DependencyDownloaderComponentResolver(CamelContext camelContext, String stubPattern, boolean silent,
                                                 boolean transform) {
        this(camelContext, stubPattern, silent, transform, false);
    }

    /**
     * @param aiObservability whether to download camel-ai-observability when a GenAI component is resolved (camel run
     *                        --observe)
     */
    public DependencyDownloaderComponentResolver(CamelContext camelContext, String stubPattern, boolean silent,
                                                 boolean transform, boolean aiObservability) {
        this.camelContext = camelContext;
        this.downloader = camelContext.hasService(DependencyDownloader.class);
        this.stubPattern = stubPattern;
        this.silent = silent;
        this.transform = transform;
        this.genAiObservability
                = aiObservability ? new GenAiObservabilityDownloader(camelContext, downloader, catalog) : null;
    }

    @Override
    public Component resolveComponent(String name, CamelContext context) {
        ComponentModel model = catalog.componentModel(name);
        if (model != null) {
            downloadLoader(model.getGroupId(), model.getArtifactId(), model.getVersion());
            if (genAiObservability != null) {
                genAiObservability.onComponent(model);
            }
        }

        Component answer;
        boolean accept = accept(name);
        if (accept) {
            answer = super.resolveComponent(name, context);
        } else {
            answer = super.resolveComponent("stub", context);
        }
        if ((silent || transform || stubPattern != null) && answer instanceof StubComponent sc) {
            // enable shadow mode on stub component
            sc.setShadow(true);
            sc.setShadowPattern(stubPattern);
        }
        if (answer instanceof PlatformHttpComponent) {
            MainHttpServerFactory.onPlatformHttpComponent(camelContext, silent);
        }
        if ("rest".equals(name)) {
            // include direct component when using rest-dsl
            ComponentModel direct = catalog.componentModel("direct");
            if (direct != null) {
                downloadLoader(direct.getGroupId(), direct.getArtifactId(), direct.getVersion());
            }
        }
        if ("rest-openapi".equals(name) || "rest-api".equals(name)) {
            // include camel-openapi-java when using rest-dsl with openapi contract-first, or the api description of a
            // code-first rest-dsl (restConfiguration apiContextPath), which the rest-api component serves (CAMEL-25768)
            OtherModel oa = catalog.otherModel("openapi-java");
            if (oa != null) {
                downloadLoader(oa.getGroupId(), oa.getArtifactId(), oa.getVersion());
            }
        }
        if ("rest-openapi".equals(name)) {
            // include the default producer component (camel-http, CAMEL-24849)
            ComponentModel http = catalog.componentModel("http");
            if (http != null) {
                downloadLoader(http.getGroupId(), http.getArtifactId(), http.getVersion());
            }
            if (silent) {
                // a contract-first rest-dsl is served by platform-http, which the silent run of camel export does not
                // create for it, so keep the configured port for the exported project here (CAMEL-28993)
                MainHttpServerFactory.setupHttpServer(camelContext, true);
            }
        }
        if ("cron".equals(name)) {
            // include camel-quartz when using cron
            ComponentModel quartz = catalog.componentModel("quartz");
            if (quartz != null) {
                downloadLoader(quartz.getGroupId(), quartz.getArtifactId(), quartz.getVersion());
            }
        }
        if ("jpa".equals(name)) {
            // include hibernate as JPA provider
            if (!downloader.alreadyOnClasspath("org.hibernate.orm", "hibernate-core", null)) {
                downloader.downloadDependency("org.hibernate.orm", "hibernate-core", "${hibernate-version}");
            }
        }
        String neededClass = NEEDED_CLASSES.get(name);
        if (neededClass != null) {
            // trigger the class loader to download the JAR of the class (known-third-party-libraries.properties)
            try {
                camelContext.getClassResolver().resolveClass(neededClass);
            } catch (Exception e) {
                // ignore
            }
        }
        if (answer == null) {
            List<String> suggestion = SuggestSimilarHelper.didYouMean(catalog.findComponentNames(), name);
            if (suggestion != null && !suggestion.isEmpty()) {
                String s = String.join(", ", suggestion);
                throw new IllegalArgumentException("Cannot find component with name: " + name + ". Did you mean: " + s);
            }
        }
        return answer;
    }

    private void downloadLoader(String groupId, String artifactId, String version) {
        if (!downloader.alreadyOnClasspath(groupId, artifactId, version)) {
            downloader.downloadDependency(groupId, artifactId, version);
        }
    }

    private boolean accept(String name) {
        if (transform) {
            return Arrays.asList(ACCEPTED_TRANSFORM_NAMES).contains(name);
        }
        if (stubPattern == null) {
            return true;
        }

        // we are stubbing but need to accept the following
        if (Arrays.asList(ACCEPTED_STUB_NAMES).contains(name)) {
            return true;
        }

        // stub only remote components (resolved via catalog)
        if ("component:remote".equals(stubPattern)) {
            ComponentModel model = catalog.componentModel(name);
            return model == null || !model.isRemote();
        }

        boolean stubbed = false;
        for (String n : stubPattern.split(",")) {
            if (n.startsWith("component:")) {
                n = n.substring(10);
            }
            stubbed |= PatternHelper.matchPattern(name, n);
        }
        return !stubbed;
    }

}
