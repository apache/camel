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
package org.apache.camel.component.validator;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

/**
 * The <a href="http://camel.apache.org/validation.html">Validator Component</a> is for validating XML against a schema
 */
@Component("validator")
public class ValidatorComponent extends DefaultComponent {

    @Metadata(label = "advanced",
              description = "The factory that creates the LSResourceResolver of each endpoint that has no"
                            + " resourceResolverFactory of its own. The resolver loads the schemas that the schema of the endpoint"
                            + " imports or includes. When not set, DefaultValidatorResourceResolverFactory is used, which resolves"
                            + " them relative to the location of the schema of the endpoint.")
    private ValidatorResourceResolverFactory resourceResolverFactory;

    public ValidatorComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        ValidatorEndpoint endpoint = new ValidatorEndpoint(uri, this, remaining);
        // lookup custom resolver to use
        ValidatorResourceResolverFactory resolverFactory = resolveAndRemoveReferenceParameter(parameters,
                "resourceResolverFactory", ValidatorResourceResolverFactory.class);
        if (resolverFactory == null) {
            // not in endpoint then use component specific resource resolver factory
            resolverFactory = getResourceResolverFactory();
        }
        if (resolverFactory == null) {
            // fallback to use a Camel default resource resolver factory
            resolverFactory = new DefaultValidatorResourceResolverFactory();
        }
        endpoint.setResourceResolverFactory(resolverFactory);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    public ValidatorResourceResolverFactory getResourceResolverFactory() {
        return resourceResolverFactory;
    }

    /**
     * The factory that creates the LSResourceResolver of each endpoint that has no resourceResolverFactory of its own.
     * The resolver loads the schemas that the schema of the endpoint imports or includes. When not set,
     * DefaultValidatorResourceResolverFactory is used, which resolves them relative to the location of the schema of
     * the endpoint.
     */
    public void setResourceResolverFactory(ValidatorResourceResolverFactory resourceResolverFactory) {
        this.resourceResolverFactory = resourceResolverFactory;
    }

}
