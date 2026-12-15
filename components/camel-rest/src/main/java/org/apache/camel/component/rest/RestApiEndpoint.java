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
package org.apache.camel.component.rest;

import java.util.Map;
import java.util.Set;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.ExchangePattern;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RestApiConsumerFactory;
import org.apache.camel.spi.RestApiProcessorFactory;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ResolverHelper;
import org.apache.camel.util.HostUtils;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Expose the OpenAPI document of the REST services that are defined with the Rest DSL.
 */
@UriEndpoint(firstVersion = "2.16.0", scheme = "rest-api", title = "REST API", syntax = "rest-api:path",
             remote = false, consumerOnly = true, category = { Category.CORE, Category.REST }, lenientProperties = true)
@BodyTypes(consumerOut = @BodyType(value = Carrier.NULL, dependsOn = "consumerComponentName",
                                   description = "The GET request for the API document, which has no body"),
           consumerReply = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM },
                                     dependsOn = "consumerComponentName",
                                     description = "The API document the route of the REST DSL sets: the OpenAPI document as"
                                                   + " bytes, JSON unless the path ends with .yaml or the Accept header asks"
                                                   + " for YAML"))
public class RestApiEndpoint extends DefaultEndpoint {

    public static final String[] DEFAULT_REST_API_CONSUMER_COMPONENTS
            = new String[] { "platform-http", "servlet", "jetty", "undertow", "netty-http" };

    public static final String DEFAULT_API_COMPONENT_NAME = "openapi";
    public static final String RESOURCE_PATH = "META-INF/services/org/apache/camel/restapi/";

    private static final Logger LOG = LoggerFactory.getLogger(RestApiEndpoint.class);

    @UriPath(description = "The path that serves the API document, such as api-doc. The Rest DSL sets it from the"
                           + " apiContextPath of the rest configuration. The document is JSON, or YAML when the path ends"
                           + " with .yaml or the Accept header asks for YAML.")
    @Metadata(required = true)
    private String path;
    @UriParam(description = "The name of the Camel component that serves the API document, such as platform-http, servlet"
                            + " or jetty. If not set, the component of the rest configuration is used. If that is not set"
                            + " either, the consumer takes the first component of the CamelContext that is a"
                            + " RestApiConsumerFactory, then a single RestApiConsumerFactory in the registry, then"
                            + " platform-http, servlet, jetty, undertow or netty-http, whichever is on the classpath.")
    private String consumerComponentName;
    @UriParam(description = "The name of the module that creates the API document, such as openapi (camel-openapi-java)."
                            + " If not set, the apiComponent of the rest configuration is used, or else openapi. A single"
                            + " RestApiProcessorFactory in the registry is used in its place.")
    private String apiComponentName;

    private Map<String, Object> parameters;

    public RestApiEndpoint(String endpointUri, RestApiComponent component) {
        super(endpointUri, component);
        setExchangePattern(ExchangePattern.InOut);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public RestApiComponent getComponent() {
        return (RestApiComponent) super.getComponent();
    }

    public String getPath() {
        return path;
    }

    /**
     * The path that serves the API document, such as api-doc. The Rest DSL sets it from the apiContextPath of the rest
     * configuration. The document is JSON, or YAML when the path ends with .yaml or the Accept header asks for YAML.
     */
    public void setPath(String path) {
        this.path = path;
    }

    public String getConsumerComponentName() {
        return consumerComponentName;
    }

    /**
     * The name of the Camel component that serves the API document, such as platform-http, servlet or jetty. If not
     * set, the component of the rest configuration is used. If that is not set either, the consumer takes the first
     * component of the CamelContext that is a RestApiConsumerFactory, then a single RestApiConsumerFactory in the
     * registry, then platform-http, servlet, jetty, undertow or netty-http, whichever is on the classpath.
     */
    public void setConsumerComponentName(String consumerComponentName) {
        this.consumerComponentName = consumerComponentName;
    }

    public String getApiComponentName() {
        return apiComponentName;
    }

    /**
     * The name of the module that creates the API document, such as openapi (camel-openapi-java). If not set, the
     * apiComponent of the rest configuration is used, or else openapi. A single RestApiProcessorFactory in the registry
     * is used in its place.
     */
    public void setApiComponentName(String apiComponentName) {
        this.apiComponentName = apiComponentName;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    /**
     * Additional parameters to configure the consumer of the REST transport for this REST service
     */
    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    @Override
    public Producer createProducer() throws Exception {
        RestApiProcessorFactory factory = null;

        RestConfiguration config = CamelContextHelper.getRestConfiguration(getCamelContext(), getConsumerComponentName());

        // lookup in registry
        Set<RestApiProcessorFactory> factories = getCamelContext().getRegistry().findByType(RestApiProcessorFactory.class);
        if (factories != null && factories.size() == 1) {
            factory = factories.iterator().next();
        }

        // lookup on classpath using factory finder to automatic find it (just add camel-openapi-java to classpath etc)
        if (factory == null) {
            String name = apiComponentName != null ? apiComponentName : config.getApiComponent();
            if (name == null) {
                name = DEFAULT_API_COMPONENT_NAME; //use openapi first
            }
            factory = ResolverHelper.resolveService(getCamelContext(), "restapi/" + name, RestApiProcessorFactory.class)
                    .orElse(null);
        }

        if (factory == null) {
            String name = apiComponentName != null ? apiComponentName : config.getApiComponent();
            if (name == null) {
                name = "swagger"; //use swagger as fallback
            }
            factory = ResolverHelper.resolveService(getCamelContext(), "restapi/" + name, RestApiProcessorFactory.class)
                    .orElse(null);
        }

        if (factory != null) {

            // if no explicit port/host configured, then use port from rest configuration
            String host = "";
            int port = 80;

            if (config.getApiHost() != null) {
                host = config.getApiHost();
            } else if (config.getHost() != null) {
                host = config.getHost();
            }
            int num = config.getPort();
            if (num > 0) {
                port = num;
            }

            // if no explicit hostname set then resolve the hostname
            if (ObjectHelper.isEmpty(host)) {
                if (config.getHostNameResolver() == RestConfiguration.RestHostNameResolver.allLocalIp) {
                    host = "0.0.0.0";
                } else if (config.getHostNameResolver() == RestConfiguration.RestHostNameResolver.localHostName) {
                    host = HostUtils.getLocalHostName();
                } else if (config.getHostNameResolver() == RestConfiguration.RestHostNameResolver.localIp) {
                    host = HostUtils.getLocalIp();
                }

                // no host was configured so calculate a host to use
                // there should be no schema in the host (but only port)
                String targetHost = host + (port != 80 ? ":" + port : "");
                getParameters().put("host", targetHost);
            }

            // the base path should start with a leading slash
            String path = getPath();
            if (path != null && !path.startsWith("/")) {
                path = "/" + path;
            }

            Processor processor = factory.createApiProcessor(getCamelContext(), path, config, getParameters());
            return new RestApiProducer(this, processor);
        } else {
            throw new IllegalStateException(
                    "Cannot find RestApiProcessorFactory in Registry or classpath (such as the camel-openapi-java component)");
        }
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        RestApiConsumerFactory factory = null;
        String cname = null;

        // we use the rest component as the HTTP consumer to service the API
        // the API then uses the api component (eg usually camel-openapi-java) to build the API
        if (getConsumerComponentName() != null) {
            Object comp = getCamelContext().getRegistry().lookupByName(getConsumerComponentName());
            if (comp instanceof RestApiConsumerFactory restApiConsumerFactory) {
                factory = restApiConsumerFactory;
            } else {
                comp = getCamelContext().getComponent(getConsumerComponentName());
                if (comp instanceof RestApiConsumerFactory restApiConsumerFactory) {
                    factory = restApiConsumerFactory;
                }
            }

            if (factory == null) {
                if (comp != null) {
                    throw new IllegalArgumentException(
                            "Component " + getConsumerComponentName() + " is not a RestApiConsumerFactory");
                } else {
                    throw new NoSuchBeanException(
                            getConsumerComponentName(), RestApiConsumerFactory.class.getName(),
                            RestEndpoint.componentNameHint(getConsumerComponentName(), DEFAULT_REST_API_CONSUMER_COMPONENTS,
                                    "component"));
                }
            }
            cname = getConsumerComponentName();
        }

        // try all components
        if (factory == null) {
            for (String name : getCamelContext().getComponentNames()) {
                Component comp = getCamelContext().getComponent(name);
                if (comp instanceof RestApiConsumerFactory restApiConsumerFactory) {
                    factory = restApiConsumerFactory;
                    cname = name;
                    break;
                }
            }
        }

        // lookup in registry
        if (factory == null) {
            Set<RestApiConsumerFactory> factories = getCamelContext().getRegistry().findByType(RestApiConsumerFactory.class);
            if (factories != null && factories.size() == 1) {
                factory = factories.iterator().next();
            }
        }
        // no explicit factory found then try to see if we can find any of the default rest consumer components
        if (factory == null) {
            RestApiConsumerFactory found = null;
            String foundName = null;
            for (String name : DEFAULT_REST_API_CONSUMER_COMPONENTS) {
                Object comp = getCamelContext().getComponent(name, true);
                if (comp instanceof RestApiConsumerFactory restApiConsumerFactory) {
                    found = restApiConsumerFactory;
                    foundName = name;
                    break;
                }
            }
            if (found != null) {
                LOG.debug("Auto discovered {} as RestApiConsumerFactory", foundName);
                factory = found;
            }
        }

        if (factory != null) {
            // calculate the url to the rest API service
            RestConfiguration config = CamelContextHelper.getRestConfiguration(getCamelContext(), cname);

            // calculate the url to the rest API service
            String path = getPath();
            if (path != null && !path.startsWith("/")) {
                path = "/" + path;
            }

            Consumer consumer = factory.createApiConsumer(getCamelContext(), processor, path, config, getParameters());
            configureConsumer(consumer);

            return consumer;
        } else {
            throw new IllegalStateException(
                    RestEndpoint.factoryNotFound("RestApiConsumerFactory", DEFAULT_REST_API_CONSUMER_COMPONENTS, "component"));
        }
    }

    @Override
    public boolean isLenientProperties() {
        return true;
    }
}
