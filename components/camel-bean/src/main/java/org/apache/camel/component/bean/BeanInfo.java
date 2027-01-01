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
package org.apache.camel.component.bean;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.camel.Body;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangeException;
import org.apache.camel.ExchangeProperties;
import org.apache.camel.ExchangeProperty;
import org.apache.camel.Expression;
import org.apache.camel.Handler;
import org.apache.camel.Header;
import org.apache.camel.Headers;
import org.apache.camel.Message;
import org.apache.camel.PropertyInject;
import org.apache.camel.Variable;
import org.apache.camel.Variables;
import org.apache.camel.support.ExpressionAdapter;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.support.language.AnnotationExpressionFactory;
import org.apache.camel.support.language.DefaultAnnotationExpressionFactory;
import org.apache.camel.support.language.LanguageAnnotation;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.StringQuoteHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.bean.ParameterMappingStrategyHelper.createParameterMappingStrategy;

/**
 * Represents the metadata about a bean type created via a combination of introspection and annotations together with
 * some useful sensible defaults
 */
public class BeanInfo {
    private static final Logger LOG = LoggerFactory.getLogger(BeanInfo.class);
    private static final String CGLIB_CLASS_SEPARATOR = "$$";
    private static final String CGLIB_METHOD_MARKER = "CGLIB$";
    private static final String BYTE_BUDDY_METHOD_MARKER = "$accessor$";
    private static final String CLIENT_PROXY_SUFFIX = "_ClientProxy";
    private static final String SUBCLASS_SUFFIX = "_Subclass";
    private static final String[] EXCLUDED_METHOD_NAMES = new String[] {
            "equals", "finalize", "getClass", "hashCode", "notify", "notifyAll", "wait", // java.lang.Object
            "getInvocationHandler", "getProxyClass", "isProxyClass", "newProxyInstance" // java.lang.Proxy
    };
    private final CamelContext camelContext;
    private final BeanComponent component;
    private final Class<?> type;
    private final ParameterMappingStrategy strategy;
    private final MethodInfo defaultMethod;
    // shared state with details of operations introspected from the bean, created during the constructor
    private Map<String, List<MethodInfo>> operations = new HashMap<>();
    private List<MethodInfo> operationsWithBody = new ArrayList<>();
    private List<MethodInfo> operationsWithNoBody = new ArrayList<>();
    private List<MethodInfo> operationsWithCustomAnnotation = new ArrayList<>();
    private List<MethodInfo> operationsWithHandlerAnnotation = new ArrayList<>();
    private Map<Method, MethodInfo> methodMap = new HashMap<>();
    private boolean publicConstructors;
    private boolean publicNoArgConstructors;

    public BeanInfo(CamelContext camelContext, Class<?> type) {
        this(camelContext, type, createParameterMappingStrategy(camelContext),
             camelContext.getComponent("bean", BeanComponent.class));
    }

    public BeanInfo(CamelContext camelContext, Method explicitMethod, ParameterMappingStrategy parameterMappingStrategy,
                    BeanComponent beanComponent) {
        this(camelContext, explicitMethod.getDeclaringClass(), null, explicitMethod, parameterMappingStrategy, beanComponent);
    }

    public BeanInfo(CamelContext camelContext, Class<?> type, ParameterMappingStrategy strategy, BeanComponent beanComponent) {
        this(camelContext, type, null, null, strategy, beanComponent);
    }

    public BeanInfo(CamelContext camelContext, Class<?> type, Object instance, Method explicitMethod,
                    ParameterMappingStrategy strategy,
                    BeanComponent beanComponent) {

        this.camelContext = camelContext;
        this.type = type;
        this.strategy = strategy;
        this.component = beanComponent;

        final BeanInfoCacheKey key = new BeanInfoCacheKey(type, instance, explicitMethod);
        final BeanInfoCacheKey key2 = instance != null ? new BeanInfoCacheKey(type, null, explicitMethod) : null;

        // lookup if we have a bean info cache
        BeanInfo beanInfo = component.getBeanInfoFromCache(key);
        if (key2 != null && beanInfo == null) {
            beanInfo = component.getBeanInfoFromCache(key2);
        }
        if (beanInfo != null) {
            // copy the values from the cache we need
            defaultMethod = beanInfo.defaultMethod;
            operations = beanInfo.operations;
            operationsWithBody = beanInfo.operationsWithBody;
            operationsWithNoBody = beanInfo.operationsWithNoBody;
            operationsWithCustomAnnotation = beanInfo.operationsWithCustomAnnotation;
            operationsWithHandlerAnnotation = beanInfo.operationsWithHandlerAnnotation;
            methodMap = beanInfo.methodMap;
            publicConstructors = beanInfo.publicConstructors;
            publicNoArgConstructors = beanInfo.publicNoArgConstructors;
            return;
        }

        if (explicitMethod != null) {
            // must be a valid method
            if (!isValidMethod(type, explicitMethod)) {
                throw new IllegalArgumentException(
                        "The method " + explicitMethod + " is not valid (for example the method must be public)");
            }
            introspect(getType(), explicitMethod);
        } else {
            introspect(getType());
        }

        // if there are only 1 method with 1 operation then select it as a default/fallback method
        MethodInfo method = null;
        if (operations.size() == 1) {
            List<MethodInfo> methods = operations.values().iterator().next();
            if (methods.size() == 1) {
                method = methods.get(0);
            }
        }
        defaultMethod = method;

        // mark the operations lists as unmodifiable, as they should not change during runtime
        // to keep this code thread safe
        operations = Collections.unmodifiableMap(operations);
        operationsWithBody = Collections.unmodifiableList(operationsWithBody);
        operationsWithNoBody = Collections.unmodifiableList(operationsWithNoBody);
        operationsWithCustomAnnotation = Collections.unmodifiableList(operationsWithCustomAnnotation);
        operationsWithHandlerAnnotation = Collections.unmodifiableList(operationsWithHandlerAnnotation);
        methodMap = Collections.unmodifiableMap(methodMap);

        // always use class-based caching (key2 when available) since introspection
        // results depend on the class type, not the instance identity.
        // Instance-based keys cause unbounded cache growth for ephemeral message bodies
        // used with OGNL expressions like ${body.xxx} (CAMEL-23282).
        BeanInfoCacheKey k = key2 != null ? key2 : key;
        component.addBeanInfoToCache(k, this);
    }

    public Class<?> getType() {
        return type;
    }

    public CamelContext getCamelContext() {
        return camelContext;
    }

    public MethodInvocation createInvocation(Object pojo, Exchange exchange) {
        return createInvocation(pojo, exchange, null);
    }

    public MethodInvocation createInvocation(Object pojo, Exchange exchange, String methodName)
            throws AmbiguousMethodCallException, MethodNotFoundException {

        MethodInfo methodInfo = null;

        if (methodName != null) {

            // do not use qualifier for name
            String name = methodName;
            if (methodName.contains("(")) {
                name = StringHelper.before(methodName, "(");
                // the must be a ending parenthesis
                if (!methodName.endsWith(")")) {
                    throw new IllegalArgumentException("Method should end with parenthesis, was " + methodName);
                }
                // and there must be an even number of parenthesis in the syntax
                // (we can use betweenOuterPair as it return null if the syntax is invalid)
                if (StringHelper.betweenOuterPair(methodName, '(', ')') == null) {
                    throw new IllegalArgumentException("Method should have even pair of parenthesis, was " + methodName);
                }
            }
            boolean emptyParameters = methodName.endsWith("()");

            // special for getClass, as we want the user to be able to invoke this method
            // for example to log the class type or the likes
            if ("class".equals(name) || "getClass".equals(name)) {
                methodInfo = createGetClassInvocation(pojo, exchange);
                // special for length on an array type
            } else if ("length".equals(name) && pojo.getClass().isArray()) {
                methodInfo = createLengthInvocation(pojo, exchange);
            } else {
                List<MethodInfo> methods = getOperations(name);
                if (methods != null && methods.size() == 1) {
                    methodInfo = createSingleMethodInvocation(pojo, exchange, methods, emptyParameters, methodName);
                } else if (methods != null) {
                    methodInfo = evalMethods(pojo, exchange, methodName, emptyParameters, name, methods);
                } else {
                    // a specific method was given to invoke but not found
                    String closest = closestMethodName(name);
                    if (closest != null) {
                        throw new MethodNotFoundException(exchange, pojo, methodName, "(did you mean " + closest + "()?)");
                    }
                    throw new MethodNotFoundException(exchange, pojo, methodName);
                }
            }
        }

        if (methodInfo == null && methodMap.size() >= 2) {
            // only try to choose if there is at least 2 methods
            methodInfo = chooseMethod(pojo, exchange, null);
        }
        if (methodInfo == null) {
            methodInfo = defaultMethod;
        }
        if (methodInfo != null) {
            LOG.trace("Chosen method to invoke: {} on bean: {}", methodInfo, pojo);
            return methodInfo.createMethodInvocation(pojo, methodInfo.hasParameters(), exchange);
        }

        LOG.debug("Cannot find suitable method to invoke on bean: {}", pojo);
        return null;
    }

    private MethodInfo evalMethods(
            Object pojo, Exchange exchange, String methodName, boolean emptyParameters, String name, List<MethodInfo> methods) {
        MethodInfo methodInfo;
        // there are more methods with that name so we cannot decide which to use

        // but first let's try to choose a method and see if that complies with the name
        // must use the method name which may have qualifiers
        methodInfo = chooseMethod(pojo, exchange, methodName);

        // validate that if we want an explicit no-arg method, then that's what we get
        if (emptyParameters) {
            if (methodInfo == null || methodInfo.hasParameters()) {
                // we could not find a no-arg method with that name
                throw new MethodNotFoundException(exchange, pojo, methodName, "(with no parameters)");
            }
        }

        if (methodInfo == null || !name.equals(methodInfo.getMethod().getName())) {
            throw new AmbiguousMethodCallException(exchange, methods);
        }
        return methodInfo;
    }

    /**
     * The public method name of the bean closest to the given one (a typo such as lenght for length), or null.
     */
    private String closestMethodName(String name) {
        if (name == null || name.length() < 3) {
            return null;
        }
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        int threshold = Math.max(2, name.length() / 3);
        String lower = name.toLowerCase(Locale.ROOT);
        for (String candidate : operations.keySet()) {
            int d = editDistance(lower, candidate.toLowerCase(Locale.ROOT));
            if (d > 0 && d <= threshold && (d < bestDistance || d == bestDistance && candidate.length() < best.length())) {
                best = candidate;
                bestDistance = d;
            }
        }
        return best;
    }

    private static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    private static MethodInfo createSingleMethodInvocation(
            Object pojo, Exchange exchange, List<MethodInfo> methods, boolean emptyParameters, String methodName) {
        MethodInfo methodInfo;
        // only one method then choose it
        methodInfo = methods.get(0);

        // validate that if we want an explicit no-arg method, then that's what we get
        if (emptyParameters && methodInfo.hasParameters()) {
            throw new MethodNotFoundException(exchange, pojo, methodName, "(with no parameters)");
        }
        return methodInfo;
    }

    private static MethodInfo createLengthInvocation(Object pojo, Exchange exchange) {
        MethodInfo methodInfo;
        try {
            // need to use arrayLength method from ObjectHelper as Camel's bean OGNL support is method invocation based
            // and not for accessing fields. And hence we need to create a MethodInfo instance with a method to call
            // and therefore use arrayLength from ObjectHelper to return the array length field.
            Method method = org.apache.camel.util.ObjectHelper.class.getMethod("arrayLength", Object[].class);
            ParameterInfo pi = new ParameterInfo(
                    0, Object[].class, false, null, ExpressionBuilder.mandatoryBodyExpression(Object[].class, true));
            List<ParameterInfo> lpi = new ArrayList<>(1);
            lpi.add(pi);
            methodInfo = new MethodInfo(exchange.getContext(), pojo.getClass(), method, lpi, lpi, false, false);
            // Need to update the message body to be pojo for the invocation
            exchange.getIn().setBody(pojo);
        } catch (NoSuchMethodException e) {
            throw new MethodNotFoundException(exchange, pojo, "getClass");
        }
        return methodInfo;
    }

    private static MethodInfo createGetClassInvocation(Object pojo, Exchange exchange) {
        MethodInfo methodInfo;
        try {
            Method method = pojo.getClass().getMethod("getClass");
            methodInfo = new MethodInfo(
                    exchange.getContext(), pojo.getClass(), method, Collections.emptyList(),
                    Collections.emptyList(), false, false);
        } catch (NoSuchMethodException e) {
            throw new MethodNotFoundException(exchange, pojo, "getClass");
        }
        return methodInfo;
    }

    /**
     * Introspects the given class
     *
     * @param clazz the class
     */
    private void introspect(Class<?> clazz) {

        // does the class have any public constructors?
        publicConstructors = clazz.getConstructors().length > 0;
        publicNoArgConstructors = org.apache.camel.util.ObjectHelper.hasDefaultPublicNoArgConstructor(clazz);

        MethodsFilter methods = new MethodsFilter(getType());
        introspect(clazz, methods);

        // now introspect the methods and filter non valid methods
        for (Method method : methods.asReadOnlyList()) {
            boolean valid = isValidMethod(clazz, method);
            LOG.trace("Method: {} is valid: {}", method, valid);
            if (valid) {
                introspect(clazz, method);
            }
        }
    }

    private void introspect(Class<?> clazz, MethodsFilter filteredMethods) {
        // get the target clazz as it could potentially have been enhanced by
        // CGLIB etc.
        clazz = getTargetClass(clazz);
        org.apache.camel.util.ObjectHelper.notNull(clazz, "clazz", this);

        LOG.trace("Introspecting class: {}", clazz);

        for (Method m : clazz.getDeclaredMethods()) {
            filteredMethods.filterMethod(m);
        }

        Class<?> superClass = clazz.getSuperclass();
        if (superClass != null && !superClass.equals(Object.class)) {
            introspect(superClass, filteredMethods);
        }
        for (Class<?> superInterface : clazz.getInterfaces()) {
            introspect(superInterface, filteredMethods);
        }
    }

    /**
     * Introspects the given method
     *
     * @param clazz  the class
     * @param method the method
     */
    private void introspect(Class<?> clazz, Method method) {
        LOG.trace("Introspecting class: {}, method: {}", clazz, method);
        String opName = method.getName();

        MethodInfo methodInfo = createMethodInfo(clazz, method);

        // Foster the use of a potentially already registered most specific override
        MethodInfo existingMethodInfo = findMostSpecificOverride(methodInfo);
        if (existingMethodInfo != null) {
            LOG.trace("This method is already overridden in a subclass, so the method from the sub class is preferred: {}",
                    existingMethodInfo);
            return;
        }

        LOG.trace("Adding operation: {} for method: {}", opName, methodInfo);

        List<MethodInfo> existing = getOperations(opName);
        if (existing != null) {
            // we have an overloaded method so add the method info to the same key
            existing.add(methodInfo);
        } else {
            // its a new method we have not seen before so wrap it in a list and add it
            List<MethodInfo> methods = new ArrayList<>();
            methods.add(methodInfo);
            operations.put(opName, methods);
        }

        if (methodInfo.hasCustomAnnotation()) {
            operationsWithCustomAnnotation.add(methodInfo);
        } else if (methodInfo.hasBodyParameter()) {
            operationsWithBody.add(methodInfo);
        } else {
            operationsWithNoBody.add(methodInfo);
        }

        if (methodInfo.hasHandlerAnnotation()) {
            operationsWithHandlerAnnotation.add(methodInfo);
        }

        // must add to method map last otherwise we break stuff
        methodMap.put(method, methodInfo);

    }

    /**
     * Returns the {@link MethodInfo} for the given method if it exists or null if there is no metadata available for
     * the given method
     */
    public MethodInfo getMethodInfo(Method method) {
        MethodInfo answer = methodMap.get(method);
        if (answer == null) {
            // maybe the method overrides, and the method map keeps info of the source override we can use
            for (Map.Entry<Method, MethodInfo> methodEntry : methodMap.entrySet()) {
                Method source = methodEntry.getKey();
                if (isOverridingMethod(source, method)) {
                    answer = methodEntry.getValue();
                    break;
                }
            }
        }

        if (answer == null) {
            // maybe the method is defined on a base class?
            if (type != Object.class) {
                Class<?> superclass = type.getSuperclass();
                if (superclass != null && superclass != Object.class) {
                    BeanInfo superBeanInfo = new BeanInfo(camelContext, superclass, strategy, component);
                    return superBeanInfo.getMethodInfo(method);
                }
            }
        }
        return answer;
    }

    protected MethodInfo createMethodInfo(Class<?> clazz, Method method) {
        Class<?>[] parameterTypes = method.getParameterTypes();
        List<Annotation>[] parametersAnnotations = collectParameterAnnotations(clazz, method);

        List<ParameterInfo> parameters = new ArrayList<>();
        List<ParameterInfo> bodyParameters = new ArrayList<>();

        // the type of the first parameter, when it is an exception type and the next parameter can have the body
        Class<? extends Exception> firstExceptionType = null;

        boolean hasCustomAnnotation = false;
        boolean hasHandlerAnnotation = org.apache.camel.util.ObjectHelper.hasAnnotation(method.getAnnotations(), Handler.class);

        int size = parameterTypes.length;

        if (LOG.isTraceEnabled()) {
            LOG.trace("Creating MethodInfo for class: {} method: {} having {} parameters", clazz, method, size);
        }

        for (int i = 0; i < size; i++) {
            Class<?> parameterType = parameterTypes[i];
            Annotation[] parameterAnnotations
                    = parametersAnnotations[i].toArray(new Annotation[0]);
            Expression expression = createParameterUnmarshalExpression(method, parameterType, parameterAnnotations);
            if (expression == null) {
                expression = strategy.getDefaultParameterTypeExpression(parameterType);
            }
            // this is not entirely correct as the parameter may be a default parameter type and not a custom annotation
            // but we need to keep this logic for backwards compatibility
            hasCustomAnnotation |= expression != null;

            // whether this parameter is vararg which must be last parameter
            boolean varargs = method.isVarArgs() && i == size - 1;

            ParameterInfo parameterInfo = new ParameterInfo(i, parameterType, varargs, parameterAnnotations, expression);
            LOG.trace("Parameter #{}: {}", i, parameterInfo);
            parameters.add(parameterInfo);
            if (expression == null) {
                boolean bodyAnnotation = org.apache.camel.util.ObjectHelper.hasAnnotation(parameterAnnotations, Body.class);
                LOG.trace("Parameter #{} has @Body annotation: {}", i, bodyAnnotation);
                hasCustomAnnotation |= bodyAnnotation;
                if (bodyParameters.isEmpty()) {
                    // okay we have not yet set the body parameter and we have found
                    // the candidate now to use as body parameter
                    if (Exchange.class.isAssignableFrom(parameterType)) {
                        // use exchange
                        expression = ExpressionBuilder.exchangeExpression();
                    } else if (!bodyAnnotation && Exception.class.isAssignableFrom(parameterType)) {
                        // the body only if it is such an exception, else the exception of the exchange
                        firstExceptionType = parameterType.asSubclass(Exception.class);
                        expression = bodyOrExceptionExpression(firstExceptionType);
                    } else {
                        // assume it's the body and it must be mandatory convertible to the parameter type
                        // but we allow null bodies in case the message really contains a null body
                        expression = ExpressionBuilder.mandatoryBodyExpression(parameterType, true);
                    }
                    LOG.trace("Parameter #{} is the body parameter using expression {}", i, expression);
                    parameterInfo.setExpression(expression);
                    bodyParameters.add(parameterInfo);
                } else if (!bodyAnnotation && Exception.class.isAssignableFrom(parameterType)) {
                    parameterInfo.setExpression(ExpressionBuilder
                            .exchangeExceptionExpression(CastUtils.cast(parameterType, Exception.class)));
                } else if (firstExceptionType != null) {
                    // the first parameter that is not an exception
                    parameterInfo.setExpression(bodyIfNotExceptionExpression(parameterType, firstExceptionType));
                    firstExceptionType = null;
                } else {
                    // will ignore the expression for parameter evaluation
                }
            }
            LOG.trace("Parameter #{} has parameter info: {}", i, parameterInfo);
        }

        // now let's add the method to the repository
        return new MethodInfo(
                camelContext, clazz, method, parameters, bodyParameters, hasCustomAnnotation, hasHandlerAnnotation);
    }

    /**
     * The body if it is an exception of the given type, else the exception of this type on the exchange. Without one,
     * the body must be convertible to the type, as for any other first parameter.
     */
    private static Expression bodyOrExceptionExpression(Class<? extends Exception> type) {
        Expression exception = ExpressionBuilder.exchangeExceptionExpression(CastUtils.cast(type, Exception.class));
        Expression body = ExpressionBuilder.mandatoryBodyExpression(type, true);
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Object answer = exchange.getIn().getBody();
                if (!type.isInstance(answer)) {
                    answer = exception.evaluate(exchange, Object.class);
                }
                return answer != null ? answer : body.evaluate(exchange, Object.class);
            }

            @Override
            public String toString() {
                return "bodyOrException[" + type.getName() + "]";
            }
        };
    }

    /**
     * The body converted to the given type, or null if it is an exception of the other type, as then the first
     * parameter has the body.
     */
    private static Expression bodyIfNotExceptionExpression(Class<?> type, Class<? extends Exception> exceptionType) {
        Expression body = ExpressionBuilder.mandatoryBodyExpression(type, true);
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return exceptionType.isInstance(exchange.getIn().getBody()) ? null : body.evaluate(exchange, Object.class);
            }

            @Override
            public String toString() {
                return "bodyIfNotException[" + type.getName() + "]";
            }
        };
    }

    @SuppressWarnings("unchecked")
    protected List<Annotation>[] collectParameterAnnotations(Class<?> c, Method m) {
        List<Annotation>[] annotations = new List[m.getParameterCount()];
        for (int i = 0; i < annotations.length; i++) {
            annotations[i] = new ArrayList<>();
        }
        collectParameterAnnotations(c, m, annotations);
        return annotations;
    }

    protected void collectParameterAnnotations(Class<?> c, Method m, List<Annotation>[] a) {
        // because we are only looking for camel annotations then skip all stuff from JDKs
        if (c.getName().startsWith("java")) {
            return;
        }
        try {
            Annotation[][] pa = c.getDeclaredMethod(m.getName(), m.getParameterTypes()).getParameterAnnotations();
            for (int i = 0; i < pa.length; i++) {
                a[i].addAll(Arrays.asList(pa[i]));
            }
        } catch (NoSuchMethodException e) {
            // ignore no method with signature of m declared on c
        }
        for (Class<?> i : c.getInterfaces()) {
            collectParameterAnnotations(i, m, a);
        }
        if (!c.isInterface() && c.getSuperclass() != null && c.getSuperclass() != Object.class) {
            collectParameterAnnotations(c.getSuperclass(), m, a);
        }
    }

    /**
     * Choose one of the available methods to invoke if we can match the message body to the body parameter
     *
     * @param  pojo                         the bean to invoke a method on
     * @param  exchange                     the message exchange
     * @param  name                         an optional name of the method that must match, use <code>null</code> to
     *                                      indicate all methods
     * @return                              the method to invoke or null if no definitive method could be matched
     * @throws AmbiguousMethodCallException is thrown if cannot choose method due to ambiguity
     */
    protected MethodInfo chooseMethod(Object pojo, Exchange exchange, String name) throws AmbiguousMethodCallException {
        // @Handler should be select first
        // then any single method that has a custom @annotation
        // or any single method that has a match parameter type that matches the Exchange payload
        // and last then try to select the best among the rest

        // must use defensive copy, to avoid altering the shared lists
        List<MethodInfo> localOperationsWithBody = copyIfNotEmpty(operationsWithBody);
        List<MethodInfo> localOperationsWithNoBody = copyIfNotEmpty(operationsWithNoBody);
        List<MethodInfo> localOperationsWithCustomAnnotation = copyIfNotEmpty(operationsWithCustomAnnotation);
        List<MethodInfo> localOperationsWithHandlerAnnotation = copyIfNotEmpty(operationsWithHandlerAnnotation);

        // remove all abstract methods from all lists
        removeAllAbstractMethods(localOperationsWithBody);
        removeAllAbstractMethods(localOperationsWithNoBody);
        removeAllAbstractMethods(localOperationsWithCustomAnnotation);
        removeAllAbstractMethods(localOperationsWithHandlerAnnotation);

        // filter or clean methods based on whether a name is specified
        filterMethodLists(name, localOperationsWithHandlerAnnotation, localOperationsWithCustomAnnotation,
                localOperationsWithBody, localOperationsWithNoBody);

        // check for handler annotation methods
        MethodInfo handlerMethod = selectHandlerAnnotationMethod(exchange, localOperationsWithHandlerAnnotation);
        if (handlerMethod != null) {
            return handlerMethod;
        }

        // check for single custom annotation method
        if (hasSingleElement(localOperationsWithCustomAnnotation)) {
            return localOperationsWithCustomAnnotation.get(0);
        }

        // check for simple cases
        MethodInfo simpleMatch = selectSimpleMethodMatch(name, localOperationsWithBody,
                localOperationsWithNoBody, localOperationsWithCustomAnnotation);
        if (simpleMatch != null) {
            return simpleMatch;
        }

        // try to find best match from possible operations
        return selectFromPossibleOperations(exchange, name, localOperationsWithBody, localOperationsWithCustomAnnotation);
    }

    private List<MethodInfo> copyIfNotEmpty(List<MethodInfo> source) {
        return source.isEmpty() ? null : new ArrayList<>(source);
    }

    private void filterMethodLists(
            String name,
            List<MethodInfo> handlerOps,
            List<MethodInfo> customOps,
            List<MethodInfo> bodyOps,
            List<MethodInfo> noBodyOps) {
        if (name != null) {
            removeNonMatchingMethods(handlerOps, name);
            removeNonMatchingMethods(customOps, name);
            removeNonMatchingMethods(bodyOps, name);
            removeNonMatchingMethods(noBodyOps, name);
        } else {
            removeAllSetterOrGetterMethods(handlerOps);
            removeAllSetterOrGetterMethods(customOps);
            removeAllSetterOrGetterMethods(bodyOps);
            removeAllSetterOrGetterMethods(noBodyOps);
        }
    }

    private MethodInfo selectHandlerAnnotationMethod(Exchange exchange, List<MethodInfo> handlerOps)
            throws AmbiguousMethodCallException {
        if (handlerOps == null) {
            return null;
        }
        if (handlerOps.size() > 1) {
            throw new AmbiguousMethodCallException(exchange, handlerOps);
        }
        if (handlerOps.size() == 1) {
            return handlerOps.get(0);
        }
        return null;
    }

    private boolean hasSingleElement(List<?> list) {
        return list != null && list.size() == 1;
    }

    private MethodInfo selectSimpleMethodMatch(
            String name,
            List<MethodInfo> bodyOps,
            List<MethodInfo> noBodyOps,
            List<MethodInfo> customOps) {
        boolean noParameters = name != null && name.endsWith("()");
        if (noParameters && hasSingleElement(noBodyOps)) {
            return noBodyOps.get(0);
        }
        if (!noParameters && hasSingleElement(bodyOps) && customOps == null) {
            return bodyOps.get(0);
        }
        return null;
    }

    private MethodInfo selectFromPossibleOperations(
            Exchange exchange, String name,
            List<MethodInfo> bodyOps,
            List<MethodInfo> customOps)
            throws AmbiguousMethodCallException {
        if (bodyOps == null && customOps == null) {
            return null;
        }

        Collection<MethodInfo> possibleOperations = new ArrayList<>();
        if (bodyOps != null) {
            possibleOperations.addAll(bodyOps);
        }
        if (customOps != null) {
            possibleOperations.addAll(customOps);
        }

        if (possibleOperations.isEmpty()) {
            return null;
        }

        MethodInfo answer = selectByParameters(exchange, name, possibleOperations);
        if (answer == null) {
            answer = chooseMethodWithMatchingBody(exchange, possibleOperations, customOps);
        }
        if (answer == null && possibleOperations.size() > 1) {
            answer = getSingleCovariantMethod(possibleOperations);
        }
        if (answer == null) {
            throw new AmbiguousMethodCallException(exchange, possibleOperations);
        }
        return answer;
    }

    private MethodInfo selectByParameters(Exchange exchange, String name, Collection<MethodInfo> operations)
            throws AmbiguousMethodCallException {
        if (name == null) {
            return null;
        }
        String parameters = StringHelper.between(name, "(", ")");
        if (parameters == null) {
            return null;
        }
        LOG.trace("Choosing best matching method matching parameters: {}", parameters);
        return chooseMethodWithMatchingParameters(exchange, parameters, operations);
    }

    private MethodInfo chooseMethodWithMatchingParameters(
            Exchange exchange, String parameters, Collection<MethodInfo> operationList)
            throws AmbiguousMethodCallException {
        // we have hardcoded parameters so need to match that with the given operations
        int count = 0;
        for (@SuppressWarnings("unused")
        String o : ObjectHelper.createIterable(parameters)) {
            count++;
        }

        List<MethodInfo> operations = new ArrayList<>();
        for (MethodInfo info : operationList) {
            if (info.getParameters().size() == count) {
                operations.add(info);
            }
        }

        if (operations.isEmpty()) {
            return null;
        } else if (operations.size() == 1) {
            return operations.get(0);
        }

        // okay we still got multiple operations, so need to match the best one
        List<MethodInfo> candidates = new ArrayList<>();
        // look for best method without any type conversion
        MethodInfo fallbackCandidate = chooseBestPossibleMethod(exchange, parameters, false, operations, candidates);
        if (fallbackCandidate == null && candidates.isEmpty()) {
            // okay then look again for best method with type conversion
            fallbackCandidate = chooseBestPossibleMethod(exchange, parameters, true, operations, candidates);
        }
        if (candidates.size() > 1) {
            MethodInfo answer = getSingleCovariantMethod(candidates);
            if (answer != null) {
                return answer;
            }
        }
        return candidates.size() == 1 ? candidates.get(0) : fallbackCandidate;
    }

    private MethodInfo chooseBestPossibleMethod(
            Exchange exchange, String parameters, boolean allowConversion,
            List<MethodInfo> operations, List<MethodInfo> candidates) {
        MethodInfo fallbackCandidate = null;

        for (MethodInfo info : operations) {
            Iterator<?> it = ObjectHelper.createIterator(parameters, ",", false);
            int index = 0;
            boolean matches = true;
            while (it.hasNext()) {
                String parameter = (String) it.next();
                if (parameter != null) {
                    // must trim
                    parameter = parameter.trim();
                }

                Class<?> parameterType = BeanHelper.getValidParameterType(parameter);
                Class<?> expectedType = info.getParameters().get(index).getType();

                if (parameterType != null && expectedType != null) {

                    // if its a simple language then we need to evaluate the expression
                    // so we have the result and can find out what type the parameter actually is
                    if (StringHelper.hasStartToken(parameter, "simple")) {
                        LOG.trace(
                                "Evaluating simple expression for parameter #{}: {} to determine the class type of the parameter",
                                index, parameter);
                        Object out = getCamelContext().resolveLanguage("simple").createExpression(parameter).evaluate(exchange,
                                Object.class);
                        if (out != null) {
                            parameterType = out.getClass();
                        }
                    }

                    // skip java.lang.Object type, when we have multiple possible methods we want to avoid it if possible
                    if (Object.class.equals(expectedType)) {
                        fallbackCandidate = info;
                        matches = false;
                        break;
                    }

                    boolean matchingTypes = isParameterMatchingType(parameterType, expectedType);
                    if (!matchingTypes && allowConversion) {
                        matchingTypes
                                = getCamelContext().getTypeConverterRegistry().lookup(expectedType, parameterType) != null;
                    }
                    if (!matchingTypes) {
                        matches = false;
                        break;
                    }
                }

                index++;
            }

            if (matches) {
                candidates.add(info);
            }
        }
        return fallbackCandidate;
    }

    private boolean isParameterMatchingType(Class<?> parameterType, Class<?> expectedType) {
        if (Number.class.equals(parameterType)) {
            // number should match long/int/etc.
            if (Integer.class.isAssignableFrom(expectedType) || Long.class.isAssignableFrom(expectedType)
                    || int.class.isAssignableFrom(expectedType) || long.class.isAssignableFrom(expectedType)) {
                return true;
            }
        }
        if (Boolean.class.equals(parameterType)) {
            // boolean should match both Boolean and boolean
            if (Boolean.class.isAssignableFrom(expectedType) || boolean.class.isAssignableFrom(expectedType)) {
                return true;
            }
        }
        return expectedType.isAssignableFrom(parameterType);
        //        return parameterType.isAssignableFrom(expectedType);
    }

    private MethodInfo getSingleCovariantMethod(Collection<MethodInfo> candidates) {
        // if all the candidates are actually covariant, it doesn't matter which one we call
        MethodInfo firstCandidate = candidates.iterator().next();
        for (MethodInfo candidate : candidates) {
            if (!firstCandidate.isCovariantWith(candidate)) {
                return null;
            }
        }
        return firstCandidate;
    }

    private MethodInfo chooseMethodWithMatchingBody(
            Exchange exchange, Collection<MethodInfo> operationList,
            List<MethodInfo> operationsWithCustomAnnotation)
            throws AmbiguousMethodCallException {
        // see if we can find a method whose body param type matches the message body
        Message in = exchange.getIn();
        Object body = in.getBody();
        if (body != null) {
            Class<?> bodyType = body.getClass();
            if (LOG.isTraceEnabled()) {
                LOG.trace("Matching for method with a single parameter that matches type: {}", bodyType.getCanonicalName());
            }

            List<MethodInfo> possibles = new ArrayList<>();
            List<MethodInfo> possiblesWithException = null;
            for (MethodInfo methodInfo : operationList) {
                // test for MEP pattern matching
                boolean out = exchange.getPattern().isOutCapable();
                if (out && methodInfo.isReturnTypeVoid()) {
                    // skip this method as the MEP is Out so the method must return something
                    continue;
                }

                // try to match the arguments
                if (methodInfo.bodyParameterMatches(bodyType)) {
                    LOG.trace("Found a possible method: {}", methodInfo);
                    if (methodInfo.hasExceptionParameter()) {
                        // methods with accepts exceptions
                        if (possiblesWithException == null) {
                            possiblesWithException = new ArrayList<>();
                        }
                        possiblesWithException.add(methodInfo);
                    } else {
                        // regular methods with no exceptions
                        possibles.add(methodInfo);
                    }
                }
            }

            // find best suited method to use
            return chooseBestPossibleMethodInfo(exchange, operationList, body, possibles, possiblesWithException,
                    operationsWithCustomAnnotation);
        }

        // no match so return null
        return null;
    }

    private MethodInfo chooseBestPossibleMethodInfo(
            Exchange exchange, Collection<MethodInfo> operationList, Object body,
            List<MethodInfo> possibles, List<MethodInfo> possiblesWithException,
            List<MethodInfo> possibleWithCustomAnnotation)
            throws AmbiguousMethodCallException {

        Exception exception = ExpressionBuilder.exchangeExceptionExpression().evaluate(exchange, Exception.class);
        if (exception != null && possiblesWithException != null && possiblesWithException.size() == 1) {
            LOG.trace("Exchange has exception set so we prefer method that also has exception as parameter");
            // prefer the method that accepts exception in case we have an exception also
            return possiblesWithException.get(0);
        } else if (possibles.size() == 1) {
            return possibles.get(0);
        } else if (possibles.isEmpty()) {
            LOG.trace("No possible methods so now trying to convert body to parameter types");

            // let's try converting
            Object newBody = null;
            MethodInfo matched = null;
            List<MethodInfo> candidates = new ArrayList<>();
            for (MethodInfo methodInfo : operationList) {
                if (methodInfo.getBodyParameterType() != null) {
                    if (methodInfo.getBodyParameterType().isInstance(body)) {
                        return methodInfo;
                    }

                    // we should only try to convert, as we are looking for best match
                    Object value = exchange.getContext().getTypeConverter().tryConvertTo(methodInfo.getBodyParameterType(),
                            exchange, body);
                    if (value != null) {
                        if (LOG.isTraceEnabled()) {
                            LOG.trace("Converted body from: {} to: {}",
                                    body.getClass().getCanonicalName(), methodInfo.getBodyParameterType().getCanonicalName());
                        }
                        candidates.add(methodInfo);
                        newBody = value;
                        matched = methodInfo;
                    }
                }
            }
            if (candidates.size() > 1) {
                throw new AmbiguousMethodCallException(exchange, candidates);
            }
            if (matched != null) {
                LOG.trace("Setting converted body: {}", body);
                Message in = exchange.getIn();
                in.setBody(newBody);
                return matched;
            }
        } else {
            // if we only have a single method with custom annotations, let's use that one
            if (possibleWithCustomAnnotation != null && possibleWithCustomAnnotation.size() == 1) {
                MethodInfo answer = possibleWithCustomAnnotation.get(0);
                LOG.trace("There are only one method with annotations so we choose it: {}", answer);
                return answer;
            }
            // try to choose among multiple methods with annotations
            MethodInfo chosen = chooseMethodWithCustomAnnotations(possibles);
            if (chosen != null) {
                return chosen;
            }
            // just make sure the methods aren't all actually the same
            chosen = getSingleCovariantMethod(possibles);
            if (chosen != null) {
                return chosen;
            }
            throw new AmbiguousMethodCallException(exchange, possibles);
        }

        // cannot find a good method to use
        return null;
    }

    /**
     * Whether a method of this name is never a candidate for Camel Bean Binding, such as equals and the other methods
     * of java.lang.Object. getClass is one too, but an OGNL call of it is invoked on its own.
     *
     * @param  name the name of the method
     * @return      true if the name is excluded from Camel Bean Binding
     */
    public static boolean isExcludedMethodName(String name) {
        for (String s : EXCLUDED_METHOD_NAMES) {
            if (s.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Validates whether the given method is a valid candidate for Camel Bean Binding.
     *
     * @param  clazz  the class
     * @param  method the method
     * @return        true if valid, false to skip the method
     */
    protected boolean isValidMethod(Class<?> clazz, Method method) {
        // method name must not be in the excluded list
        String name = method.getName();
        if (isExcludedMethodName(name)) {
            return false;
        }

        // special for Object where clone is not allowed to be called directly
        if (Object.class == clazz && "clone".equals(name)) {
            return false;
        }

        // must not be a private method
        boolean privateMethod = Modifier.isPrivate(method.getModifiers());
        if (privateMethod) {
            return false;
        }

        // return type must not be an Exchange and it should not be a bridge method
        if (Exchange.class.isAssignableFrom(method.getReturnType()) || method.isBridge()) {
            return false;
        }

        // must not be a method added by Mockito (CGLIB or Byte Buddy)
        if (name.contains(CGLIB_METHOD_MARKER) || name.contains(BYTE_BUDDY_METHOD_MARKER)) {
            return false;
        }

        return true;
    }

    /**
     * Gets the most specific override of a given method, if any. Ignores overrides from synthetic classes. Indeed,
     * overrides may have already been found while inspecting sub classes. Or the given method could override an
     * interface extra method.
     *
     * @param  proposedMethodInfo the method for which a more specific override is searched
     * @return                    The already registered most specific override if any, otherwise <code>null</code>
     */
    private MethodInfo findMostSpecificOverride(MethodInfo proposedMethodInfo) {
        for (MethodInfo alreadyRegisteredMethodInfo : methodMap.values()) {
            Method alreadyRegisteredMethod = alreadyRegisteredMethodInfo.getMethod();
            Method proposedMethod = proposedMethodInfo.getMethod();

            if (!alreadyRegisteredMethod.getDeclaringClass().isSynthetic()
                    && isOverridingMethod(proposedMethod, alreadyRegisteredMethod)) {
                return alreadyRegisteredMethodInfo;
            } else if (isOverridingMethod(alreadyRegisteredMethod, proposedMethod)) {
                return proposedMethodInfo;
            }
        }

        return null;
    }

    /**
     * Wrapper loosely checking the bean type for overrides
     *
     * @see org.apache.camel.util.ObjectHelper#isOverridingMethod(Class, Method, Method, boolean)
     */
    private boolean isOverridingMethod(Method source, Method target) {
        return org.apache.camel.util.ObjectHelper.isOverridingMethod(getType(), source, target, false);
    }

    private MethodInfo chooseMethodWithCustomAnnotations(Collection<MethodInfo> possibles) {
        // if we have only one method with custom annotations let's choose that
        MethodInfo chosen = null;
        for (MethodInfo possible : possibles) {
            if (possible.hasCustomAnnotation()) {
                if (chosen != null) {
                    chosen = null;
                    break;
                } else {
                    chosen = possible;
                }
            }
        }
        return chosen;
    }

    /**
     * Creates an expression for the given parameter type if the parameter can be mapped automatically or null if the
     * parameter cannot be mapped due to insufficient annotations or not fitting with the default type conventions.
     */
    private Expression createParameterUnmarshalExpression(
            Method method,
            Class<?> parameterType, Annotation[] parameterAnnotation) {

        // look for a parameter annotation that converts into an expression
        for (Annotation annotation : parameterAnnotation) {
            Expression answer = createParameterUnmarshalExpressionForAnnotation(method, parameterType, annotation);
            if (answer != null) {
                return answer;
            }
        }
        return null;
    }

    private Expression createParameterUnmarshalExpressionForAnnotation(
            Method method,
            Class<?> parameterType, Annotation annotation) {
        if (annotation instanceof ExchangeProperty propertyAnnotation) {
            return ExpressionBuilder.exchangePropertyExpression(propertyAnnotation.value());
        } else if (annotation instanceof ExchangeProperties) {
            return ExpressionBuilder.exchangePropertiesExpression();
        } else if (annotation instanceof Header headerAnnotation) {
            return ExpressionBuilder.headerExpression(headerAnnotation.value());
        } else if (annotation instanceof Headers) {
            return ExpressionBuilder.headersExpression();
        } else if (annotation instanceof Variable variableAnnotation) {
            return ExpressionBuilder.variableExpression(variableAnnotation.value());
        } else if (annotation instanceof Variables) {
            return ExpressionBuilder.variablesExpression();
        } else if (annotation instanceof ExchangeException) {
            return ExpressionBuilder.exchangeExceptionExpression(CastUtils.cast(parameterType, Exception.class));
        } else if (annotation instanceof PropertyInject propertyAnnotation) {
            Expression inject = ExpressionBuilder.propertiesComponentExpression(propertyAnnotation.value(),
                    propertyAnnotation.defaultValue());
            return ExpressionBuilder.convertToExpression(inject, parameterType);
        } else {
            LanguageAnnotation languageAnnotation = annotation.annotationType().getAnnotation(LanguageAnnotation.class);
            if (languageAnnotation != null) {
                Class<?> type = languageAnnotation.factory();
                if (type == Object.class) {
                    // use the default factory
                    type = DefaultAnnotationExpressionFactory.class;
                }
                Object object = camelContext.getInjector().newInstance(type);
                if (object instanceof AnnotationExpressionFactory expressionFactory) {
                    return expressionFactory.createExpression(camelContext, annotation, languageAnnotation, parameterType);
                } else {
                    LOG.warn(
                            "Ignoring bad annotation: {} on method: {} which declares a factory {} which does not implement {}",
                            languageAnnotation, method, type.getName(), AnnotationExpressionFactory.class.getName());
                }
            }
        }

        return null;
    }

    private static void removeAllSetterOrGetterMethods(List<MethodInfo> methods) {
        if (methods == null) {
            return;
        }
        Iterator<MethodInfo> it = methods.iterator();
        while (it.hasNext()) {
            MethodInfo info = it.next();
            if (isGetter(info.getMethod())) {
                // skip getters
                it.remove();
            } else if (isSetter(info.getMethod())) {
                // skip setters
                it.remove();
            }
        }
    }

    private void removeNonMatchingMethods(List<MethodInfo> methods, String name) {
        if (methods != null) {
            methods.removeIf(info -> !matchMethod(info.getMethod(), name));
        }
    }

    private void removeAllAbstractMethods(List<MethodInfo> methods) {
        if (methods == null) {
            return;
        }
        Iterator<MethodInfo> it = methods.iterator();
        while (it.hasNext()) {
            MethodInfo info = it.next();
            // if the class is an interface then keep the method
            boolean isFromInterface = Modifier.isInterface(info.getMethod().getDeclaringClass().getModifiers());
            if (!isFromInterface && Modifier.isAbstract(info.getMethod().getModifiers())) {
                // we cannot invoke an abstract method
                it.remove();
            }
        }
    }

    private boolean matchMethod(Method method, String methodName) {
        if (methodName == null) {
            return true;
        }

        if (methodName.contains("(") && !methodName.endsWith(")")) {
            throw new IllegalArgumentException("Name must have both starting and ending parenthesis, was: " + methodName);
        }

        // do not use qualifier for name matching
        String name = methodName;
        if (name.contains("(")) {
            name = StringHelper.before(name, "(");
        }

        // must match name
        if (name != null && !name.equals(method.getName())) {
            return false;
        }

        // is it a method with no parameters
        boolean noParameters = methodName.endsWith("()");
        if (noParameters) {
            return method.getParameterCount() == 0;
        }

        // match qualifier types which is used to select among overloaded methods
        String types = StringHelper.betweenOuterPair(methodName, '(', ')');
        if (org.apache.camel.util.ObjectHelper.isNotEmpty(types)) {
            // we must qualify based on types to match method
            // split the same way as the parameter values (see MethodInfo)
            String[] parameters = StringQuoteHelper.splitSafeQuote(types, ',', true, true, true);
            Class<?>[] parameterTypes = null;
            Iterator<?> it = ObjectHelper.createIterator(parameters);
            for (int i = 0; i < method.getParameterCount(); i++) {
                if (it.hasNext()) {
                    if (parameterTypes == null) {
                        parameterTypes = method.getParameterTypes();
                    }
                    Class<?> parameterType = parameterTypes[i];

                    String qualifyType = (String) it.next();
                    if (org.apache.camel.util.ObjectHelper.isEmpty(qualifyType)) {
                        continue;
                    }
                    // trim the type
                    qualifyType = qualifyType.trim();
                    String value = qualifyType;
                    int pos1 = qualifyType.indexOf(' ');
                    int pos2 = qualifyType.indexOf(".class");
                    if (pos1 != -1 && pos2 != -1 && pos1 > pos2) {
                        // a parameter can include type in the syntax to help with choosing correct method
                        // therefore we need to check if type is provided in syntax (name.class value, name2.class value2, ...)
                        value = qualifyType.substring(pos1);
                        value = value.trim();
                        qualifyType = qualifyType.substring(0, pos1);
                        qualifyType = qualifyType.trim();
                    }

                    if ("*".equals(qualifyType)) {
                        // * is a wildcard so we accept and match that parameter type
                        continue;
                    }

                    // if qualify type indeed is a class, then it must be assignable with the parameter type
                    Boolean assignable = BeanHelper.isAssignableToExpectedType(getCamelContext().getClassResolver(),
                            qualifyType, parameterType);
                    // the method will return null if the qualifyType is not a class
                    if (assignable != null && !assignable) {
                        return false;
                    }

                    if (!qualifyType.endsWith(".class")
                            && !BeanHelper.isValidParameterValue(value)) {
                        // its a parameter value, so continue to next parameter
                        // as we should only check for FQN/type parameters
                        return false;
                    }

                } else {
                    // there method has more parameters than was specified in the method name qualifiers
                    return false;
                }
            }

            // if the method has no more types then we can only regard it as matched
            // if there are no more qualifiers
            if (it.hasNext()) {
                return false;
            }
        }

        // the method matched
        return true;
    }

    private static Class<?> getTargetClass(Class<?> clazz) {
        if (clazz != null
                && (clazz.getName().contains(CGLIB_CLASS_SEPARATOR) || clazz.getName().endsWith(CLIENT_PROXY_SUFFIX)
                        || clazz.getName().endsWith(SUBCLASS_SUFFIX))) {
            Class<?> superClass = clazz.getSuperclass();
            if (superClass != null && !Object.class.equals(superClass)) {
                return superClass;
            }
        }
        return clazz;
    }

    /**
     * Do we have a method with the given name?
     * <p>
     * Shorthand method names for getters is supported, so you can pass in eg 'name' and Camel will can find the real
     * 'getName' method instead.
     *
     * @param  methodName the method name
     * @return            <code>true</code> if we have such a method.
     */
    public boolean hasMethod(String methodName) {
        return getOperations(methodName) != null;
    }

    /**
     * Do we have a static method with the given name.
     * <p>
     * Shorthand method names for getters is supported, so you can pass in eg 'name' and Camel will can find the real
     * 'getName' method instead.
     *
     * @param  methodName the method name
     * @return            <code>true</code> if we have such a static method.
     */
    public boolean hasStaticMethod(String methodName) {
        List<MethodInfo> methods = getOperations(methodName);
        if (methods == null || methods.isEmpty()) {
            return false;
        }
        for (MethodInfo method : methods) {
            if (method.isStaticMethod()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the bean class has any public constructors.
     */
    public boolean hasPublicConstructors() {
        return publicConstructors;
    }

    /**
     * Returns whether the bean class has any public no-arg constructors.
     */
    public boolean hasPublicNoArgConstructors() {
        return publicNoArgConstructors;
    }

    /**
     * Gets the list of methods sorted by A..Z method name.
     *
     * @return the methods.
     */
    public List<MethodInfo> getMethods() {
        if (operations.isEmpty()) {
            return Collections.emptyList();
        }

        List<MethodInfo> methods = new ArrayList<>();
        for (Collection<MethodInfo> col : operations.values()) {
            methods.addAll(col);
        }

        if (methods.size() > 1) {
            // sort the methods by name A..Z
            methods.sort(Comparator.comparing(o -> o.getMethod().getName()));
        }
        return methods;
    }

    /**
     * Does any of the methods have a Canel @Handler annotation.
     */
    public boolean hasAnyMethodHandlerAnnotation() {
        return !operationsWithHandlerAnnotation.isEmpty();
    }

    /**
     * Get the operation(s) with the given name. We can have multiple when methods is overloaded.
     * <p>
     * Shorthand method names for getters is supported, so you can pass in eg 'name' and Camel will can find the real
     * 'getName' method instead.
     *
     * @param  methodName the method name
     * @return            the found method, or <code>null</code> if not found
     */
    private List<MethodInfo> getOperations(String methodName) {
        // do not use qualifier for name
        if (methodName.contains("(")) {
            methodName = StringHelper.before(methodName, "(");
        }

        List<MethodInfo> answer = operations.get(methodName);
        if (answer != null) {
            return answer;
        }

        // now try all getters to see if any of those matched the methodName
        for (Method method : methodMap.keySet()) {
            if (isGetter(method)) {
                String shorthandMethodName = getGetterShorthandName(method);
                // if the two names matches then see if we can find it using that name
                if (methodName != null && methodName.equals(shorthandMethodName)) {
                    return operations.get(method.getName());
                }
            }
        }

        return null;
    }

    public static boolean isGetter(Method method) {
        String name = method.getName();
        Class<?> type = method.getReturnType();
        int parameterCount = method.getParameterCount();

        // is it a getXXX method
        if (name.startsWith("get") && name.length() >= 4 && Character.isUpperCase(name.charAt(3))) {
            return parameterCount == 0 && !type.equals(Void.TYPE);
        }

        // special for isXXX boolean
        if (name.startsWith("is") && name.length() >= 3 && Character.isUpperCase(name.charAt(2))) {
            return parameterCount == 0 && type.getSimpleName().equalsIgnoreCase("boolean");
        }

        return false;
    }

    public static boolean isSetter(Method method) {
        String name = method.getName();
        Class<?> type = method.getReturnType();
        int parameterCount = method.getParameterCount();

        // is it a setXXX method
        boolean validName = name.startsWith("set") && name.length() >= 4 && Character.isUpperCase(name.charAt(3));
        if (validName && parameterCount == 1) {
            // a setXXX can also be a builder pattern so check for its return type is itself
            return type.equals(Void.TYPE);
        }

        return false;
    }

    public static String getGetterShorthandName(Method method) {
        if (!isGetter(method)) {
            return method.getName();
        }

        String name = method.getName();
        if (name.startsWith("get")) {
            name = name.substring(3);
            name = name.substring(0, 1).toLowerCase(Locale.ENGLISH) + name.substring(1);
        } else if (name.startsWith("is")) {
            name = name.substring(2);
            name = name.substring(0, 1).toLowerCase(Locale.ENGLISH) + name.substring(1);
        }

        return name;
    }

}
