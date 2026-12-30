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
package org.apache.camel.spi;

import java.net.URISyntaxException;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContextAware;
import org.apache.camel.Endpoint;

/**
 * Factory to create {@link org.apache.camel.Endpoint} URI string from a {@link Map} of parameters.
 *
 * Notice that this factory is only for creating an URL string and not {@link org.apache.camel.Endpoint} instances.
 *
 * @since 3.6
 */
public interface EndpointUriFactory extends CamelContextAware {

    /**
     * Checks whether this factory supports the given component name
     */
    boolean isEnabled(String scheme);

    /**
     * Assembles an endpoint uri for the given component name with the given parameters.
     *
     * @param  scheme     the component name
     * @param  properties endpoint options
     * @return            the constructed endpoint uri
     */
    default String buildUri(String scheme, Map<String, Object> properties) throws URISyntaxException {
        return buildUri(scheme, properties, true);
    }

    /**
     * Assembles an endpoint uri for the given component name with the given parameters.
     * <p>
     * The options are in the order of the properties when the map has one (such as a {@code LinkedHashMap}), otherwise
     * they are sorted by name.
     *
     * @param  scheme     the component name
     * @param  properties endpoint options
     * @param  encode     whether to URL encode the returned uri or not
     * @return            the constructed endpoint uri
     */
    String buildUri(String scheme, Map<String, Object> properties, boolean encode) throws URISyntaxException;

    /**
     * Returns all the names this endpoint supports.
     */
    Set<String> propertyNames();

    /**
     * Returns the names of the secret properties this endpoint supports.
     */
    Set<String> secretPropertyNames();

    /**
     * Returns the names of the endpoint identity properties.
     * <p>
     * Endpoint identity properties are query parameters that form part of the endpoint's destination identity (e.g.,
     * bucket name, database name, topic). Most components encode the destination in the URI context path, but some use
     * query parameters instead. This metadata allows tooling to include these parameters when building canonical URIs
     * for endpoint matching.
     *
     * @since 4.21
     */
    default Set<String> endpointIdentityPropertyNames() {
        return Collections.emptySet();
    }

    /**
     * Returns the names of the properties that the endpoint evaluates as an expression (such as the Simple language)
     * for each message, such as a file name or a meter name with <tt>${header.name}</tt> in it.
     * <p>
     * A multi-valued property is returned by its prefix (such as <tt>tags.</tt>), and the path properties are included
     * as well. A dynamic endpoint uri (such as <tt>toD</tt>) keeps the text that is written in its uri for these
     * properties, so the endpoint evaluates that text, and not the result of the dynamic uri. The exception is a uri
     * for a consumer, which does not evaluate the {@link #producerExpressionPropertyNames()}.
     *
     * @since 4.25
     */
    default Set<String> expressionPropertyNames() {
        return Collections.emptySet();
    }

    /**
     * Returns the names of the {@link #expressionPropertyNames()} that only the producer evaluates as an expression,
     * while the consumer uses the value as it is.
     * <p>
     * A dynamic endpoint uri for a consumer (<tt>poll</tt> and <tt>pollEnrich</tt>) gives these properties the value
     * that is computed from the message, as the consumer would otherwise use the text of the expression.
     *
     * @since 4.25
     */
    default Set<String> producerExpressionPropertyNames() {
        return Collections.emptySet();
    }

    /**
     * The syntax of the path of the endpoint uri (what follows the scheme), such as <tt>:metricsType:metricsName</tt>,
     * when one of the path properties is evaluated as an expression for each message (see
     * {@link #expressionPropertyNames()}), or <tt>null</tt> otherwise. A dynamic endpoint uri keeps the text that is
     * written in its uri for those path properties, and computes the other path properties as before.
     *
     * @since 4.25
     */
    default String expressionPathSyntax() {
        return null;
    }

    /**
     * Returns the prefixes (option name = prefix) of the multi-valued properties this endpoint supports.
     */
    Map<String, String> multiValuePrefixes();

    /**
     * Whether the endpoint is lenient or not.
     *
     * @see Endpoint#isLenientProperties()
     */
    boolean isLenientProperties();

}
