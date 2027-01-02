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
package org.apache.camel.support.builder;

import java.io.IOException;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Expression;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.NoSuchLanguageException;
import org.apache.camel.NoSuchPropertyException;
import org.apache.camel.NoSuchVariableException;
import org.apache.camel.Predicate;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.StreamCache;
import org.apache.camel.TypeConverter;
import org.apache.camel.spi.ClassResolver;
import org.apache.camel.spi.ExchangeFormatter;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.Registry;
import org.apache.camel.spi.UnitOfWork;
import org.apache.camel.support.ConstantExpressionAdapter;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ExpressionAdapter;
import org.apache.camel.support.GroupIterator;
import org.apache.camel.support.GroupTokenIterator;
import org.apache.camel.support.LanguageHelper;
import org.apache.camel.support.LanguageSupport;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.support.SingleInputTypedLanguageSupport;
import org.apache.camel.util.InetAddressUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.Jsoner;
import org.apache.camel.util.xml.pretty.XmlPrettyPrinter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.util.StringHelper.between;

/**
 * A helper class for working with <a href="http://camel.apache.org/expression.html">expressions</a>.
 */
public class ExpressionBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(ExpressionBuilder.class);

    /**
     * Trims the result of the given expression
     */
    public static Expression trimExpression(final Expression expression) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Object answer = expression.evaluate(exchange, Object.class);
                if (answer instanceof String str) {
                    answer = str.trim();
                }
                return answer;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
            }

            @Override
            public String toString() {
                return "trim(" + expression + ")";
            }
        };
    }

    /**
     * Returns an expression for the header value with the given name
     * <p>
     * Will fallback and look in properties if not found in headers.
     *
     * @param  headerName the name of the header the expression will return
     * @return            an expression object which will return the header value
     */
    public static Expression headerExpression(final String headerName) {
        return headerExpression(simpleExpression(headerName));
    }

    /**
     * Returns an expression for the header value with the given name
     * <p>
     * Will fallback and look in properties if not found in headers.
     *
     * @param  headerName the name of the header the expression will return
     * @param  mandatory  whether the header is mandatory and if not present an exception is thrown
     * @return            an expression object which will return the header value
     */
    public static Expression headerExpression(final String headerName, boolean mandatory) {
        return headerExpression(simpleExpression(headerName), mandatory);
    }

    /**
     * Returns an expression for the header value with the given name
     * <p>
     * Will fallback and look in properties if not found in headers.
     *
     * @param  headerName the name of the header the expression will return
     * @return            an expression object which will return the header value
     */
    public static Expression headerExpression(final Expression headerName) {
        return headerExpression(headerName, false);
    }

    /**
     * Returns an expression for the header value with the given name
     * <p>
     * Will fallback and look in properties if not found in headers.
     *
     * @param  headerName the name of the header the expression will return
     * @param  mandatory  whether the header is mandatory and if not present an exception is thrown
     * @return            an expression object which will return the header value
     */
    public static Expression headerExpression(final Expression headerName, final boolean mandatory) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String key = headerName.evaluate(exchange, String.class);
                Object answer = exchange.getIn().getHeader(key);
                if (answer == null) {
                    // fall back on a property
                    answer = exchange.getProperty(key);
                }
                if (mandatory && answer == null) {
                    throw RuntimeCamelException.wrapRuntimeCamelException(new NoSuchHeaderException(exchange, key, null));
                }
                return answer;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                headerName.init(context);
            }

            @Override
            public String toString() {
                return "header(" + headerName + ")";
            }
        };
    }

    /**
     * Returns an expression for the header value with the given name converted to the given type
     * <p>
     * Will fallback and look in properties if not found in headers.
     *
     * @param  headerName the name of the header the expression will return
     * @param  type       the type to convert to
     * @return            an expression object which will return the header value
     */
    public static <T> Expression headerExpression(final String headerName, final Class<T> type) {
        // the type is already known, so use it as-is instead of resolving it again by name (which cannot load
        // every array or nested class type)
        final Expression name = simpleExpression(headerName);
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return headerAs(exchange, name.evaluate(exchange, String.class), type);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                name.init(context);
            }

            @Override
            public String toString() {
                return "headerAs(" + name + ", " + type.getName() + ")";
            }
        };
    }

    /**
     * Returns an expression for the header value with the given name converted to the given type
     * <p>
     * Will fallback and look in properties if not found in headers.
     *
     * @param  headerName the name of the header the expression will return
     * @param  typeName   the type to convert to as a FQN class name
     * @return            an expression object which will return the header value
     */
    public static Expression headerExpression(final String headerName, final String typeName) {
        return headerExpression(simpleExpression(headerName), simpleExpression(typeName));
    }

    /**
     * Returns an expression for the header value with the given name converted to the given type
     * <p>
     * Will fallback and look in properties if not found in headers.
     *
     * @param  headerName the name of the header the expression will return
     * @param  typeName   the type to convert to as a FQN class name
     * @return            an expression object which will return the header value
     */
    public static Expression headerExpression(final Expression headerName, final Expression typeName) {
        return new ExpressionAdapter() {
            private ClassResolver classResolver;

            @Override
            public Object evaluate(Exchange exchange) {
                Class<?> type;
                try {
                    String text = typeName.evaluate(exchange, String.class);
                    type = classResolver.resolveMandatoryClass(text);
                } catch (ClassNotFoundException e) {
                    throw CamelExecutionException.wrapCamelExecutionException(exchange, e);
                }
                return headerAs(exchange, headerName.evaluate(exchange, String.class), type);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                headerName.init(context);
                typeName.init(context);
                classResolver = context.getClassResolver();
            }

            @Override
            public String toString() {
                return "headerAs(" + headerName + ", " + typeName + ")";
            }
        };
    }

    private static Object headerAs(Exchange exchange, String name, Class<?> type) {
        Object header = exchange.getIn().getHeader(name, type);
        if (header == null) {
            // fall back on a property
            header = exchange.getProperty(name, type);
        }
        return header;
    }

    /**
     * Returns an expression for the variable with the given name
     *
     * @param  variableName the name of the variable the expression will return
     * @return              an expression object which will return the variable value
     */
    public static Expression variableExpression(final String variableName) {
        return variableExpression(simpleExpression(variableName));
    }

    /**
     * Returns an expression for the variable with the given name
     *
     * @param  variableName the name of the variable the expression will return
     * @param  mandatory    whether the variable is mandatory and if not present an exception is thrown
     * @return              an expression object which will return the variable value
     */
    public static Expression variableExpression(final String variableName, boolean mandatory) {
        return variableExpression(simpleExpression(variableName), mandatory);
    }

    /**
     * Returns an expression for the variable with the given name
     *
     * @param  variableName the name of the variable the expression will return
     * @return              an expression object which will return the variable value
     */
    public static Expression variableExpression(final Expression variableName) {
        return variableExpression(variableName, false);
    }

    /**
     * Returns an expression for the variable with the given name
     *
     * @param  variableName the name of the variable the expression will return
     * @param  mandatory    whether the variable is mandatory and if not present an exception is thrown
     * @return              an expression object which will return the variable value
     */
    public static Expression variableExpression(final Expression variableName, final boolean mandatory) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String key = variableName.evaluate(exchange, String.class);
                Object answer = ExchangeHelper.getVariable(exchange, key);
                if (mandatory && answer == null) {
                    throw RuntimeCamelException.wrapRuntimeCamelException(new NoSuchVariableException(exchange, key));
                }
                return answer;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                variableName.init(context);
            }

            @Override
            public String toString() {
                return "variable(" + variableName + ")";
            }
        };
    }

    /**
     * Returns an expression for the variable with the given name converted to the given type
     *
     * @param  variableName the name of the variable the expression will return
     * @param  type         the type to convert to
     * @return              an expression object which will return the variable value
     */
    public static <T> Expression variableExpression(final String variableName, final Class<T> type) {
        // the type is already known, so use it as-is instead of resolving it again by name (which cannot load
        // every array or nested class type)
        final Expression name = simpleExpression(variableName);
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return variableAs(exchange, name.evaluate(exchange, String.class), type);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                name.init(context);
            }

            @Override
            public String toString() {
                return "variableAs(" + name + ", " + type.getName() + ")";
            }
        };
    }

    /**
     * Returns an expression for the variable with the given name converted to the given type
     *
     * @param  variableName the name of the variable the expression will return
     * @param  typeName     the type to convert to as a FQN class name
     * @return              an expression object which will return the header value
     */
    public static Expression variableExpression(final String variableName, final String typeName) {
        return variableExpression(simpleExpression(variableName), simpleExpression(typeName));
    }

    /**
     * Returns an expression for the variable with the given name converted to the given type
     *
     * @param  variableName the name of the variable the expression will return
     * @param  typeName     the type to convert to as a FQN class name
     * @return              an expression object which will return the header value
     */
    public static Expression variableExpression(final Expression variableName, final Expression typeName) {
        return new ExpressionAdapter() {
            private ClassResolver classResolver;

            @Override
            public Object evaluate(Exchange exchange) {
                Class<?> type;
                try {
                    String text = typeName.evaluate(exchange, String.class);
                    type = classResolver.resolveMandatoryClass(text);
                } catch (ClassNotFoundException e) {
                    throw CamelExecutionException.wrapCamelExecutionException(exchange, e);
                }
                return variableAs(exchange, variableName.evaluate(exchange, String.class), type);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                variableName.init(context);
                typeName.init(context);
                classResolver = context.getClassResolver();
            }

            @Override
            public String toString() {
                return "variableAs(" + variableName + ", " + typeName + ")";
            }
        };
    }

    private static Object variableAs(Exchange exchange, String name, Class<?> type) {
        Object value = ExchangeHelper.getVariable(exchange, name);
        if (value != null) {
            value = exchange.getContext().getTypeConverter().convertTo(type, value);
        }
        return value;
    }

    /**
     * Returns an expression for the inbound message headers
     *
     * @return an expression object which will return the inbound headers
     */
    public static Expression headersExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getIn().getHeaders();
            }

            @Override
            public String toString() {
                return "headers";
            }
        };
    }

    /**
     * Returns an expression for the size of the message headers
     */
    public static Expression headersSizeExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getIn().getHeaders().size();
            }

            @Override
            public String toString() {
                return "headers.size";
            }
        };
    }

    /**
     * Returns an expression for the {@link Exchange} variables
     *
     * @return an expression object which will return the variables
     */
    public static Expression variablesExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getVariables();
            }

            @Override
            public String toString() {
                return "variables";
            }
        };
    }

    /**
     * Returns an expression for the number of {@link Exchange} variables
     */
    public static Expression variablesSizeExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getVariables().size();
            }

            @Override
            public String toString() {
                return "variables.size";
            }
        };
    }

    /**
     * Returns an expression for the exchange pattern
     *
     * @see    Exchange#getPattern()
     * @return an expression object which will return the exchange pattern
     */
    public static Expression exchangePatternExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getPattern();
            }

            @Override
            public String toString() {
                return "exchangePattern";
            }
        };
    }

    /**
     * Returns an expression for an exception set on the exchange
     *
     * @see    Exchange#getException()
     * @return an expression object which will return the exception set on the exchange
     */
    public static Expression exchangeExceptionExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return LanguageHelper.exception(exchange);
            }

            @Override
            public String toString() {
                return "exchangeException";
            }
        };
    }

    /**
     * Returns an expression for an exception set on the exchange
     * <p>
     * Is used to get the caused exception that typically has been wrapped in some sort of Camel wrapper exception
     *
     * @param  type the exception type
     * @see         Exchange#getException(Class)
     * @return      an expression object which will return the exception set on the exchange
     */
    public static Expression exchangeExceptionExpression(final Class<Exception> type) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Exception exception = exchange.getException(type);
                if (exception == null) {
                    exception = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);
                    return ObjectHelper.getException(type, exception);
                }
                return exception;
            }

            @Override
            public String toString() {
                return "exchangeException[" + type + "]";
            }
        };
    }

    /**
     * Returns an expression for the type converter
     *
     * @return an expression object which will return the type converter
     */
    public static Expression typeConverterExpression() {
        return new ExpressionAdapter() {
            private TypeConverter typeConverter;

            @Override
            public Object evaluate(Exchange exchange) {
                return typeConverter;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                typeConverter = context.getTypeConverter();
            }

            @Override
            public String toString() {
                return "typeConverter";
            }
        };
    }

    /**
     * Returns an expression for the {@link org.apache.camel.spi.Registry}
     *
     * @return an expression object which will return the registry
     */
    public static Expression registryExpression() {
        return new ExpressionAdapter() {
            private Registry registry;

            @Override
            public Object evaluate(Exchange exchange) {
                return registry;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                registry = context.getRegistry();
            }

            @Override
            public String toString() {
                return "registry";
            }
        };
    }

    /**
     * Returns an expression for lookup a bean in the {@link org.apache.camel.spi.Registry}
     *
     * @return an expression object which will return the bean
     */
    public static Expression refExpression(final String ref) {
        if (LanguageSupport.hasSimpleFunction(ref)) {
            return refExpression(simpleExpression(ref));
        } else {
            return refExpression(constantExpression(ref));
        }
    }

    /**
     * Returns an expression for lookup a bean in the {@link org.apache.camel.spi.Registry}
     *
     * @return an expression object which will return the bean
     */
    public static Expression refExpression(final Expression ref) {
        return new ExpressionAdapter() {
            private Registry registry;

            @Override
            public Object evaluate(Exchange exchange) {
                String text = ref.evaluate(exchange, String.class);
                if (text != null) {
                    return registry.lookupByName(text);
                } else {
                    return null;
                }
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                ref.init(context);
                registry = context.getRegistry();
            }

            @Override
            public String toString() {
                return "ref(" + ref + ")";
            }
        };
    }

    /**
     * Returns an expression for the {@link CamelContext}
     *
     * @return an expression object which will return the camel context
     */
    public static Expression camelContextExpression() {
        return new ExpressionAdapter() {
            private CamelContext context;

            @Override
            public Object evaluate(Exchange exchange) {
                return context;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                this.context = context;
            }

            @Override
            public String toString() {
                return "camelContext";
            }
        };
    }

    /**
     * Returns an expression for the {@link CamelContext} name
     *
     * @return an expression object which will return the camel context name
     */
    public static Expression camelContextNameExpression() {
        return new ConstantExpressionAdapter() {
            private String name;

            @Override
            public Object evaluate(Exchange exchange) {
                return name;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                name = context.getName();
                setValue(name);
            }

            @Override
            public String toString() {
                return "camelContextName";
            }
        };
    }

    /**
     * Returns an expression for an exception message set on the exchange
     *
     * @return an expression object which will return the exception message set on the exchange
     */
    public static Expression exchangeExceptionMessageExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Exception exception = exchange.getException();
                if (exception == null) {
                    exception = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);
                }
                return exception != null ? exception.getMessage() : null;
            }

            @Override
            public String toString() {
                return "exchangeExceptionMessage";
            }
        };
    }

    /**
     * Returns an expression for an exception stacktrace set on the exchange
     *
     * @return an expression object which will return the exception stacktrace set on the exchange
     */
    public static Expression exchangeExceptionStackTraceExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return LanguageHelper.exceptionStacktrace(exchange);
            }

            @Override
            public String toString() {
                return "exchangeExceptionStackTrace";
            }
        };
    }

    /**
     * Returns an expression for the property value of exchange with the given name
     *
     * @param  propertyName the name of the property the expression will return
     * @return              an expression object which will return the property value
     */
    public static Expression exchangePropertyExpression(final String propertyName) {
        return exchangePropertyExpression(simpleExpression(propertyName));
    }

    /**
     * Returns an expression for the property value of exchange with the given name
     *
     * @param  propertyName the name of the property the expression will return
     * @param  mandatory    whether the property is mandatory and if not present an exception is thrown
     * @return              an expression object which will return the property value
     */
    public static Expression exchangePropertyExpression(final String propertyName, boolean mandatory) {
        return exchangePropertyExpression(simpleExpression(propertyName), mandatory);
    }

    /**
     * Returns an expression for the property value of exchange with the given name
     *
     * @param  propertyName the name of the property the expression will return
     * @return              an expression object which will return the property value
     */
    public static Expression exchangePropertyExpression(final Expression propertyName) {
        return exchangePropertyExpression(propertyName, false);
    }

    /**
     * Returns an expression for the property value of exchange with the given name
     *
     * @param  propertyName the name of the property the expression will return
     * @param  mandatory    whether the property is mandatory and if not present an exception is thrown
     * @return              an expression object which will return the property value
     */
    public static Expression exchangePropertyExpression(final Expression propertyName, final boolean mandatory) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String key = propertyName.evaluate(exchange, String.class);
                Object answer = exchange.getProperty(key);
                if (mandatory && answer == null) {
                    throw RuntimeCamelException.wrapRuntimeCamelException(new NoSuchPropertyException(exchange, key));
                }
                return answer;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                propertyName.init(context);
            }

            @Override
            public String toString() {
                return "exchangeProperty(" + propertyName + ")";
            }
        };
    }

    /**
     * Returns an expression for the exchange properties of exchange
     *
     * @return an expression object which will return the exchange properties
     */
    public static Expression exchangePropertiesExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getProperties();
            }

            @Override
            public String toString() {
                return "exchangeProperties";
            }
        };
    }

    /**
     * Returns an expression for the properties of the camel context
     *
     * @return an expression object which will return the properties
     */
    public static Expression camelContextPropertiesExpression() {
        return new ExpressionAdapter() {
            private Map<String, String> globalOptions;

            @Override
            public Object evaluate(Exchange exchange) {
                return globalOptions;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                globalOptions = context.getGlobalOptions();
            }

            @Override
            public String toString() {
                return "camelContextProperties";
            }
        };
    }

    /**
     * Returns an expression for the property value of the camel context with the given name
     *
     * @param  propertyName the name of the property the expression will return
     * @return              an expression object which will return the property value
     */
    public static Expression camelContextPropertyExpression(final String propertyName) {
        return camelContextPropertyExpression(simpleExpression(propertyName));
    }

    /**
     * Returns an expression for the property value of the camel context with the given name
     *
     * @param  propertyName the name of the property the expression will return
     * @return              an expression object which will return the property value
     */
    public static Expression camelContextPropertyExpression(final Expression propertyName) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String text = propertyName.evaluate(exchange, String.class);
                return exchange.getContext().getGlobalOption(text);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                propertyName.init(context);
            }

            @Override
            public String toString() {
                return "camelContextProperty(" + propertyName + ")";
            }
        };
    }

    /**
     * Returns an expression for a system property value with the given name
     *
     * @param  propertyName the name of the system property the expression will return
     * @return              an expression object which will return the system property value
     */
    public static Expression systemPropertyExpression(final String propertyName) {
        return systemPropertyExpression(propertyName, null);
    }

    /**
     * Returns an expression for a system property value with the given name
     *
     * @param  propertyName the name of the system property the expression will return
     * @param  defaultValue default value to return if no system property exists
     * @return              an expression object which will return the system property value
     */
    public static Expression systemPropertyExpression(
            final String propertyName,
            final String defaultValue) {
        Expression exprName = simpleExpression(propertyName);
        Expression exprDefault = simpleExpression(defaultValue);
        return systemPropertyExpression(exprName, exprDefault);
    }

    /**
     * Returns an expression for a system property value with the given name
     *
     * @param  exprName     the name of the system property the expression will return
     * @param  defaultValue default value to return if no system property exists
     * @return              an expression object which will return the system property value
     */
    public static Expression systemPropertyExpression(
            final Expression exprName,
            final Expression defaultValue) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String text = exprName.evaluate(exchange, String.class);
                String text2 = defaultValue.evaluate(exchange, String.class);
                return System.getProperty(text, text2);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                exprName.init(context);
                defaultValue.init(context);
            }

            @Override
            public String toString() {
                return "systemProperty(" + exprName + ")";
            }
        };
    }

    /**
     * Returns an expression for a system environment value with the given name
     *
     * @param  propertyName the name of the system environment the expression will return
     * @return              an expression object which will return the system property value
     */
    public static Expression systemEnvironmentExpression(final String propertyName) {
        return systemEnvironmentExpression(propertyName, null);
    }

    /**
     * Returns an expression for a system environment value with the given name
     *
     * @param  propertyName the name of the system environment the expression will return
     * @param  defaultValue default value to return if no system environment exists
     * @return              an expression object which will return the system environment value
     */
    public static Expression systemEnvironmentExpression(
            final String propertyName,
            final String defaultValue) {
        Expression exprName = simpleExpression(propertyName);
        Expression expDefault = simpleExpression(defaultValue);
        return systemEnvironmentExpression(exprName, expDefault);
    }

    /**
     * Returns an expression for a system environment value with the given name
     *
     * @param  propertyName the name of the system environment the expression will return
     * @param  defaultValue default value to return if no system environment exists
     * @return              an expression object which will return the system environment value
     */
    public static Expression systemEnvironmentExpression(
            final Expression propertyName,
            final Expression defaultValue) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String text = propertyName.evaluate(exchange, String.class);
                String answer = LanguageHelper.sysenv(text);

                if (answer == null) {
                    answer = defaultValue.evaluate(exchange, String.class);
                }
                return answer;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                propertyName.init(context);
                defaultValue.init(context);
            }

            @Override
            public String toString() {
                return "systemEnvironment(" + propertyName + ")";
            }
        };
    }

    /**
     * Returns an expression for the constant value
     *
     * @param  value the value the expression will return
     * @return       an expression object which will return the constant value
     */
    public static Expression constantExpression(final Object value) {
        return new ConstantExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return value;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                setValue(value);
            }

            @Override
            public String toString() {
                return String.valueOf(value);
            }
        };
    }

    /**
     * Returns an expression for the constant value, optionally resolving property placeholders ({@code {{...}}}).
     * <p>
     * A constant written in the route is route text, so its property placeholders are resolved once, when the route is
     * built. A single-valued constant written as text is resolved by the reifier; this overload brings the same
     * build-time resolution to a constant given as a String, or as a collection or array of Strings (for example
     * {@code constant(List.of("mock:{{a}}", "mock:b"))}), by resolving each String value when the expression is
     * initialized. A non-String value, and a non-String element, is returned unchanged.
     *
     * @param  value                       the value the expression will return
     * @param  resolvePropertyPlaceholders whether to resolve property placeholders in the String value(s)
     * @return                             an expression object which will return the constant value
     */
    public static Expression constantExpression(final Object value, final boolean resolvePropertyPlaceholders) {
        if (!resolvePropertyPlaceholders) {
            return constantExpression(value);
        }
        return new ConstantExpressionAdapter() {
            private Object answer = value;

            @Override
            public Object evaluate(Exchange exchange) {
                return answer;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                answer = resolveConstantPlaceholders(context, value);
                setValue(answer);
            }

            @Override
            public String toString() {
                return String.valueOf(answer);
            }
        };
    }

    private static Object resolveConstantPlaceholders(CamelContext context, Object value) {
        if (value instanceof String str) {
            return context.resolvePropertyPlaceholders(str);
        } else if (value instanceof Collection<?> collection) {
            // keep the original value (and its type) when there is nothing to resolve
            if (collection.stream().noneMatch(ExpressionBuilder::isPropertyPlaceholder)) {
                return value;
            }
            List<Object> answer = new ArrayList<>(collection.size());
            for (Object element : collection) {
                answer.add(element instanceof String str ? context.resolvePropertyPlaceholders(str) : element);
            }
            return answer;
        } else if (value instanceof Object[] array) {
            if (Arrays.stream(array).noneMatch(ExpressionBuilder::isPropertyPlaceholder)) {
                return value;
            }
            Object[] answer = new Object[array.length];
            for (int i = 0; i < array.length; i++) {
                Object element = array[i];
                answer[i] = element instanceof String str ? context.resolvePropertyPlaceholders(str) : element;
            }
            return answer;
        }
        return value;
    }

    private static boolean isPropertyPlaceholder(Object element) {
        return element instanceof String str && str.contains(PropertiesComponent.PREFIX_TOKEN);
    }

    /**
     * Returns an expression for evaluating the expression/predicate using the given language
     *
     * @param  languageName the language name
     * @param  language     the language
     * @param  expression   the expression or predicate
     * @return              an expression object which will evaluate the expression/predicate using the given language
     */
    public static Expression languageExpression(final String languageName, final Language language, final String expression) {
        return new ExpressionAdapter() {
            private Expression exp;

            @Override
            public void init(CamelContext context) {
                super.init(context);
                exp = language.createExpression(expression);
                exp.init(context);
            }

            @Override
            public Object evaluate(Exchange exchange) {
                return exp.evaluate(exchange, Object.class);
            }

            @Override
            public String toString() {
                return languageName + "(" + expression + ")";
            }
        };
    }

    /**
     * Returns an expression for evaluating the expression/predicate using the given language
     *
     * @param  expression the expression or predicate
     * @return            an expression object which will evaluate the expression/predicate using the given language
     */
    public static Expression languageExpression(final String language, final String expression) {
        return new ExpressionAdapter() {
            private Expression expr;
            private Predicate pred;

            @Override
            public Object evaluate(Exchange exchange) {
                return expr.evaluate(exchange, Object.class);
            }

            @Override
            public boolean matches(Exchange exchange) {
                return pred.matches(exchange);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                Language lan = context.resolveLanguage(language);
                if (lan != null) {
                    pred = lan.createPredicate(expression);
                    pred.init(context);
                    expr = lan.createExpression(expression);
                    expr.init(context);
                } else {
                    throw new NoSuchLanguageException(language);
                }
            }

            @Override
            public String toString() {
                return "language[" + language + ":" + expression + "]";
            }
        };
    }

    /**
     * Returns an expression for evaluating the expression/predicate using the given language
     *
     * @param  expression the expression providing the input
     * @param  language   the language
     * @param  value      the value to use for evaluation
     * @return            an expression object which will evaluate the expression/predicate using the given language
     */
    public static Expression languageExpression(
            final Expression expression, final String language, final String value, Class<?> resultType) {
        return new ExpressionAdapter() {
            private Expression expr;
            private Predicate pred;

            @Override
            public Object evaluate(Exchange exchange) {
                Object result = expression.evaluate(exchange, Object.class);
                if (result != null) {
                    Exchange dummy = new DefaultExchange(exchange);
                    dummy.getMessage().setBody(result);
                    return expr.evaluate(dummy, resultType);
                }
                return null;
            }

            @Override
            public boolean matches(Exchange exchange) {
                Object result = expression.evaluate(exchange, Object.class);
                if (result != null) {
                    Exchange dummy = new DefaultExchange(exchange);
                    dummy.getMessage().setBody(result);
                    return pred.matches(dummy);
                }
                return false;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
                Language lan = context.resolveLanguage(language);
                if (lan != null) {
                    pred = lan.createPredicate(value);
                    pred.init(context);
                    expr = lan.createExpression(value);
                    expr.init(context);
                    PropertyBindingSupport.build().bind(context, expr, "resultQName", "string");
                } else {
                    throw new NoSuchLanguageException(language);
                }
            }

            @Override
            public String toString() {
                return language + "(" + expression + ")";
            }
        };
    }

    /**
     * Returns an expression for evaluating the expression/predicate using the given language
     *
     * @param  expression the expression or predicate
     * @param  source     Source to use, instead of message body. You can prefix with variable:, header:, or property:
     *                    to specify kind of source. Otherwise, the source is assumed to be a variable. Use empty or
     *                    null to use default source, which is the message body.
     * @return            an expression object which will evaluate the expression/predicate using the given language
     */
    public static Expression singleInputLanguageExpression(
            final String language, final String expression, final String source) {
        return new ExpressionAdapter() {
            private Expression expr;
            private Predicate pred;

            @Override
            public Object evaluate(Exchange exchange) {
                return expr.evaluate(exchange, Object.class);
            }

            @Override
            public boolean matches(Exchange exchange) {
                return pred.matches(exchange);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                Language lan = context.resolveLanguage(language);
                if (lan != null) {
                    if (source != null && lan instanceof SingleInputTypedLanguageSupport sil) {
                        Expression input = ExpressionBuilder.singleInputExpression(source);
                        expr = sil.createExpression(input, expression, null);
                        expr.init(context);
                        pred = PredicateBuilder.toPredicate(expr);
                        pred.init(context);
                    } else {
                        pred = lan.createPredicate(expression);
                        pred.init(context);
                        expr = lan.createExpression(expression);
                        expr.init(context);
                    }
                } else {
                    throw new NoSuchLanguageException(language);
                }
            }

            @Override
            public String toString() {
                return "language[" + language + ":" + expression + "]";
            }
        };
    }

    /**
     * Returns the expression for the exchanges inbound message body
     */
    public static Expression bodyExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getIn().getBody();
            }

            @Override
            public String toString() {
                return "body";
            }
        };
    }

    /**
     * Returns the expression for the original incoming message body
     */
    public static Expression originalBodyExpression() {
        return new ExpressionAdapter() {

            private boolean enabled;

            @Override
            public Object evaluate(Exchange exchange) {
                if (enabled) {
                    UnitOfWork uow = exchange.getUnitOfWork();
                    if (uow != null) {
                        Message msg = uow.getOriginalInMessage();
                        if (msg != null) {
                            Object body = msg.getBody();
                            if (body instanceof StreamCache sc) {
                                // the original body may be the same stream cache as the current body, which may
                                // have been read already, so reset it to read it from the start
                                try {
                                    sc.reset();
                                } catch (RuntimeException e) {
                                    // for example the spool file may have been deleted already
                                    LOG.debug(
                                            "Cannot reset the stream cache of the original message body: {}. This exception is ignored.",
                                            e.getMessage(), e);
                                }
                            }
                            return body;
                        }
                    }
                }
                return null;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                this.enabled = context.isAllowUseOriginalMessage();
            }

            @Override
            public String toString() {
                return "originalBody";
            }
        };
    }

    /**
     * Returns a functional expression for the exchanges inbound message body
     */
    public static Expression bodyExpression(final Function<Object, Object> function) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return function.apply(
                        exchange.getIn().getBody());
            }

            @Override
            public String toString() {
                return "bodyExpression";
            }
        };
    }

    /**
     * Returns a functional expression for the exchanges inbound message body and headers
     */
    public static Expression bodyExpression(final BiFunction<Object, Map<String, Object>, Object> function) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return function.apply(
                        exchange.getIn().getBody(),
                        exchange.getIn().getHeaders());
            }

            @Override
            public String toString() {
                return "bodyExpression";
            }
        };
    }

    /**
     * Returns a functional expression for the exchanges inbound message body converted to a desired type
     */
    public static <T> Expression bodyExpression(final Class<T> bodyType, final Function<T, Object> function) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return function.apply(
                        exchange.getIn().getBody(bodyType));
            }

            @Override
            public String toString() {
                return "bodyExpression (" + bodyType + ")";
            }
        };
    }

    /**
     * Returns a functional expression for the exchanges inbound message body converted to a desired type and headers
     */
    public static <
            T> Expression bodyExpression(final Class<T> bodyType, final BiFunction<T, Map<String, Object>, Object> function) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return function.apply(
                        exchange.getIn().getBody(bodyType),
                        exchange.getIn().getHeaders());
            }

            @Override
            public String toString() {
                return "bodyExpression (" + bodyType + ")";
            }
        };
    }

    /**
     * Returns the expression for the exchanges inbound message body converted to the given type
     */
    public static <T> Expression bodyExpression(final Class<T> type) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getIn().getBody(type);
            }

            @Override
            public String toString() {
                return "bodyAs[" + type.getName() + "]";
            }
        };
    }

    /**
     * Returns the expression for the exchanges inbound message body converted to the given type
     */
    public static Expression bodyExpression(final String name) {
        return bodyExpression(simpleExpression(name));
    }

    /**
     * Returns the expression for the exchanges inbound message body converted to the given type
     */
    public static Expression bodyExpression(final Expression name) {
        return new ExpressionAdapter() {
            private ClassResolver classResolver;

            @Override
            public Object evaluate(Exchange exchange) {
                Class<?> type;
                try {
                    String text = name.evaluate(exchange, String.class);
                    type = classResolver.resolveMandatoryClass(text);
                } catch (ClassNotFoundException e) {
                    throw CamelExecutionException.wrapCamelExecutionException(exchange, e);
                }
                return exchange.getIn().getBody(type);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                name.init(context);
                classResolver = context.getClassResolver();
            }

            @Override
            public String toString() {
                return "bodyAs[" + name + "]";
            }
        };
    }

    /**
     * Creates a source {@link Expression} for languages that can accept input from other sources than the message body.
     *
     * @param  source Source to use, instead of message body. You can prefix with variable:, header:, property:, or
     *                exchangeProperty: to specify kind of source. Otherwise, the source is assumed to be a variable.
     *                Use empty or null to use default source, which is the message body.
     * @return        a variable expression if {@code variableName} is not empty, a header expression if
     *                {@code headerName} is not empty, otherwise a property expression if {@code propertyName} is not
     *                empty or finally a body expression.
     */
    public static Expression singleInputExpression(String source) {
        final Expression exp;
        if (source == null || source.isEmpty()) {
            exp = bodyExpression();
        } else if (source.startsWith("header:")) {
            exp = headerExpression(source.substring(7), true);
        } else if (source.startsWith("property:")) {
            exp = exchangePropertyExpression(source.substring(9), true);
        } else if (source.startsWith("exchangeProperty:")) {
            exp = exchangePropertyExpression(source.substring(17), true);
        } else {
            if (source.startsWith("variable:")) {
                source = source.substring(9);
            }
            exp = variableExpression(source, true);
        }
        return exp;
    }

    /**
     * Returns the expression for the current thread id
     */
    public static Expression threadIdExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return Thread.currentThread().threadId();
            }

            @Override
            public String toString() {
                return "threadId";
            }
        };
    }

    /**
     * Returns the expression for the current thread name
     */
    public static Expression threadNameExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return Thread.currentThread().getName();
            }

            @Override
            public String toString() {
                return "threadName";
            }
        };
    }

    /**
     * Returns the expression for the local hostname
     */
    public static Expression hostnameExpression() {
        return new ConstantExpressionAdapter() {
            private String hostname;

            @Override
            public Object evaluate(Exchange exchange) {
                return hostname;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                hostname = InetAddressUtil.getLocalHostNameSafe();
                setValue(hostname);
            }

            @Override
            public String toString() {
                return "hostname";
            }
        };
    }

    /**
     * Returns the expression for the current step id (if any)
     */
    public static Expression stepIdExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getProperty(ExchangePropertyKey.STEP_ID);
            }

            @Override
            public String toString() {
                return "stepId";
            }
        };
    }

    /**
     * Returns the expression for the exchange's inbound message body converted to the given type.
     * <p>
     * Does <b>not</b> allow null bodies.
     */
    public static <T> Expression mandatoryBodyExpression(final Class<T> type) {
        return mandatoryBodyExpression(type, false);
    }

    /**
     * Returns the expression for the exchanges inbound message body converted to the given type
     *
     * @param type            the type
     * @param nullBodyAllowed whether null bodies is allowed and if so a null is returned, otherwise an exception is
     *                        thrown
     */
    public static <T> Expression mandatoryBodyExpression(final Class<T> type, final boolean nullBodyAllowed) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                if (nullBodyAllowed) {
                    if (exchange.getIn().getBody() == null) {
                        return null;
                    }
                }

                try {
                    return exchange.getIn().getMandatoryBody(type);
                } catch (InvalidPayloadException e) {
                    throw CamelExecutionException.wrapCamelExecutionException(exchange, e);
                }
            }

            @Override
            public String toString() {
                return "mandatoryBodyAs[" + type.getName() + "]";
            }
        };
    }

    /**
     * Returns the expression for the exchanges inbound message body type
     */
    public static Expression bodyTypeExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Object body = exchange.getIn().getBody();
                return body != null ? body.getClass() : null;
            }

            @Override
            public String toString() {
                return "bodyType";
            }
        };
    }

    /**
     * Returns the expression for the exchange
     */
    public static Expression exchangeExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange;
            }

            @Override
            public String toString() {
                return "exchange";
            }
        };
    }

    /**
     * Dumps the exchange for logging purpose (uses {@link ExchangeFormatter} to format the output).
     */
    public static Expression logExchange() {
        return new ExpressionAdapter() {
            private ExchangeFormatter formatter;

            @Override
            public void init(CamelContext context) {
                super.init(context);
                this.formatter = LanguageHelper.getOrCreateExchangeFormatter(context, null);
            }

            @Override
            public Object evaluate(Exchange exchange) {
                return formatter.format(exchange);
            }

            @Override
            public String toString() {
                return "logExchange";
            }
        };
    }

    /**
     * Returns a functional expression for the exchange
     */
    public static Expression exchangeExpression(final Function<Exchange, Object> function) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return function.apply(exchange);
            }

            @Override
            public String toString() {
                return "exchangeExpression";
            }
        };
    }

    /**
     * Returns the expression for the IN message
     */
    public static Expression messageExpression() {
        return inMessageExpression();
    }

    /**
     * Returns the expression for the message converted to the given type
     */
    public static Expression messageExpression(final String name) {
        return messageExpression(simpleExpression(name));
    }

    /**
     * Returns the expression for the message converted to the given type
     */
    public static Expression messageExpression(final Expression name) {
        return new ExpressionAdapter() {
            private ClassResolver classResolver;

            @Override
            public Object evaluate(Exchange exchange) {
                Class<?> type;
                try {
                    String text = name.evaluate(exchange, String.class);
                    type = classResolver.resolveMandatoryClass(text);
                } catch (ClassNotFoundException e) {
                    throw CamelExecutionException.wrapCamelExecutionException(exchange, e);
                }
                return exchange.getMessage(type);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                name.init(context);
                classResolver = context.getClassResolver();
            }

            @Override
            public String toString() {
                return "messageAs[" + name + "]";
            }
        };
    }

    /**
     * Returns a functional expression for the IN message
     */
    public static Expression messageExpression(final Function<Message, Object> function) {
        return inMessageExpression(function);
    }

    /**
     * Returns the expression for the IN message
     */
    public static Expression inMessageExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getIn();
            }

            @Override
            public String toString() {
                return "inMessage";
            }
        };
    }

    /**
     * Returns a functional expression for the IN message
     */
    public static Expression inMessageExpression(final Function<Message, Object> function) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return function.apply(exchange.getIn());
            }

            @Override
            public String toString() {
                return "inMessageExpression";
            }
        };
    }

    /**
     * Returns an expression which converts the given expression to the given type
     */
    public static Expression convertToExpression(final Expression expression, final Class<?> type) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                if (type != null) {
                    return expression.evaluate(exchange, type);
                } else {
                    return expression.evaluate(exchange, Object.class);
                }
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
            }

            @Override
            public String toString() {
                return String.valueOf(expression);
            }
        };
    }

    /**
     * Returns an expression which converts the given expression to the given type the type expression is evaluated to
     */
    public static Expression convertToExpression(final Expression expression, final Expression type) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Object result = type.evaluate(exchange, Object.class);
                if (result != null) {
                    return expression.evaluate(exchange, result.getClass());
                } else {
                    return expression.evaluate(exchange, Object.class);
                }
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
                type.init(context);
            }

            @Override
            public String toString() {
                return String.valueOf(expression);
            }
        };
    }

    /**
     * Returns an expression for one value of the <code>in</code> operator, which is compared for equality with the
     * value of the left expression.
     * <p>
     * When the left value is a number, a number is returned as is, and a String with a decimal number is returned as a
     * {@link BigDecimal}, so the values are compared by their numeric values (such as <code>2</code> and
     * <code>2.5</code>, which are not equal). Converting them to the type of the left value first could drop the
     * decimals or wrap a long that does not fit in an int. Otherwise the value is converted to the type of the left
     * value, as by {@link #convertToExpression(Expression, Expression)}.
     *
     * @param  value the expression for the value in the list of the in operator
     * @param  left  the left expression
     * @return       the expression for the value to compare with the left value
     */
    public static Expression inValueExpression(final Expression value, final Expression left) {
        final Expression converted = convertToExpression(value, left);
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Object leftValue = left.evaluate(exchange, Object.class);
                if (leftValue instanceof Number) {
                    Object rightValue = value.evaluate(exchange, Object.class);
                    if (rightValue instanceof Number) {
                        return rightValue;
                    }
                    if (rightValue instanceof String text) {
                        BigDecimal number = decimalOrNull(text);
                        if (number != null) {
                            return number;
                        }
                    }
                    if (rightValue == null) {
                        return null;
                    }
                    // not a number, so convert to the type of the left value as before
                    return exchange.getContext().getTypeConverter().convertTo(leftValue.getClass(), exchange, rightValue);
                }
                return converted.evaluate(exchange, Object.class);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                converted.init(context);
            }

            @Override
            public String toString() {
                return String.valueOf(value);
            }
        };
    }

    private static BigDecimal decimalOrNull(String text) {
        String number = text.trim();
        if (number.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(number);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Returns a tokenize expression which will tokenize the string with the given token. The token is matched as
     * literal text, use {@link #regexTokenizeExpression(Expression, String)} for a regular expression.
     */
    public static Expression tokenizeExpression(
            final Expression expression,
            final String token) {
        return tokenizeExpression(expression, simpleExpression(token));
    }

    /**
     * Returns a tokenize expression which will tokenize the string with the given token. The token is matched as
     * literal text, use {@link #regexTokenizeExpression(Expression, String)} for a regular expression.
     */
    public static Expression tokenizeExpression(
            final Expression expression,
            final Expression token) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String text = token.evaluate(exchange, String.class);
                Object value = expression.evaluate(exchange, Object.class);
                // the scanner is regular expression based, so quote the token to match it as literal text
                return ExchangeHelper.getScanner(exchange, value, text != null ? Pattern.quote(text) : null);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
                token.init(context);
            }

            @Override
            public String toString() {
                return "tokenize(" + expression + ", " + token + ")";
            }
        };
    }

    /**
     * Returns an expression that skips the first element
     */
    public static Expression skipFirstExpression(final Expression expression) {
        return new ExpressionAdapter() {
            private TypeConverter typeConverter;

            @Override
            public Object evaluate(Exchange exchange) {
                Object value = expression.evaluate(exchange, Object.class);
                Iterator<?> it = typeConverter.tryConvertTo(Iterator.class, exchange, value);
                if (it != null) {
                    // skip first (there is nothing to skip when there is no content)
                    if (it.hasNext()) {
                        it.next();
                    }
                    return it;
                } else {
                    return value;
                }
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
                typeConverter = context.getTypeConverter();
            }

            @Override
            public String toString() {
                return "skipFirst(" + expression + ")";
            }
        };
    }

    /**
     * Returns a tokenize expression which will tokenize the string with the given regex
     */
    public static Expression regexTokenizeExpression(
            final Expression expression,
            final String regexTokenizer) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Object value = expression.evaluate(exchange, Object.class);
                return ExchangeHelper.getScanner(exchange, value, regexTokenizer);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
            }

            @Override
            public String toString() {
                return "regexTokenize(" + expression + ", " + regexTokenizer + ")";
            }
        };
    }

    public static Expression groupXmlIteratorExpression(final Expression expression, final String group) {
        return groupXmlIteratorExpression(expression, group, false);
    }

    public static Expression groupXmlIteratorExpression(
            final Expression expression, final String group, final boolean skipFirst) {
        return new ExpressionAdapter() {
            private Expression groupExp;

            @Override
            public Object evaluate(Exchange exchange) {
                // evaluate expression as iterator
                Iterator<?> it = expression.evaluate(exchange, Iterator.class);
                ObjectHelper.notNull(it,
                        "expression: " + expression + " evaluated on " + exchange + " must return an java.util.Iterator");
                // must use GroupTokenIterator in xml mode as we want to concat the xml parts into a single message
                // the group can be a simple expression so evaluate it as a number
                int parts = evaluateGroup(groupExp, group, exchange);
                return new GroupTokenIterator(exchange, it, null, parts, skipFirst);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
                groupExp = context.resolveLanguage("simple").createExpression(group);
                groupExp.init(context);
            }

            @Override
            public String toString() {
                return "group " + expression + " " + group + " times";
            }
        };
    }

    public static Expression groupIteratorExpression(
            final Expression expression, final String token, final String group, final boolean skipFirst) {
        return new ExpressionAdapter() {
            private Expression groupExp;

            @Override
            public Object evaluate(Exchange exchange) {
                // evaluate expression as iterator
                Iterator<?> it = expression.evaluate(exchange, Iterator.class);
                ObjectHelper.notNull(it,
                        "expression: " + expression + " evaluated on " + exchange + " must return an java.util.Iterator");
                // the group can be a simple expression so evaluate it as a number
                int parts = evaluateGroup(groupExp, group, exchange);
                if (token != null) {
                    return new GroupTokenIterator(exchange, it, token, parts, skipFirst);
                } else {
                    return new GroupIterator(it, parts);
                }
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
                groupExp = context.resolveLanguage("simple").createExpression(group);
                groupExp.init(context);
            }

            @Override
            public String toString() {
                return "group " + expression + " " + group + " times";
            }
        };
    }

    private static int evaluateGroup(Expression groupExp, String group, Exchange exchange) {
        // evaluate once so an expression with side effects (such as a bean call) runs only once
        Object value = groupExp.evaluate(exchange, Object.class);
        if (value == null) {
            throw new RuntimeExchangeException(
                    "Group evaluated as null, must be evaluated as a positive Integer value from expression: " + group,
                    exchange);
        }
        Integer parts = exchange.getContext().getTypeConverter().convertTo(Integer.class, exchange, value);
        if (parts == null) {
            throw new RuntimeExchangeException(
                    "Group must be evaluated as a positive Integer value from expression: " + group
                                               + ", but got type " + value.getClass().getName() + " (" + value + ")",
                    exchange);
        }
        if (parts <= 0) {
            throw new RuntimeExchangeException("Group must be a positive number, was: " + parts, exchange);
        }
        return parts;
    }

    public static Expression joinExpression(final Expression expression, final String separator, final String prefix) {
        return new ExpressionAdapter() {
            private TypeConverter converter;

            @Override
            public Object evaluate(Exchange exchange) {
                // evaluate expression as iterator
                Iterator<?> it = expression.evaluate(exchange, Iterator.class);
                ObjectHelper.notNull(it,
                        "expression: " + expression + " evaluated on " + exchange + " must return an java.util.Iterator");

                StringBuilder sb = new StringBuilder(128);
                boolean first = true;
                while (it.hasNext()) {
                    Object o = it.next();
                    if (o != null) {
                        String s = converter.tryConvertTo(String.class, exchange, o);
                        if (s != null) {
                            // an empty element is still an element that is separated from the others
                            if (!first) {
                                sb.append(separator);
                            }
                            first = false;
                            if (prefix != null) {
                                sb.append(prefix);
                            }
                            sb.append(s);
                        }
                    }
                }

                return sb.toString();
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
                converter = context.getTypeConverter();
            }

            @Override
            public String toString() {
                if (prefix != null) {
                    return "join(" + expression + "," + separator + "," + prefix + ")";
                } else {
                    return "join(" + expression + "," + separator + ")";
                }
            }
        };
    }

    /**
     * Returns a sort expression which will sort the expression with the given comparator.
     * <p>
     * The expression is evaluated as a {@link List} object to allow sorting.
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    public static Expression sortExpression(final Expression expression, final Comparator comparator) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                List<?> list = expression.evaluate(exchange, List.class);
                list.sort(comparator);
                return list;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
            }

            @Override
            public String toString() {
                return "sort(" + expression + " by: " + comparator + ")";
            }
        };
    }

    /**
     * Substring string values in the given expression.
     */
    public static Expression substring(
            final Expression expression,
            final int head, final int tail) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String text = expression.evaluate(exchange, String.class);
                if (text == null) {
                    return null;
                }
                return between(text, head, tail);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
            }

            @Override
            public String toString() {
                return "substring(" + expression + ", " + head + ", " + tail + ")";
            }
        };
    }

    /**
     * Replaces string values in the given expression.
     */
    public static Expression replaceAll(
            final Expression expression,
            final String from, final String to) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String text = expression.evaluate(exchange, String.class);
                if (text == null) {
                    return null;
                }
                return text.replace(from, to);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
            }

            @Override
            public String toString() {
                return "replaceAll(" + expression + ", " + from + ", " + to + ")";
            }
        };
    }

    /**
     * Transforms the expression into a String then performs the regex replaceAll to transform the String and return the
     * result
     */
    public static Expression regexReplaceAll(
            final Expression expression,
            final String regex, final String replacement) {
        final Pattern pattern = Pattern.compile(regex);
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String text = expression.evaluate(exchange, String.class);
                if (text == null) {
                    return null;
                }
                return pattern.matcher(text).replaceAll(replacement);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
            }

            @Override
            public String toString() {
                return "regexReplaceAll(" + expression + ", " + pattern.pattern() + ")";
            }
        };
    }

    /**
     * Transforms the expression into a String then performs the regex replaceAll to transform the String and return the
     * result
     */
    public static Expression regexReplaceAll(
            final Expression expression,
            final String regex, final Expression replacementExpression) {

        final Pattern pattern = Pattern.compile(regex);
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String text = expression.evaluate(exchange, String.class);
                String replacement = replacementExpression.evaluate(exchange, String.class);
                if (text == null || replacement == null) {
                    return null;
                }
                return pattern.matcher(text).replaceAll(replacement);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                expression.init(context);
                replacementExpression.init(context);
            }

            @Override
            public String toString() {
                return "regexReplaceAll(" + expression + ", " + pattern.pattern() + ")";
            }
        };
    }

    /**
     * Appends the String evaluations of the two expressions together
     */
    public static Expression append(final Expression left, final Expression right) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return left.evaluate(exchange, String.class) + right.evaluate(exchange, String.class);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                left.init(context);
                right.init(context);
            }

            @Override
            public String toString() {
                return "append(" + left + ", " + right + ")";
            }
        };
    }

    /**
     * Prepends the String evaluations of the two expressions together
     */
    public static Expression prepend(final Expression left, final Expression right) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return right.evaluate(exchange, String.class) + left.evaluate(exchange, String.class);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                left.init(context);
                right.init(context);
            }

            @Override
            public String toString() {
                return "prepend(" + left + ", " + right + ")";
            }
        };
    }

    /**
     * Returns an expression which returns the string concatenation value of the various expressions
     *
     * @param  expressions the expression to be concatenated dynamically
     * @return             an expression which when evaluated will return the concatenated values
     */
    public static Expression concatExpression(final Collection<Expression> expressions) {
        return concatExpression(expressions, null);
    }

    /**
     * Returns an expression which returns the string concatenation value of the various expressions
     *
     * @param  expressions the expression to be concatenated dynamically
     * @param  description the text description of the expression
     * @return             an expression which when evaluated will return the concatenated values
     */
    public static Expression concatExpression(final Collection<Expression> expressions, final String description) {
        for (Expression expression : expressions) {
            if (expression instanceof ConstantExpressionAdapter) {
                return concatExpressionOptimized(expressions, description);
            }
        }
        return concatExpressionUnoptimized(expressions, description);
    }

    /**
     * Returns an expression which returns the string concatenation value of the various expressions
     *
     * @param  expressions the expression to be concatenated dynamically
     * @param  description the text description of the expression
     * @return             an expression which when evaluated will return the concatenated values
     */
    private static Expression concatExpressionUnoptimized(final Collection<Expression> expressions, final String description) {
        return new ExpressionAdapter() {

            @Override
            public Object evaluate(Exchange exchange) {
                return concatParts(exchange, expressions, false);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                for (Expression expression : expressions) {
                    expression.init(context);
                }
            }

            @Override
            public String toString() {
                if (description != null) {
                    return description;
                } else {
                    return "concat(" + expressions + ")";
                }
            }
        };
    }

    /**
     * Returns an optimized expression which returns the string concatenation value of the various. expressions
     *
     * @param  expressions the expression to be concatenated dynamically
     * @param  description the text description of the expression
     * @return             an expression which when evaluated will return the concatenated values
     */
    private static Expression concatExpressionOptimized(final Collection<Expression> expressions, final String description) {
        return new ExpressionAdapter() {
            private Collection<Object> optimized;
            private String optimizedValue;

            @Override
            public Object evaluate(Exchange exchange) {
                if (optimizedValue != null) {
                    return optimizedValue;
                }
                Collection<?> col = optimized != null ? optimized : expressions;
                return concatParts(exchange, col, true);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                if (optimized == null) {
                    Collection<Object> preprocessedExpression = new ArrayList<>(expressions.size());
                    boolean constantsOnly = true;
                    for (Expression expression : expressions) {
                        expression.init(context);
                        if (expression instanceof ConstantExpressionAdapter constantExpressionAdapter) {
                            Object value = constantExpressionAdapter.getValue();
                            // a null constant adds nothing (as when it is evaluated)
                            if (value != null) {
                                preprocessedExpression.add(String.valueOf(value));
                            }
                        } else {
                            preprocessedExpression.add(expression);
                            constantsOnly = false;
                        }
                    }
                    if (constantsOnly) {
                        StringBuilder sb = new StringBuilder(256);
                        for (Object o : preprocessedExpression) {
                            sb.append(o);
                        }
                        optimizedValue = sb.toString();
                    } else {
                        optimized = preprocessedExpression;
                    }
                } else {
                    for (Expression expression : expressions) {
                        expression.init(context);
                    }
                }
            }

            @Override
            public String toString() {
                if (description != null) {
                    return description;
                } else {
                    return "concat(" + expressions + ")";
                }
            }
        };
    }

    /**
     * Evaluates the parts of a concatenation in order and joins their text. A part is an expression, or the text of a
     * constant. A part without text adds nothing.
     * <p>
     * Up to four parts are joined by the string concatenation of the compiler, which allocates the result once with its
     * exact length. A buffer would allocate 256 characters for every evaluation, grow for a longer text, and be copied
     * again by {@code toString()}. More parts keep the buffer.
     *
     * @param nullPartAddsNothing whether a null entry in the collection adds nothing, as in the concatenation with
     *                            constants, or fails, as in the concatenation of expressions only
     */
    private static String concatParts(Exchange exchange, Collection<?> parts, boolean nullPartAddsNothing) {
        // a single iterator, as in a loop, so a collection that changes while its parts are evaluated behaves the same
        Iterator<?> it = parts.iterator();
        if (!it.hasNext()) {
            return "";
        }
        // one statement per part, so the parts are evaluated in order, and an exception stops at the failing part
        String first = concatPart(exchange, it.next(), nullPartAddsNothing);
        if (!it.hasNext()) {
            // a new String, as with more parts
            return "" + first;
        }
        String second = concatPart(exchange, it.next(), nullPartAddsNothing);
        if (!it.hasNext()) {
            return first + second;
        }
        String third = concatPart(exchange, it.next(), nullPartAddsNothing);
        if (!it.hasNext()) {
            return first + second + third;
        }
        String fourth = concatPart(exchange, it.next(), nullPartAddsNothing);
        if (!it.hasNext()) {
            return first + second + third + fourth;
        }
        StringBuilder buffer = new StringBuilder(256);
        buffer.append(first).append(second).append(third).append(fourth);
        while (it.hasNext()) {
            buffer.append(concatPart(exchange, it.next(), nullPartAddsNothing));
        }
        return buffer.toString();
    }

    private static String concatPart(Exchange exchange, Object part, boolean nullPartAddsNothing) {
        if (part instanceof Expression expression) {
            String text = expression.evaluate(exchange, String.class);
            return text != null ? text : "";
        }
        if (part != null) {
            // the text of a constant, prepared by init
            return part.toString();
        }
        if (nullPartAddsNothing) {
            return "";
        }
        throw new NullPointerException("The concatenation contains a null expression");
    }

    public static Expression eval(List<Expression> expressions) {
        return new ExpressionAdapter() {
            @Override
            public void init(CamelContext context) {
                super.init(context);
                for (Expression exp : expressions) {
                    exp.init(context);
                }
            }

            @Override
            public Object evaluate(Exchange exchange) {
                for (Expression exp : expressions) {
                    exp.evaluate(exchange, Object.class);
                }
                return null;
            }

            @Override
            public String toString() {
                return "eval";
            }
        };
    }

    /**
     * Returns an Expression for the inbound message id
     */
    public static Expression messageIdExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getIn().getMessageId();
            }

            @Override
            public String toString() {
                return "messageId";
            }
        };
    }

    /**
     * Returns an Expression for the inbound message timestamp
     */
    public static Expression messageTimestampExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getIn().getMessageTimestamp();
            }

            @Override
            public String toString() {
                return "messageTimestamp";
            }
        };
    }

    /**
     * Returns an Expression for the exchange id
     */
    public static Expression exchangeIdExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getExchangeId();
            }

            @Override
            public String toString() {
                return "exchangeId";
            }
        };
    }

    /**
     * Returns an Expression for the route id
     */
    public static Expression routeIdExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return ExchangeHelper.getRouteId(exchange);
            }

            @Override
            public String toString() {
                return "routeId";
            }
        };
    }

    /**
     * Returns an Expression for the original route id where this exchange was created.
     */
    public static Expression fromRouteIdExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exchange.getFromRouteId();
            }

            @Override
            public String toString() {
                return "fromRouteId";
            }
        };
    }

    /**
     * Returns an Expression for the route group
     */
    public static Expression routeGroupExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return ExchangeHelper.getRouteGroup(exchange);
            }

            @Override
            public String toString() {
                return "routeGroup";
            }
        };
    }

    public static Expression simpleExpression(final String expression) {
        if (LanguageSupport.hasSimpleFunction(expression)) {
            return new ExpressionAdapter() {
                private Expression exp;

                @Override
                public Object evaluate(Exchange exchange) {
                    return exp.evaluate(exchange, Object.class);
                }

                @Override
                public void init(CamelContext context) {
                    super.init(context);
                    final Language language = context.resolveLanguage("simple");
                    this.exp = language.createExpression(expression);
                    this.exp.init(context);
                }

                @Override
                public String toString() {
                    return "simple(" + expression + ")";
                }
            };
        } else {
            return constantExpression(expression);
        }
    }

    public static Expression beanExpression(final String expression) {
        return new ExpressionAdapter() {
            private Expression exp;

            @Override
            public Object evaluate(Exchange exchange) {
                // bean is able to evaluate method name if it contains nested functions
                // so we should not eager evaluate expression as a string
                return exp.evaluate(exchange, Object.class);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                final Language language = context.resolveLanguage("bean");
                this.exp = language.createExpression(expression);
                this.exp.init(context);
            }

            @Override
            public String toString() {
                return "bean(" + expression + ")";
            }
        };
    }

    public static Expression beanExpression(final Object bean, final String method) {
        return new ExpressionAdapter() {
            private Expression exp;

            @Override
            public Object evaluate(Exchange exchange) {
                return exp.evaluate(exchange, Object.class);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                final Language language = context.resolveLanguage("bean");
                this.exp = language.createExpression(null, new Object[] { null, bean, method });
                this.exp.init(context);
            }

            public String toString() {
                return "bean(" + bean + ", " + method + ")";
            }
        };
    }

    public static Expression beanExpression(final Expression expression, final String method) {
        return new ExpressionAdapter() {
            private Language language;

            @Override
            public Object evaluate(Exchange exchange) {
                Object bean = expression.evaluate(exchange, Object.class);
                Expression exp = language.createExpression(null, new Object[] { null, bean, method });
                exp.init(exchange.getContext());
                return exp.evaluate(exchange, Object.class);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                this.language = context.resolveLanguage("bean");
            }

            public String toString() {
                return "bean(" + expression + ", " + method + ")";
            }
        };
    }

    public static Expression beanExpression(final Class<?> bean, final String method) {
        return new ExpressionAdapter() {
            private Language language;

            @Override
            public Object evaluate(Exchange exchange) {
                Expression exp = language.createExpression(null, new Object[] { null, null, method, bean });
                exp.init(exchange.getContext());
                return exp.evaluate(exchange, Object.class);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                this.language = context.resolveLanguage("bean");
            }

            public String toString() {
                return "bean(" + bean + ", " + method + ")";
            }
        };
    }

    public static Expression propertiesComponentExpression(final String key, final String defaultValue) {
        return new ExpressionAdapter() {
            private Expression exp;
            private PropertiesComponent pc;

            @Override
            public Object evaluate(Exchange exchange) {
                String text = exp.evaluate(exchange, String.class);
                try {
                    // enclose key with {{ }} to force parsing as key can be a nested expression too
                    return pc.parseUri(PropertiesComponent.PREFIX_TOKEN + text + PropertiesComponent.SUFFIX_TOKEN);
                } catch (Exception e) {
                    // property with key not found, use default value if provided
                    if (defaultValue != null) {
                        return defaultValue;
                    }
                    throw RuntimeCamelException.wrapRuntimeCamelException(e);
                }
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                exp = simpleExpression(key);
                exp.init(context);
                pc = context.getPropertiesComponent();
            }

            @Override
            public String toString() {
                return "properties(" + key + ")";
            }
        };
    }

    public static Expression propertiesComponentExist(final String key, final boolean negate) {
        return new ExpressionAdapter() {
            private PropertiesComponent pc;

            @Override
            public Object evaluate(Exchange exchange) {
                Optional<String> result = pc.resolveProperty(key);
                boolean answer = result.isPresent();
                if (negate) {
                    answer = !answer;
                }
                return answer;
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                pc = context.getPropertiesComponent();
            }

            @Override
            public String toString() {
                return "propertiesExist(" + key + ")";
            }
        };
    }

    /**
     * Returns an {@link TokenPairExpressionIterator} expression
     */
    public static Expression tokenizePairExpression(String startToken, String endToken, boolean includeTokens) {
        return new TokenPairExpressionIterator(startToken, endToken, includeTokens);
    }

    /**
     * Returns an {@link TokenPairExpressionIterator} expression
     */
    public static Expression tokenizePairExpression(
            Expression source, String startToken, String endToken, boolean includeTokens) {
        return new TokenPairExpressionIterator(source, startToken, endToken, includeTokens);
    }

    /**
     * Returns an {@link TokenXMLExpressionIterator} expression
     */
    public static Expression tokenizeXMLExpression(String tagName, String inheritNamespaceTagName) {
        return new TokenXMLExpressionIterator(tagName, inheritNamespaceTagName);
    }

    public static Expression tokenizeXMLExpression(Expression source, String tagName, String inheritNamespaceTagName) {
        return new TokenXMLExpressionIterator(source, tagName, inheritNamespaceTagName);
    }

    public static Expression tokenizeXMLAwareExpression(String path, char mode) {
        return tokenizeXMLAwareExpression(path, mode, 1, null);
    }

    public static Expression tokenizeXMLAwareExpression(String path, char mode, int group) {
        return tokenizeXMLAwareExpression(path, mode, group, null);
    }

    public static Expression tokenizeXMLAwareExpression(String path, char mode, int group, Namespaces namespaces) {
        StringHelper.notEmpty(path, "path");
        return new ExpressionAdapter() {
            private Expression exp;

            @Override
            public Object evaluate(Exchange exchange) {
                return exp.evaluate(exchange, Object.class);
            }

            @Override
            public void init(CamelContext context) {
                super.init(context);
                final Language language = context.resolveLanguage("xtokenize");
                this.exp = language.createExpression(path,
                        new Object[] { null, null, mode, group, namespaces });
                this.exp.init(context);
            }

            @Override
            public String toString() {
                return "xtokenize(" + path + ")";
            }
        };
    }

    public static Expression customExpression(final Expression expression, final Function<Object, Object> function) {
        return new ExpressionAdapter() {

            @Override
            public Object evaluate(Exchange exchange) {
                Object input = expression.evaluate(exchange, Object.class);
                return function.apply(input);
            }

            public String toString() {
                return "custom(" + expression + ")";
            }
        };
    }

    /**
     * Returns the expression for the message body as a one-line string
     */
    public static Expression bodyOneLine() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String body = exchange.getIn().getBody(String.class);
                if (body == null) {
                    return null;
                }
                body = body.replace(System.lineSeparator(), "");
                return body;
            }

            @Override
            public String toString() {
                return "bodyOneLine()";
            }
        };
    }

    /**
     * Returns the expression as pretty formatted string
     */
    public static Expression prettyExpression(final Expression expression) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String body = expression.evaluate(exchange, String.class);
                if (body == null) {
                    return null;
                } else if (body.startsWith("{") && body.endsWith("}") || body.startsWith("[") && body.endsWith("]")) {
                    return Jsoner.prettyPrint(body); //json
                } else if (body.startsWith("<") && body.endsWith(">")) {
                    return ExpressionBuilder.prettyXml(body); //xml
                }

                return body;
            }

            @Override
            public String toString() {
                return "pretty(" + expression + ")";
            }
        };
    }

    /**
     * Returns the expression result serialized as a JSON string
     */
    public static Expression toJsonExpression(final Expression expression, boolean pretty) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Object value = expression.evaluate(exchange, Object.class);
                if (value == null) {
                    return null;
                }
                if (value instanceof String) {
                    return value;
                }
                String answer = serializeCarelessly(value);
                if (answer != null && pretty) {
                    answer = answer.trim();
                    // only pretty print if json structure
                    if (answer.startsWith("{") && answer.endsWith("}") || answer.startsWith("[") && answer.endsWith("]")) {
                        answer = Jsoner.prettyPrint(answer);
                    }
                }
                return answer;
            }

            @Override
            public String toString() {
                return "toJson(" + expression + ")";
            }
        };
    }

    /**
     * Returns the expression for the message body as pretty formatted string
     */
    public static Expression prettyBodyExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                String body = exchange.getIn().getBody(String.class);

                if (body == null) {
                    return null;
                } else if (body.startsWith("{") && body.endsWith("}") || body.startsWith("[") && body.endsWith("]")) {
                    return Jsoner.prettyPrint(body); //json
                } else if (body.startsWith("<") && body.endsWith(">")) {
                    return ExpressionBuilder.prettyXml(body); //xml
                }

                return body;
            }

            @Override
            public String toString() {
                return "prettyBody()";
            }
        };
    }

    private static String prettyXml(String rawXml) {
        try {
            boolean includeDeclaration = rawXml.startsWith("<?xml");
            return XmlPrettyPrinter.pettyPrint(rawXml, 2, includeDeclaration);
        } catch (Exception e) {
            return rawXml;
        }
    }

    private static String serializeCarelessly(Object value) {
        final StringWriter writer = new StringWriter();
        try {
            Jsoner.serializeCarelessly(value, writer);
        } catch (final IOException caught) {
            /* See StringWriter. */
        }
        return writer.toString();
    }

}
