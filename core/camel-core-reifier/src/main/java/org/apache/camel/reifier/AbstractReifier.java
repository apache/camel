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
package org.apache.camel.reifier;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Expression;
import org.apache.camel.NamedNode;
import org.apache.camel.NoSuchBeanException;
import org.apache.camel.NoSuchEndpointException;
import org.apache.camel.Predicate;
import org.apache.camel.Route;
import org.apache.camel.RouteTemplateContext;
import org.apache.camel.model.ExpressionSubElementDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.language.ConstantExpression;
import org.apache.camel.model.language.ExpressionDefinition;
import org.apache.camel.reifier.language.ExpressionReifier;
import org.apache.camel.spi.BeanRepository;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.PojoBeanHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class AbstractReifier implements BeanRepository {

    private static final Logger LOG = LoggerFactory.getLogger(AbstractReifier.class);

    private static final Pattern SIMPLE_FUNCTION = Pattern.compile("\\$(?:\\{[a-z]|simple\\{)[^}]*}");

    protected final Route route;
    protected final CamelContext camelContext;

    protected AbstractReifier(Route route) {
        this.route = ObjectHelper.notNull(route, "Route");
        this.camelContext = route.getCamelContext();
    }

    protected AbstractReifier(CamelContext camelContext) {
        this.route = null;
        this.camelContext = ObjectHelper.notNull(camelContext, "CamelContext");
    }

    protected CamelContext getCamelContext() {
        return camelContext;
    }

    protected Map<String, String> parseMap(Map<String, String> map) {
        if (map == null) {
            return null;
        }
        Map<String, String> answer = new LinkedHashMap<>();
        for (var e : map.entrySet()) {
            String newKey = parseString(e.getKey());
            String newValue = parseString(e.getValue());
            answer.put(newKey, newValue);
        }
        return answer.isEmpty() ? map : answer;
    }

    protected Set<String> parseSet(Set<String> set) {
        if (set == null) {
            return null;
        }
        Set<String> answer = new LinkedHashSet<>();
        for (var e : set) {
            String value = parseString(e);
            answer.add(value);
        }
        return answer.isEmpty() ? set : answer;
    }

    protected String parseString(String text) {
        return CamelContextHelper.parseText(camelContext, text);
    }

    protected Boolean parseBoolean(String text) {
        return CamelContextHelper.parseBoolean(camelContext, text);
    }

    protected boolean parseBoolean(String text, boolean def) {
        Boolean b = parseBoolean(text);
        return b != null ? b : def;
    }

    protected Long parseLong(String text) {
        return CamelContextHelper.parseLong(camelContext, text);
    }

    protected long parseLong(String text, long def) {
        Long l = parseLong(text);
        return l != null ? l : def;
    }

    protected Long parseDuration(String text) {
        Duration d = CamelContextHelper.parseDuration(camelContext, text);
        return d != null ? d.toMillis() : null;
    }

    protected long parseDuration(String text, long def) {
        Duration d = CamelContextHelper.parseDuration(camelContext, text);
        return d != null ? d.toMillis() : def;
    }

    protected Integer parseInt(String text) {
        return CamelContextHelper.parseInteger(camelContext, text);
    }

    protected int parseInt(String text, int def) {
        Integer i = parseInt(text);
        return i != null ? i : def;
    }

    protected Float parseFloat(String text) {
        return CamelContextHelper.parseFloat(camelContext, text);
    }

    protected float parseFloat(String text, float def) {
        Float f = parseFloat(text);
        return f != null ? f : def;
    }

    protected <T> T parse(Class<T> clazz, String text) {
        return CamelContextHelper.parse(camelContext, clazz, text);
    }

    protected <T> T parse(Class<T> clazz, Object text) {
        if (text instanceof String string) {
            text = parseString(string);
        }
        return CamelContextHelper.convertTo(camelContext, clazz, text);
    }

    protected Expression createExpression(ExpressionDefinition expression) {
        warnIfSimpleInConstant(expression);
        return ExpressionReifier.reifier(camelContext, expression).createExpression();
    }

    /**
     * Creates the expression of an endpoint uri, or of a list of them. A uri that is a constant may have a Simple
     * function that the component evaluates for each message, such as a parameter of sql, so there is no WARN for it.
     */
    protected Expression createUriExpression(ExpressionDefinition expression) {
        return ExpressionReifier.reifier(camelContext, expression).createExpression();
    }

    /**
     * Creates the expression of the value of a header, property or variable. As in the YAML validator, there is no WARN
     * when the name has template in it, such as CamelVelocityTemplate: the constant is the text of a template, and its
     * functions belong to the template engine.
     */
    protected Expression createValueExpression(String name, ExpressionDefinition expression) {
        if (name == null || !name.toLowerCase(Locale.ROOT).contains("template")) {
            warnIfSimpleInConstant(expression);
        }
        return ExpressionReifier.reifier(camelContext, expression).createExpression();
    }

    protected Expression createExpression(ExpressionSubElementDefinition expression) {
        warnIfSimpleInConstant(expression.getExpressionType());
        return ExpressionReifier.reifier(camelContext, expression).createExpression();
    }

    protected Predicate createPredicate(ExpressionDefinition expression) {
        warnIfSimpleInConstant(expression);
        return ExpressionReifier.reifier(camelContext, expression).createPredicate();
    }

    protected Predicate createPredicate(ExpressionSubElementDefinition expression) {
        warnIfSimpleInConstant(expression.getExpressionType());
        return ExpressionReifier.reifier(camelContext, expression).createPredicate();
    }

    /**
     * A constant is used as written, so a Simple function in it, such as ${header.foo}, is not evaluated. Logs a WARN
     * that says to use simple. As in the YAML validator, a name in upper case, such as ${HOME}, is not a Simple
     * function. Unlike the validator, this also finds $simple{...}, and a function in the name of a resource. Only the
     * function is logged, as the rest of the constant may be a secret.
     */
    protected void warnIfSimpleInConstant(ExpressionDefinition expression) {
        // a constant that is an object and not a text has the object as a nested expression type
        if (!(expression instanceof ConstantExpression) || expression.getExpressionType() != null
                || expression.getExpression() == null) {
            return;
        }
        Matcher matcher = SIMPLE_FUNCTION.matcher(expression.getExpression());
        if (matcher.find()) {
            // a stray ${ would match up to a } much later in the text
            String function = StringHelper.limitLength(matcher.group().split("[\"\\r\\n]", 2)[0], 100, "...");
            LOG.warn("The constant{} has the expression {}: a constant is used as written, so the expression is not"
                     + " evaluated. Use simple for a value with expressions. This WARN can be ignored if the text is meant"
                     + " to have it, such as a template that another engine evaluates.",
                    route != null ? " in route " + route.getRouteId() : "", function);
        }
    }

    protected Object or(Object a, Object b) {
        return a != null ? a : b;
    }

    protected Object asRef(String s) {
        return s != null ? s.startsWith("#") ? s : "#" + s : null;
    }

    protected BeanRepository getRegistry() {
        return camelContext.getRegistry();
    }

    public <T> T mandatoryLookup(String name, Class<T> type) {
        name = parseString(name);

        Object obj = lookupByNameAndType(name, type);
        if (obj == null) {
            // a #class: whose class was not found: say which built-in bean was likely meant
            // (a plain bean name that is not in the registry gets no hint as it is not a class)
            String hint = name.startsWith("#class:") ? PojoBeanHelper.classNotFoundHint(camelContext, name, type) : null;
            throw new NoSuchBeanException(name, type.getName(), hint);
        }
        return type.cast(obj);
    }

    @Override
    public Object lookupByName(String name) {
        if (name == null) {
            return null;
        }
        name = parseString(name);

        Object answer = null;
        if (EndpointHelper.isReferenceParameter(name)) {
            answer = EndpointHelper.resolveReferenceParameter(camelContext, name, Object.class, false);
        }
        if (answer == null) {
            // fallback to use registry which allows tooling to influence reifier that uses beans or classes
            return getRegistry().lookupByName(name);
        }
        return answer;
    }

    /**
     * Looks up a bean by name as {@link #lookupByName(String)} does; the bean may be of any type (such as a POJO that
     * is adapted afterwards). A <code>#class:</code> whose class does not exist fails here, with the built-in bean of
     * the expected type that was likely meant, instead of answering <code>null</code>.
     *
     * @param name         the bean name or <code>#class:</code> reference
     * @param expectedType the type the bean is expected to be, for the error message only
     */
    public Object lookupByName(String name, Class<?> expectedType) {
        Object answer = lookupByName(name);
        if (answer == null && name != null && parseString(name).startsWith("#class:")) {
            name = parseString(name);
            throw new NoSuchBeanException(
                    name, expectedType.getName(), PojoBeanHelper.classNotFoundHint(camelContext, name, expectedType));
        }
        return answer;
    }

    public <T> T lookupByNameAndType(String name, Class<T> type) {
        if (name == null) {
            return null;
        }
        name = parseString(name);

        T answer = null;
        if (EndpointHelper.isReferenceParameter(name)) {
            answer = EndpointHelper.resolveReferenceParameter(camelContext, name, type, false);
        }
        if (answer == null && route != null) {
            // check local bean repository from route template context first
            NamedNode routeNode = route.getRoute();
            if (routeNode instanceof RouteDefinition routeDef) {
                RouteTemplateContext rtc = routeDef.getRouteTemplateContext();
                if (rtc != null) {
                    BeanRepository localRepo = rtc.getLocalBeanRepository();
                    if (localRepo != null) {
                        answer = localRepo.lookupByNameAndType(name, type);
                    }
                }
            }
        }
        if (answer == null) {
            // fallback to use registry which allows tooling to influence reifier that uses beans or classes
            answer = getRegistry().lookupByNameAndType(name, type);
        }
        return answer;
    }

    @Override
    public <T> Map<String, T> findByTypeWithName(Class<T> type) {
        return getRegistry().findByTypeWithName(type);
    }

    @Override
    public <T> Set<T> findByType(Class<T> type) {
        return getRegistry().findByType(type);
    }

    @Override
    public Object unwrap(Object value) {
        return getRegistry().unwrap(value);
    }

    public Endpoint resolveEndpoint(String uri) throws NoSuchEndpointException {
        return CamelContextHelper.getMandatoryEndpoint(camelContext, uri);
    }

}
