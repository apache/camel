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
package org.apache.camel.component.xquery;

import java.net.URL;
import java.util.HashMap;
import java.util.Map;

import net.sf.saxon.Configuration;
import net.sf.saxon.lib.ModuleURIResolver;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;

/**
 * An <a href="http://camel.apache.org/xquery.html">XQuery Component</a> for performing transforming messages
 */
@Component("xquery")
public class XQueryComponent extends DefaultComponent {

    @Metadata(label = "advanced",
              description = "The Saxon ModuleURIResolver that the StaticQueryContext uses to load the library modules of"
                            + " the import module declarations of the queries. The default resolver loads each location of"
                            + " the at clause as a Camel resource, not relative to the query: from the classpath, or with a"
                            + " prefix such as file: or http:. An endpoint that sets its own moduleURIResolver uses that"
                            + " instead, and if the endpoint does not set one, the resolver of a supplied staticQueryContext takes precedence over this component resolver.")
    private ModuleURIResolver moduleURIResolver = new XQueryModuleURIResolver(this);
    @Metadata(label = "advanced",
              description = "A custom Saxon Configuration that the endpoints compile and run their queries with. Without"
                            + " it, each endpoint creates a Configuration whose ParseOptions apply the stripsAllWhiteSpace"
                            + " option, disallow DOCTYPE declarations and do not load external entities or DTDs. A"
                            + " Configuration set here is used as it is, without these ParseOptions.")
    private Configuration configuration;
    @Metadata(label = "advanced",
              description = "Saxon configuration properties that the endpoints set on their Configuration with"
                            + " setConfigurationProperty, as a map of feature name to value, such as"
                            + " http://saxon.sf.net/feature/allow-external-functions. They are also set on a custom"
                            + " configuration. An endpoint that sets its own configurationProperties uses those instead.")
    private Map<String, Object> configurationProperties = new HashMap<>();

    public XQueryComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        XQueryEndpoint answer = new XQueryEndpoint(uri, this);
        answer.setConfiguration(configuration);
        answer.setConfigurationProperties(getConfigurationProperties());
        setProperties(answer, parameters);

        answer.setResourceUri(remaining);
        if (answer.getModuleURIResolver() == null) {
            // an endpoint parameter wins over the component resolver
            answer.setDefaultModuleURIResolver(getModuleURIResolver());
        }

        return answer;
    }

    public URL resolveModuleResource(String uri) throws Exception {
        return ResourceHelper.resolveMandatoryResourceAsUrl(getCamelContext(), uri);
    }

    public ModuleURIResolver getModuleURIResolver() {
        return moduleURIResolver;
    }

    /**
     * The Saxon ModuleURIResolver that the StaticQueryContext uses to load the library modules of the import module
     * declarations of the queries. The default resolver loads each location of the at clause as a Camel resource, not
     * relative to the query: from the classpath, or with a prefix such as file: or http:. An endpoint that sets its own
     * moduleURIResolver uses that instead, and if the endpoint does not set one, the resolver of a supplied
     * staticQueryContext takes precedence over this component resolver.
     */
    public void setModuleURIResolver(ModuleURIResolver moduleURIResolver) {
        this.moduleURIResolver = moduleURIResolver;
    }

    public Configuration getConfiguration() {
        return configuration;
    }

    /**
     * A custom Saxon Configuration that the endpoints compile and run their queries with. Without it, each endpoint
     * creates a Configuration whose ParseOptions apply the stripsAllWhiteSpace option, disallow DOCTYPE declarations
     * and do not load external entities or DTDs. A Configuration set here is used as it is, without these ParseOptions.
     */
    public void setConfiguration(Configuration configuration) {
        this.configuration = configuration;
    }

    public Map<String, Object> getConfigurationProperties() {
        return configurationProperties;
    }

    /**
     * Saxon configuration properties that the endpoints set on their Configuration with setConfigurationProperty, as a
     * map of feature name to value, such as http://saxon.sf.net/feature/allow-external-functions. They are also set on
     * a custom configuration. An endpoint that sets its own configurationProperties uses those instead.
     */
    public void setConfigurationProperties(Map<String, Object> configurationProperties) {
        this.configurationProperties = configurationProperties;
    }
}
