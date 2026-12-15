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
package org.apache.camel.component.ai.prompt;

import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;

import static org.apache.camel.component.ai.prompt.AiPrompt.SCHEME;

/**
 * Camel component that registers routes as prompts in the shared {@link AiPromptRegistry}.
 *
 * @since 4.24
 */
@Component(SCHEME)
public class AiPromptComponent extends DefaultComponent {

    @Metadata(description = "The configuration that every endpoint starts from. The endpoint copies it, and the"
                            + " options of the endpoint URI replace its values.")
    private AiPromptConfiguration configuration;

    public AiPromptComponent() {
        this(null);
    }

    public AiPromptComponent(CamelContext context) {
        super(context);
        configuration = new AiPromptConfiguration();
    }

    @Override
    public boolean useRawUri() {
        // Camel normalizes and sorts query parameters; prompt arguments use declaration order.
        return true;
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        if (ObjectHelper.isEmpty(remaining)) {
            throw new IllegalArgumentException("A promptName must be provided: ai-prompt:<promptName>");
        }
        if (remaining.contains("/")) {
            throw new IllegalArgumentException("Prompt name must not contain '/': ai-prompt:<promptName>");
        }

        AiPromptConfiguration config = configuration.copy();

        // Decode ordinary URI values while retaining their original declaration order.
        decodeUriParameterValues(uri, parameters);

        // Extract argument.NAME.* URI options before endpoint property binding.
        // These options configure the prompt's declared arguments, not endpoint properties.
        // They are added to the arguments of the component (the copy above): the component arguments come first,
        // and an option of the endpoint replaces the same option of the component.
        Map<String, Object> promptArguments = PropertiesHelper.extractProperties(parameters, "argument.");
        if (!promptArguments.isEmpty()) {
            Map<String, String> orderedArguments = new LinkedHashMap<>();
            if (config.getArguments() != null) {
                orderedArguments.putAll(config.getArguments());
            }
            promptArguments.forEach((key, value) -> orderedArguments.put(key, String.valueOf(value)));
            config.setArguments(orderedArguments);
        }

        AiPromptEndpoint endpoint = new AiPromptEndpoint(uri, this, remaining, config);
        setProperties(endpoint, parameters);
        AiPromptConsumer.validateArguments(endpoint.getConfiguration().getArguments());
        return endpoint;
    }

    /**
     * Restores normal URI value decoding while retaining the original query parameter order. Values explicitly
     * overridden through the properties map are left unchanged.
     */
    private static void decodeUriParameterValues(
            String uri, Map<String, Object> parameters)
            throws URISyntaxException {
        String query = StringHelper.after(uri, "?");
        if (ObjectHelper.isEmpty(query)) {
            return;
        }

        Map<String, Object> rawValues = URISupport.parseQuery(query, true);
        Map<String, Object> decodedValues = URISupport.parseQuery(query, false);

        rawValues.forEach((name, rawValue) -> parameters.replace(name, rawValue, decodedValues.get(name)));
    }

    public AiPromptConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration that every endpoint starts from. The endpoint copies it, and the options of the endpoint URI
     * replace its values.
     */
    public void setConfiguration(AiPromptConfiguration configuration) {
        this.configuration = configuration;
    }
}
