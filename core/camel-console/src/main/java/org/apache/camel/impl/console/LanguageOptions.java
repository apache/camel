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
package org.apache.camel.impl.console;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.CatalogCamelContext;
import org.apache.camel.Expression;
import org.apache.camel.ExpressionFactory;
import org.apache.camel.Predicate;
import org.apache.camel.PredicateFactory;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * An expression or predicate of a language with the options of the language as a route sets them, such as the namespace
 * of an xpath or suppressExceptions of a jsonpath (CAMEL-28604). The options are set on the model of the expression
 * (XPathExpression for xpath, as its language says), which then creates it as a route does. So any option of any
 * language works, by the name it has in a route, without knowing where a language reads it from.
 */
public final class LanguageOptions {

    private LanguageOptions() {
    }

    /**
     * @param  context   the context, which must have the model of the routes (a CamelContext of Camel Main, Spring Boot
     *                   or Quarkus has it)
     * @param  language  the language, such as xpath
     * @param  text      the expression
     * @param  options   the options of the expression by their name in a route; a namespace as a map of prefixes to
     *                   URIs, or as a list of key and value
     * @return           the expression
     * @throws Exception when the language has no model, or an option is not one of the language
     */
    public static Expression createExpression(
            CamelContext context, String language, String text, Map<String, Object> options)
            throws Exception {
        Object model = model(context, language, text, options);
        if (!(model instanceof ExpressionFactory factory)) {
            throw new IllegalArgumentException("The language " + language + " has no expression to set options on");
        }
        return factory.createExpression(context);
    }

    /** As {@link #createExpression(CamelContext, String, String, Map)}, for a predicate. */
    public static Predicate createPredicate(
            CamelContext context, String language, String text, Map<String, Object> options)
            throws Exception {
        Object model = model(context, language, text, options);
        if (!(model instanceof PredicateFactory factory)) {
            throw new IllegalArgumentException("The language " + language + " has no predicate to set options on");
        }
        return factory.createPredicate(context);
    }

    private static Object model(CamelContext context, String language, String text, Map<String, Object> options)
            throws Exception {
        // resolve the language first, as a route does: the schema is found next to its class, and the Camel CLI only
        // downloads the JAR of a language when it is resolved
        context.resolveLanguage(language);
        String json = context instanceof CatalogCamelContext catalog
                ? catalog.getLanguageParameterJsonSchema(language) : null;
        JsonObject schema = json != null ? (JsonObject) Jsoner.deserialize(json) : null;
        JsonObject about = schema != null ? schema.getMap("language") : null;
        String modelType = about != null ? about.getString("modelJavaType") : null;
        if (modelType == null) {
            throw new IllegalArgumentException("The language " + language + " is not known, so its options cannot be set");
        }
        Class<?> type = context.getClassResolver().resolveMandatoryClass(modelType);
        Object model = type.getDeclaredConstructor().newInstance();

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("expression", text);
        options.forEach((name, value) -> {
            if ("namespace".equals(name) || "namespaces".equals(name)) {
                properties.put("namespaces", namespaces(value));
            } else if ("resultType".equals(name) && value instanceof String) {
                // the name of the class, as YAML gives it
                properties.put("resultTypeName", value);
            } else {
                properties.put(name, value);
            }
        });
        PropertyBindingSupport.build().withCamelContext(context).withTarget(model).withProperties(properties)
                .withMandatory(true).withIgnoreCase(true).withRemoveParameters(false).bind();
        return model;
    }

    /** Namespaces as a map of prefixes to URIs, from a map, or from a list of key and value as a route has them. */
    private static Map<String, String> namespaces(Object value) {
        Map<String, String> answer = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((k, v) -> answer.put(String.valueOf(k), String.valueOf(v)));
        } else if (value instanceof Collection<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?> entry && entry.get("key") != null) {
                    answer.put(String.valueOf(entry.get("key")), String.valueOf(entry.get("value")));
                }
            }
        } else if (value != null) {
            throw new IllegalArgumentException(
                    "namespace is a map of prefixes to URIs, such as {\"o\": \"urn:acme:order\"}, not " + value);
        }
        return answer;
    }
}
