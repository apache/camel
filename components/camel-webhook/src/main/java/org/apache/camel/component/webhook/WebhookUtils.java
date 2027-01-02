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
package org.apache.camel.component.webhook;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Component;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.spi.RestConsumerFactory;

/**
 * Some utilities for the webhook component.
 */
public final class WebhookUtils {

    private static final String[] DEFAULT_REST_CONSUMER_COMPONENTS
            = new String[] { "coap", "jetty", "servlet", "undertow", "netty-http" };

    private static final String PLATFORM_HTTP = "platform-http";

    private WebhookUtils() {
    }

    /**
     * Used to locate the most suitable {@code RestConsumerFactory}.
     */
    public static RestConsumerFactory locateRestConsumerFactory(CamelContext context, WebhookConfiguration configuration) {
        RestConsumerFactory factory = null;
        if (configuration.getWebhookComponentName() != null) {
            Object comp = context.getRegistry().lookupByName(configuration.getWebhookComponentName());
            if (comp instanceof RestConsumerFactory restconsumerfactory4) {
                factory = restconsumerfactory4;
            } else {
                comp = context.getComponent(configuration.getWebhookComponentName());
                if (comp instanceof RestConsumerFactory restconsumerfactory3) {
                    factory = restconsumerfactory3;
                }
            }

            if (factory == null) {
                if (comp != null) {
                    throw new IllegalArgumentException(
                            "Component " + configuration.getWebhookComponentName() + " is not a RestConsumerFactory");
                } else {
                    throw new NoSuchBeanException(configuration.getWebhookComponentName(), RestConsumerFactory.class.getName());
                }
            }
        }

        // try all components
        if (factory == null) {
            for (String name : context.getComponentNames()) {
                Component comp = context.getComponent(name);
                if (comp instanceof RestConsumerFactory restconsumerfactory2) {
                    factory = restconsumerfactory2;
                    break;
                }
            }
        }

        // lookup in registry
        if (factory == null) {
            Set<RestConsumerFactory> factories = context.getRegistry().findByType(RestConsumerFactory.class);
            if (factories != null && factories.size() == 1) {
                factory = factories.iterator().next();
            }
        }

        // no explicit factory found then try to see if we can find any of the default rest consumer components
        if (factory == null) {
            factory = locateDefaultRestConsumerFactory(context);
        }

        if (factory == null) {
            throw new IllegalStateException("Cannot find RestConsumerFactory in Registry or as a Component to use");
        }
        return factory;
    }

    /**
     * The only default component on the classpath is used. When there is none, or more than one, then platform-http is
     * used. It is not the first choice, as camel-platform-http can be on the classpath without an HTTP server to use,
     * as a dependency of another component (such as camel-rest-openapi).
     */
    private static RestConsumerFactory locateDefaultRestConsumerFactory(CamelContext context) {
        Map<String, RestConsumerFactory> found = new LinkedHashMap<>();
        for (String name : DEFAULT_REST_CONSUMER_COMPONENTS) {
            if (context.getComponent(name, true) instanceof RestConsumerFactory restConsumerFactory) {
                found.put(name, restConsumerFactory);
            }
        }
        if (found.size() == 1) {
            return found.values().iterator().next();
        }

        if (context.getComponent(PLATFORM_HTTP, true) instanceof RestConsumerFactory restConsumerFactory) {
            // the components were only added to the context by looking for them: remove them again, so the next webhook
            // does not find one of them in the context, and uses another HTTP server than this one
            found.keySet().forEach(context::removeComponent);
            return restConsumerFactory;
        }
        if (!found.isEmpty()) {
            throw new IllegalArgumentException(
                    "Multiple RestConsumerFactory found on classpath. Configure explicit which component to use");
        }
        return null;
    }

}
