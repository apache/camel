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
package org.apache.camel.support.jsse;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.ClassResolver;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.ResourceLoader;
import org.apache.camel.util.ObjectHelper;
import org.jspecify.annotations.Nullable;

/**
 * Base class that provides optional integration with core Camel capabilities.
 */
public class JsseParameters implements CamelContextAware {

    private @Nullable CamelContext context;

    /**
     * @see #setCamelContext(CamelContext)
     */
    @Override
    public @Nullable CamelContext getCamelContext() {
        return context;
    }

    /**
     * Sets the optional {@link CamelContext} used for integration with core capabilities such as Camel Property
     * Placeholders and {@link ClassResolver}.
     *
     * @param context the context to use
     */
    @Override
    public void setCamelContext(CamelContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Parses the value using the Camel Property Placeholder capabilities if a context is provided. Otherwise returns
     * {@code value} as is.
     *
     * @param  value                 the string to replace property tokens in
     * @return                       the value
     *
     * @throws RuntimeCamelException if property placeholders were used and there was an error resolving them
     *
     * @see                          #setCamelContext(CamelContext)
     */
    protected @Nullable String parsePropertyValue(@Nullable String value) throws RuntimeCamelException {
        if (this.getCamelContext() != null && value != null) {
            try {
                return this.getCamelContext().resolvePropertyPlaceholders(value);
            } catch (Exception e) {
                throw new RuntimeCamelException("Error parsing property value: " + value, e);
            }
        } else {
            return value;
        }
    }

    /**
     * Parses the values using the Camel Property Placeholder capabilities if a context is provided. Otherwise returns
     * {@code values} as is.
     *
     * @param  values                the list of strings to replace property tokens in
     * @return                       the list of strings
     *
     * @throws RuntimeCamelException if property placeholders were used and there was an error resolving them
     *
     * @see                          #parsePropertyValue(String)
     */
    protected List<String> parsePropertyValues(List<String> values) throws RuntimeCamelException {
        Objects.requireNonNull(values, "values");
        if (this.getCamelContext() == null) {
            return values;
        } else {
            List<String> parsedValues = new ArrayList<>(values.size());
            for (String value : values) {
                String parsed = this.parsePropertyValue(value);
                parsedValues.add(parsed != null ? parsed : value);
            }
            return parsedValues;
        }
    }

    /**
     * Loads a resource with the {@link ResourceLoader} of the Camel context. A resource without a prefix (such as
     * {@code file:}, {@code classpath:} or {@code http:}) is loaded from the class path, and from the file system when
     * it is not found on the class path. An exception is thrown if the resource cannot be resolved to a readable input
     * stream.
     *
     * @param  resource    the resource location
     * @return             the input stream for the resource
     * @throws IOException if the resource cannot be resolved
     */
    protected InputStream resolveResource(String resource) throws IOException {
        Objects.requireNonNull(resource, "resource");
        ObjectHelper.notNull(getCamelContext(), "CamelContext", this);
        if (getCamelContext() == null) {
            throw new IOException("CamelContext is required to resolve resource: " + resource);
        }

        ResourceLoader resourceLoader
                = getCamelContext().getCamelContextExtension().getContextPlugin(ResourceLoader.class);
        if (resourceLoader == null) {
            throw new IOException("ResourceLoader is not available to resolve resource: " + resource);
        }
        Resource res = resourceLoader.resolveResource(resource);
        if (res == null || !res.exists()) {
            throw new IOException(
                    "Could not open " + resource
                                  + ". A resource without a prefix is loaded from the class path (or else the file system);"
                                  + " use a prefix such as file: or http: for other locations.");
        }
        return res.getInputStream();
    }

}
