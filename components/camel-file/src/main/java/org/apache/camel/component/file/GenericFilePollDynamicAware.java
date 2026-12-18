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
package org.apache.camel.component.file;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.support.component.ExpressionOptionsDynamicAware;
import org.apache.camel.support.component.PollDynamicAwareSupport;
import org.apache.camel.util.URISupport;

public abstract class GenericFilePollDynamicAware extends PollDynamicAwareSupport implements ExpressionOptionsDynamicAware {

    public static final String PROP_FILE_NAME = "fileName";

    /**
     * The options that the consumer evaluates as an expression, which keep the text of the original uri
     */
    private static final List<String> EXPRESSION_OPTIONS = List.of(
            PROP_FILE_NAME, "doneFileName", "idempotentKey", "move", "moveFailed", "preMove", "filterFile",
            "filterDirectory", "sortBy");

    /**
     * The options that the file endpoints evaluate as an expression for each message, which a dynamic uri (such as toD
     * and pollEnrich) keeps as written in the uri
     */
    static final Set<String> EXPRESSION_PROPERTY_NAMES = Set.of(
            "doneFileName", PROP_FILE_NAME, "filterDirectory", "filterFile", "idempotentKey", "move", "moveExisting",
            "moveFailed", "preMove", "sortBy", "tempFileName");

    @Override
    public Set<String> expressionPropertyNames() {
        return EXPRESSION_PROPERTY_NAMES;
    }

    @Override
    public boolean isLenientProperties() {
        return false;
    }

    @Override
    public DynamicAwareEntry prepare(Exchange exchange, String uri, String originalUri) throws Exception {
        Map<String, Object> properties = endpointProperties(exchange, uri);
        return new DynamicAwareEntry(uri, originalUri, properties, null);
    }

    @Override
    public String resolveStaticUri(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        String uri = entry.getUri();
        // windows path problems such as C:\temp was by simple language evaluated \t as a tab character
        // which should then be reversed
        uri = uri.replace("\t", "\\\\t");

        Map<String, Object> params = entry.getProperties();
        // if any of the expression options are in use, then they should not be pre evaluated
        // and we need to rebuild a new uri with them as-is
        if (EXPRESSION_OPTIONS.stream().anyMatch(params::containsKey)) {
            Map<String, Object> originalParams = URISupport.parseQuery(URISupport.extractQuery(entry.getOriginalUri()));
            for (String option : EXPRESSION_OPTIONS) {
                if (params.containsKey(option)) {
                    compute(originalParams, option, params);
                }
            }
            return asEndpointUri(exchange, uri, params);
        } else {
            return uri;
        }
    }

    private static void compute(Map<String, Object> originalParams, String propFileName, Map<String, Object> params) {
        Object val = originalParams.get(propFileName);
        if (val != null) {
            params.put(propFileName, val.toString());
        }
    }

}
