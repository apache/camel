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
package org.apache.camel.component.ai.guardrail;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;

import static org.apache.camel.component.ai.guardrail.AiGuardrail.SCHEME;

/**
 * Registers Camel routes as guardrails that check the input or the output of an AI model.
 */
@Component(SCHEME)
public class AiGuardrailComponent extends DefaultComponent {

    @Metadata(description = "The configuration that every endpoint starts from. The endpoint copies it, and the"
                            + " options of the endpoint URI replace its values. Setting it merges: the options already set"
                            + " on the component, and a configuration set before, win over the values of the given"
                            + " configuration, so the result does not depend on the order they are bound in (such as from"
                            + " camel.component.ai-guardrail.* properties). The given configuration is copied, so a shared"
                            + " bean is never modified.")
    private AiGuardrailConfiguration configuration;

    public AiGuardrailComponent() {
        this(null);
    }

    public AiGuardrailComponent(CamelContext context) {
        super(context);
        this.configuration = new AiGuardrailConfiguration();
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        if (ObjectHelper.isEmpty(remaining)) {
            throw new IllegalArgumentException(
                    "A guardrail name must be provided: ai-guardrail:<name>?type=input|output&tags=<tags>");
        }
        // the configuration bean of the endpoint is taken out of the parameters before the options are bound, so the
        // options set on the endpoint win over the values of the bean, whatever the order they are given in, and the
        // values that the bean does not set come from the component
        AiGuardrailConfiguration endpointConfiguration
                = resolveAndRemoveReferenceParameter(parameters, "configuration", AiGuardrailConfiguration.class);
        AiGuardrailConfiguration config = this.configuration.copy();
        if (endpointConfiguration != null) {
            config.overrideWith(endpointConfiguration);
        }
        AiGuardrailEndpoint endpoint = new AiGuardrailEndpoint(uri, this, remaining, config);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    public AiGuardrailConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration that every endpoint starts from. The endpoint copies it, and the options of the endpoint URI
     * replace its values. Setting it merges: the options already set on the component, and a configuration set before,
     * win over the values of the given configuration, so the result does not depend on the order they are bound in
     * (such as from camel.component.ai-guardrail.* properties). The given configuration is copied, so a shared bean is
     * never modified.
     */
    public void setConfiguration(AiGuardrailConfiguration configuration) {
        if (configuration == null) {
            return;
        }
        AiGuardrailConfiguration copy = configuration.copy();
        if (this.configuration != null) {
            copy.overrideWith(this.configuration);
        }
        this.configuration = copy;
    }
}
