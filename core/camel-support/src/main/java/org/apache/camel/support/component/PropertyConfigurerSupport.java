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
package org.apache.camel.support.component;

import java.time.Duration;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.TimeUtils;

/**
 * Base class used by Camel Package Maven Plugin when it generates source code for fast property configurations via
 * {@link org.apache.camel.spi.PropertyConfigurer}.
 */
public abstract class PropertyConfigurerSupport {

    /**
     * A special magic value that are used by tooling such as camel-jbang export
     */
    public static final String MAGIC_VALUE = "@@CamelMagicValue@@";

    /**
     * Converts the property to the expected type
     *
     * @param  camelContext the camel context
     * @param  type         the expected type
     * @param  value        the value
     * @return              the value converted to the expected type
     */
    public static <T> T property(CamelContext camelContext, Class<T> type, Object value) {
        // if the type is not string based and the value is a bean reference, then we need to lookup
        // the bean from the registry (unless reference parameters are turned off for the current binding,
        // then the value is taken as given)
        if (value instanceof String && String.class != type) {
            String text = value.toString();

            if (EndpointHelper.isReferenceParameter(text) && !PropertyBindingSupport.isReferenceBindingDisabled()) {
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
                // skip duration conversion for magic export placeholder
                if (!MAGIC_VALUE.equals(text)) {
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
        }

        // special for boolean values with string values as we only want to accept "true" or "false"
        if ((type == Boolean.class || type == boolean.class) && value instanceof String text) {
            if (!MAGIC_VALUE.equals(value) && !text.equalsIgnoreCase("true") && !text.equalsIgnoreCase("false")) {
                throw new IllegalArgumentException(
                        "Cannot convert the String value: " + value + " to type: " + type
                                                   + " as the value is not true or false");
            }
        }

        if (value != null) {
            if (MAGIC_VALUE.equals(value)) {
                if (boolean.class == type || Boolean.class == type) {
                    return (T) Boolean.TRUE;
                } else if (int.class == type || Integer.class == type) {
                    return (T) Integer.valueOf(1);
                } else if (long.class == type || Long.class == type) {
                    return (T) Long.valueOf(1L);
                } else if (double.class == type || Double.class == type) {
                    return (T) Double.valueOf(1d);
                } else if (float.class == type || Float.class == type) {
                    return (T) Float.valueOf(1f);
                } else if (short.class == type || Short.class == type) {
                    return (T) Short.valueOf((short) 1);
                } else if (byte.class == type || Byte.class == type) {
                    return (T) Byte.valueOf((byte) 0);
                } else if (Duration.class == type) {
                    return (T) Duration.ofMillis(1);
                }
            }
            try {
                return camelContext.getTypeConverter().mandatoryConvertTo(type, value);
            } catch (NoTypeConversionAvailableException e) {
                if (type == Class.class && value instanceof String) {
                    // the class resolver did not find the class, which is also the case for:
                    // - a blank value (such as a placeholder that resolves to an empty value)
                    // - a nested class given as com.foo.Outer.Inner, as its class name is com.foo.Outer$Inner
                    // do not set the cause: PropertyBindingException reports the message of the deepest cause,
                    // which would hide this message
                    throw new IllegalArgumentException(
                            "Class '" + value + "' not found on the classpath (use the fully qualified class name)");
                }
                throw RuntimeCamelException.wrapRuntimeCamelException(e);
            }
        } else {
            return null;
        }
    }

}
