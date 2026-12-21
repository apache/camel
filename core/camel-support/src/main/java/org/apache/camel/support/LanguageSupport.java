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
package org.apache.camel.support;

import java.io.InputStream;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.ExpressionIllegalSyntaxException;
import org.apache.camel.IsSingleton;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.TypeConverter;
import org.apache.camel.spi.Language;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.TimeUtils;

/**
 * Base language for {@link Language} implementations.
 */
public abstract class LanguageSupport implements Language, IsSingleton, CamelContextAware {

    private static final String[] SIMPLE_FUNCTION_START = new String[] { "${", "$simple{" };

    private CamelContext camelContext;

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public boolean isSingleton() {
        return true;
    }

    /**
     * Loads the resource if the given expression is referring to an external resource by using the syntax
     * <code>resource:scheme:uri</code>. If the expression is not referring to a resource, then it is returned as is.
     * <p>
     * For example <code>resource:classpath:mygroovy.groovy</code> to refer to a groovy script on the classpath.
     *
     * @param  expression                       the expression
     * @return                                  the expression
     * @throws ExpressionIllegalSyntaxException is thrown if error loading the resource
     */
    protected String loadResource(String expression) throws ExpressionIllegalSyntaxException {
        // we can only load static resources (if they are dynamic then simple will load them on-demand)
        if (camelContext != null && expression != null && isStaticResource(expression)) {
            InputStream is = null;
            try {
                is = ResourceHelper.resolveMandatoryResourceAsInputStream(camelContext, expression);
                expression = camelContext.getTypeConverter().mandatoryConvertTo(String.class, is);
            } catch (Exception e) {
                throw new ExpressionIllegalSyntaxException(expression, e);
            } finally {
                IOHelper.close(is);
            }
        }
        return expression;
    }

    /**
     * Does the expression refer to a static resource.
     */
    protected boolean isStaticResource(String expression) {
        return expression.startsWith(ResourceHelper.RESOURCE) && !hasSimpleFunction(expression);
    }

    /**
     * Does the expression refer to a dynamic resource which uses simple functions.
     */
    protected boolean isDynamicResource(String expression) {
        // the same test as the loader (ScriptHelper.hasExternalScript): a resource: text without a scheme is not a
        // resource, and treating it as one made Simple recurse into itself (CAMEL-24885)
        return ScriptHelper.hasExternalScript(expression) && hasSimpleFunction(expression);
    }

    /**
     * Does the expression include a simple function.
     *
     * @param  expression the expression
     * @return            <code>true</code> if one or more simple functions are included in the expression
     */
    public static boolean hasSimpleFunction(String expression) {
        if (expression != null) {
            return expression.contains(SIMPLE_FUNCTION_START[0]) || expression.contains(SIMPLE_FUNCTION_START[1]);
        }
        return false;
    }

    /**
     * Converts the property to the expected type
     * <p>
     * The properties are the options of the language as given in the route. A String value has its property
     * placeholders resolved, and when the expected type is not String, a value that starts with {@code #} is looked up
     * in the registry as a bean reference. Values of the message, such as the body, are not options: use them as they
     * are.
     *
     * @param  type         the expected type
     * @param  properties   the options (optimized as object array with hardcoded positions for properties)
     * @param  index        index of the property
     * @param  defaultValue optional default value
     * @return              the value converted to the expected type
     */
    protected <T> T property(Class<T> type, Object[] properties, int index, Object defaultValue) {
        Object value = properties == null || index >= properties.length ? null : properties[index];
        if (value == null) {
            value = defaultValue;
        }

        if (camelContext != null && value instanceof String str) {
            value = getCamelContext().resolvePropertyPlaceholders(str);
        }

        // if the type is not string based and the value is a bean reference, then we need to lookup
        // the bean from the registry
        if (value instanceof String && String.class != type) {
            String text = value.toString();

            if (camelContext != null && EndpointHelper.isReferenceParameter(text)) {
                Object obj;
                // special for a list where we refer to beans which can be either a list or a single element
                // so use Object.class as type
                if (type == List.class) {
                    obj = EndpointHelper.resolveReferenceListParameter(camelContext, text, Object.class);
                } else {
                    obj = EndpointHelper.resolveReferenceParameter(camelContext, text, type);
                }
                if (obj == null) {
                    // no bean found so throw an exception
                    throw new NoSuchBeanException(text, type.getName());
                }
                value = obj;
            } else if (type == long.class || type == Long.class || type == int.class || type == Integer.class) {
                Object obj = null;
                // string to long/int then it may be a duration where we can convert the value to milli seconds
                // it may be a time pattern, such as 5s for 5 seconds = 5000
                try {
                    long num = TimeUtils.toMilliSeconds(text);
                    if (type == int.class || type == Integer.class) {
                        // need to cast to int (if the value fits)
                        if (num >= Integer.MIN_VALUE && num <= Integer.MAX_VALUE) {
                            obj = (int) num;
                        }
                    } else {
                        obj = num;
                    }
                } catch (IllegalArgumentException e) {
                    // ignore
                }
                if (obj != null) {
                    value = obj;
                }
            }
        }

        // special for boolean values with string values as we only want to accept "true" or "false"
        if ((type == Boolean.class || type == boolean.class) && value instanceof String text) {
            if (!text.equalsIgnoreCase("true") && !text.equalsIgnoreCase("false")) {
                throw new IllegalArgumentException(
                        "Cannot convert the String value: " + value + " to type: " + type
                                                   + " as the value is not true or false");
            }
        }
        if (value == null) {
            return null;
        }
        TypeConverter converter = camelContext != null ? camelContext.getTypeConverter() : null;
        if (converter != null) {
            return converter.convertTo(type, value);
        }
        // no type converter is available (e.g. when using a bare CamelContext for tooling/validation
        // that has not been initialized) so return the value as-is
        return (T) value;
    }

}
