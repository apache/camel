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
package org.apache.camel.reifier.language;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.model.language.ExpressionDefinition;
import org.apache.camel.model.language.XQueryExpression;
import org.apache.camel.spi.Language;
import org.apache.camel.support.builder.Namespaces;
import org.apache.camel.util.ObjectHelper;

public class XQueryExpressionReifier extends SingleInputTypedExpressionReifier<XQueryExpression> {

    public XQueryExpressionReifier(CamelContext camelContext, ExpressionDefinition definition) {
        super(camelContext, definition);
    }

    private Map<String, String> resolveNamespaces() {
        // the inline namespaces: the mappings of namespaceMappings, and the namespace entries, which win for the same prefix
        Map<String, String> inline = new LinkedHashMap<>();
        String mappings = parseString(definition.getNamespaceMappings());
        if (ObjectHelper.isNotEmpty(mappings)) {
            inline.putAll(new Namespaces(mappings).getNamespaces());
        }
        if (definition.getNamespaces() != null && !definition.getNamespaces().isEmpty()) {
            inline.putAll(parseMap(definition.getNamespaces()));
        }
        if (!inline.isEmpty()) {
            return inline;
        }
        if (definition.getNamespacesRef() != null) {
            return parseMap(mandatoryLookup(definition.getNamespacesRef(), Namespaces.class).getNamespaces());
        }
        return null;
    }

    @Override
    protected Object[] createProperties() {
        Object[] properties = new Object[3];
        properties[0] = asResultType();
        properties[1] = parseString(definition.getSource());
        properties[2] = resolveNamespaces();
        return properties;
    }

    @Override
    protected void configureLanguage(Language language) {
        if (definition.getConfiguration() == null && definition.getConfigurationRef() != null) {
            definition.setConfiguration(mandatoryLookup(definition.getConfigurationRef(), Object.class));
        }
    }

}
