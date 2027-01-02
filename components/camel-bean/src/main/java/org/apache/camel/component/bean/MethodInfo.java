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
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.DynamicRouter;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Expression;
import org.apache.camel.ExpressionEvaluationException;
import org.apache.camel.InOnly;
import org.apache.camel.InOut;
import org.apache.camel.Message;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.Pattern;
import org.apache.camel.Processor;
import org.apache.camel.RecipientList;
import org.apache.camel.RoutingSlip;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.StreamCache;
import org.apache.camel.spi.ErrorHandlerAware;
import org.apache.camel.support.DefaultMessage;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ExpressionAdapter;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.StringQuoteHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.util.ObjectHelper.asList;
import static org.apache.camel.util.ObjectHelper.asString;

/**
 * Information about a method to be used for invocation.
 */
public class MethodInfo {
    private static final Logger LOG = LoggerFactory.getLogger(MethodInfo.class);

    private final CamelContext camelContext;
    private final Class<?> type;
    private final Method method;
    private final List<ParameterInfo> parameters;
    private final List<ParameterInfo> bodyParameters;
    private final boolean hasCustomAnnotation;
    private final boolean hasHandlerAnnotation;
    private final Expression parametersExpression;
    private ExchangePattern pattern = ExchangePattern.InOut;
    private AsyncProcessor recipientList;
    private AsyncProcessor routingSlip;
    private AsyncProcessor dynamicRouter;

    /**
     * Adapter to invoke the method which has been annotated with the @DynamicRouter
     */
    private final class DynamicRouterExpression extends ExpressionAdapter {
        private final Object pojo;

        private DynamicRouterExpression(Object pojo) {
            this.pojo = pojo;
        }

        @Override
        public Object evaluate(Exchange exchange) {
            // evaluate arguments on each invocation as the parameters can have changed/updated since last invocation
            final Object[] arguments = parametersExpression.evaluate(exchange, Object[].class);
            try {
                return invoke(method, pojo, arguments, exchange);
            } catch (Exception e) {
                throw RuntimeCamelException.wrapRuntimeCamelException(e);
            }
        }

        @Override
        public String toString() {
            return "DynamicRouter[invoking: " + method + " on bean: " + pojo + "]";
        }
    }

    public MethodInfo(CamelContext camelContext, Class<?> type, Method method, List<ParameterInfo> parameters,
                      List<ParameterInfo> bodyParameters,
                      boolean hasCustomAnnotation, boolean hasHandlerAnnotation) {
        this.camelContext = camelContext;
        this.type = type;
        this.method = method;
        this.parameters = parameters;
        this.bodyParameters = bodyParameters;
        this.hasCustomAnnotation = hasCustomAnnotation;
        this.hasHandlerAnnotation = hasHandlerAnnotation;
        this.parametersExpression = createParametersExpression();

        Map<Class<?>, Annotation> collectedMethodAnnotation = collectMethodAnnotations(type, method);

        // configure MEP if there was an annotation with @Pattern/@InOnly/@InOut
        ExchangePattern aep = findExchangePatternAnnotation(collectedMethodAnnotation);
        if (aep != null) {
            pattern = aep;
        }

        RoutingSlip routingSlipAnnotation
                = (RoutingSlip) collectedMethodAnnotation.get(RoutingSlip.class);
        if (routingSlipAnnotation != null) {
            routingSlip = PluginHelper.getAnnotationBasedProcessorFactory(camelContext)
                    .createRoutingSlip(camelContext, routingSlipAnnotation);
        }

        DynamicRouter dynamicRouterAnnotation
                = (DynamicRouter) collectedMethodAnnotation.get(DynamicRouter.class);
        if (dynamicRouterAnnotation != null) {
            dynamicRouter = PluginHelper.getAnnotationBasedProcessorFactory(camelContext)
                    .createDynamicRouter(camelContext, dynamicRouterAnnotation);
        }

        RecipientList recipientListAnnotation
                = (RecipientList) collectedMethodAnnotation.get(RecipientList.class);
        if (recipientListAnnotation != null) {
            recipientList = PluginHelper.getAnnotationBasedProcessorFactory(camelContext)
                    .createRecipientList(camelContext, recipientListAnnotation);
        }
    }

    /**
     * Finds the oneway annotation in priority order; look for method level annotations first, then the class level
     * annotations, then super class annotations then interface annotations
     */
    private Map<Class<?>, Annotation> collectMethodAnnotations(Class<?> c, Method method) {
        Map<Class<?>, Annotation> annotations = new HashMap<>();

        Set<Class<?>> search = new LinkedHashSet<>();
        // first look for the top class itself and its super classes
        addTypeAndSuperTypes(c, search);
        // and interfaces for all the classes as last
        Set<Class<?>> searchInterfaces = new LinkedHashSet<>();
        for (Class<?> aClazz : search) {
            Class<?>[] interfaces = aClazz.getInterfaces();
            for (Class<?> anInterface : interfaces) {
                addTypeAndSuperTypes(anInterface, searchInterfaces);
            }
        }
        search.addAll(searchInterfaces);
        collectMethodAnnotations(search.iterator(), method.getName(), annotations);
        return annotations;
    }

    /**
     * Adds the current class and all of its base classes (apart from {@link Object} to the given list
     */
    private static void addTypeAndSuperTypes(Class<?> type, Set<Class<?>> result) {
        for (Class<?> t = type; t != null && t != Object.class; t = t.getSuperclass()) {
            result.add(t);
        }
    }

    private void collectMethodAnnotations(
            Iterator<?> it, String targetMethodName, Map<Class<?>, Annotation> annotations) {
        Class<?>[] paramTypes = method.getParameterTypes();
        boolean aep = false;
        while (it.hasNext()) {
            Class<?> searchType = (Class<?>) it.next();
            Method[] methods = searchType.isInterface() ? searchType.getMethods() : searchType.getDeclaredMethods();
            for (Method method : methods) {
                if (targetMethodName.equals(method.getName()) && Arrays.equals(paramTypes, method.getParameterTypes())) {
                    for (Annotation a : method.getAnnotations()) {
                        // favour existing annotation so only add if not exists
                        Class<?> at = a.annotationType();

                        annotations.putIfAbsent(at, a);

                        Annotation pattern = findPatternAnnotation(a);
                        if (pattern != null) {
                            aep = true;
                            annotations.putIfAbsent(pattern.annotationType(), pattern);
                        }
                    }
                }
            }
            // special for @Pattern/@InOut/@InOnly
            if (!aep) {
                // look for this on class level
                for (Annotation a : searchType.getAnnotations()) {
                    // favour existing annotation so only add if not exists
                    Annotation pattern = findPatternAnnotation(a);
                    if (pattern != null && !annotations.containsKey(pattern.annotationType())) {
                        aep = true;
                        annotations.put(pattern.annotationType(), pattern);
                    }
                }
            }
        }
    }

    /**
     * Finds the annotation that sets the exchange pattern: the given annotation when it is @Pattern, @InOut or @InOnly,
     * or the @Pattern on a custom annotation.
     *
     * @return the annotation, or <tt>null</tt> if the given annotation does not set an exchange pattern
     */
    private static Annotation findPatternAnnotation(Annotation annotation) {
        Class<? extends Annotation> type = annotation.annotationType();
        if (type == Pattern.class || type == InOnly.class || type == InOut.class) {
            return annotation;
        }
        return type.getAnnotation(Pattern.class);
    }

    @Override
    public String toString() {
        return method.toString();
    }

    /**
     * For fine grained error handling for outputs of this EIP. The base error handler is used as base and then cloned
     * for each output processor.
     *
     * This is used internally only by Camel - not for end users.
     */
    public void setErrorHandler(Processor errorHandler) {
        // special for @RecipientList which needs to be injected with error handler it should use
        if (recipientList instanceof ErrorHandlerAware errorhandleraware) {
            errorhandleraware.setErrorHandler(errorHandler);
        }
    }

    private Object[] initializeArguments(boolean hasParameters, Exchange exchange) {
        if (hasParameters) {
            if (parametersExpression != null) {
                parametersExpression.init(camelContext);
                return parametersExpression.evaluate(exchange, Object[].class);
            }
        }

        return null;
    }

    public MethodInvocation createMethodInvocation(final Object pojo, boolean hasParameters, final Exchange exchange) {
        final Object[] arguments = initializeArguments(hasParameters, exchange);

        return new MethodInvocation() {
            public Method getMethod() {
                return method;
            }

            public Object[] getArguments() {
                return arguments;
            }

            public boolean proceed(AsyncCallback callback) {
                try {
                    // reset cached streams so they can be read again
                    MessageHelper.resetStreamCache(exchange.getIn());
                    return doProceed(callback);
                } catch (InvocationTargetException e) {
                    // the bean method threw: reflection wraps any Throwable, a VirtualMachineError included
                    return failed(e.getTargetException(), callback);
                } catch (Throwable e) {
                    // any Throwable, not only an Exception, such as an Error from a returned Callable
                    return failed(e, callback);
                }
            }

            private boolean failed(Throwable e, AsyncCallback callback) {
                // any Throwable, a VirtualMachineError included, as in DelegateSyncProcessor: the exchange fails with it
                // (the error handler does not recover a VirtualMachineError, CAMEL-27515)
                exchange.setException(e);
                callback.done(true);
                return true;
            }

            private boolean doProceed(AsyncCallback callback) throws Exception {
                // dynamic router should be invoked beforehand
                if (dynamicRouter != null) {
                    return dynamicRouterInvocation(callback);
                }

                // invoke pojo
                if (LOG.isTraceEnabled()) {
                    LOG.trace(">>>> invoking: {} on bean: {} with arguments: {} for exchange: {}", method, pojo,
                            asString(arguments), exchange);
                }
                Object result = invoke(method, pojo, arguments, exchange);

                // the method may be a closure or chained method returning a callable which should be called
                if (result instanceof Callable callable) {
                    LOG.trace("Method returned Callback which will be called: {}", result);
                    Object callableResult = (callable).call();
                    if (callableResult != null) {
                        result = callableResult;
                    } else {
                        // if callable returned null we should not change the body
                        result = Void.TYPE;
                    }
                }

                if (recipientList != null) {
                    return recipientListInvocation(callback, result);
                }
                if (routingSlip != null) {
                    return routingSlipInvocation(callback, result);
                }

                //If it's Java 8 async result
                if (CompletionStage.class.isAssignableFrom(method.getReturnType())) {
                    if (result == null) {
                        throw new RuntimeCamelException(
                                "Bean method " + method.getDeclaringClass().getName() + "." + method.getName()
                                                        + " returned null CompletionStage");
                    }
                    CompletionStage<?> completionStage = (CompletionStage<?>) result;

                    completionStage
                            .whenComplete((resultObject, e) -> {
                                if (e != null) {
                                    exchange.setException(e);
                                } else if (resultObject != null) {
                                    fillResult(exchange, resultObject);
                                }
                                callback.done(false);
                            });
                    return false;
                }

                // if the method returns something then set the value returned on the Exchange
                if (result != Void.TYPE && !method.getReturnType().equals(Void.TYPE)) {
                    fillResult(exchange, result);
                }

                // we did not use any of the eips, but just invoked the bean
                // so notify the callback we are done synchronously
                callback.done(true);
                return true;
            }

            private boolean routingSlipInvocation(AsyncCallback callback, Object result) {
                if (!ServiceHelper.isStarted(routingSlip)) {
                    ServiceHelper.startService(routingSlip);
                }
                exchange.setProperty(ExchangePropertyKey.EVALUATE_EXPRESSION_RESULT, result);
                return routingSlip.process(exchange, callback);
            }

            private boolean recipientListInvocation(AsyncCallback callback, Object result) {
                // ensure its started
                if (!ServiceHelper.isStarted(recipientList)) {
                    ServiceHelper.startService(recipientList);
                }
                exchange.setProperty(ExchangePropertyKey.EVALUATE_EXPRESSION_RESULT, result);
                return recipientList.process(exchange, callback);
            }

            private boolean dynamicRouterInvocation(AsyncCallback callback) {
                if (!ServiceHelper.isStarted(dynamicRouter)) {
                    ServiceHelper.startService(dynamicRouter);
                }
                // use an expression which invokes the method to be used by dynamic router
                Expression expression = new DynamicRouterExpression(pojo);
                expression.init(camelContext);
                exchange.setProperty(ExchangePropertyKey.EVALUATE_EXPRESSION_RESULT, expression);
                return dynamicRouter.process(exchange, callback);
            }

            public Object getThis() {
                return pojo;
            }

            public AccessibleObject getStaticPart() {
                return method;
            }
        };
    }

    private void fillResult(Exchange exchange, Object result) {
        LOG.trace("Setting bean invocation result : {}", result);

        // the bean component forces OUT if the MEP is OUT capable
        boolean out = exchange.hasOut() || ExchangeHelper.isOutCapable(exchange);
        Message old;
        if (out) {
            old = exchange.getOut();
            // propagate headers
            exchange.getOut().getHeaders().putAll(exchange.getIn().getHeaders());
        } else {
            old = exchange.getIn();
        }

        // create a new message container, so we do not drag specialized message objects along
        // but that is only needed if the old message is a specialized message
        boolean copyNeeded = !(old.getClass().equals(DefaultMessage.class));

        if (copyNeeded) {
            Message msg = new DefaultMessage(exchange.getContext());
            msg.copyFromWithNewBody(old, result);

            // replace message on exchange
            ExchangeHelper.replaceMessage(exchange, msg, false);
        } else {
            // no copy needed so set replace value directly
            old.setBody(result);
        }
    }

    public Class<?> getType() {
        return type;
    }

    public Method getMethod() {
        return method;
    }

    /**
     * Returns the {@link org.apache.camel.ExchangePattern} that should be used when invoking this method. This value
     * defaults to {@link org.apache.camel.ExchangePattern#InOut} unless some {@link org.apache.camel.Pattern}
     * annotation is used to override the message exchange pattern.
     *
     * @return the exchange pattern to use for invoking this method.
     */
    public ExchangePattern getPattern() {
        return pattern;
    }

    public Expression getParametersExpression() {
        return parametersExpression;
    }

    public List<ParameterInfo> getBodyParameters() {
        return bodyParameters;
    }

    public Class<?> getBodyParameterType() {
        if (bodyParameters.isEmpty()) {
            return null;
        }
        ParameterInfo parameterInfo = bodyParameters.get(0);
        return parameterInfo.getType();
    }

    public boolean bodyParameterMatches(Class<?> bodyType) {
        Class<?> actualType = getBodyParameterType();
        return actualType != null && org.apache.camel.util.ObjectHelper.isAssignableFrom(bodyType, actualType);
    }

    public List<ParameterInfo> getParameters() {
        return parameters;
    }

    /**
     * The annotations of each parameter, in declaration order.
     * <p>
     * Same shape as {@link Method#getParameterAnnotations()}, except that an annotation declared on the method of an
     * interface or of a superclass is found as well, which {@link Method} does not do. This is what makes the
     * annotations of a bean reachable when the registered instance is a class generated by a framework and the
     * annotations sit on the interface it implements.
     * <p>
     * The one-to-one mapping with the method's declared parameters holds for the {@link MethodInfo} that
     * {@link BeanInfo} builds, which keeps every declared parameter, in order. A {@link MethodInfo} constructed
     * directly with a filtered parameter list does not line up with {@link Method#getParameters()}.
     *
     * @return one array of annotations per parameter, empty when the method takes no parameter
     * @since  4.25
     */
    public Annotation[][] getParameterAnnotations() {
        Annotation[][] answer = new Annotation[parameters.size()][];
        for (int i = 0; i < parameters.size(); i++) {
            answer[i] = parameters.get(i).getAnnotations();
        }
        return answer;
    }

    public boolean hasBodyParameter() {
        return !bodyParameters.isEmpty();
    }

    public boolean hasCustomAnnotation() {
        return hasCustomAnnotation;
    }

    public boolean hasHandlerAnnotation() {
        return hasHandlerAnnotation;
    }

    public boolean hasParameters() {
        return !parameters.isEmpty();
    }

    public boolean isReturnTypeVoid() {
        return method.getReturnType() == void.class;
    }

    public boolean isStaticMethod() {
        return Modifier.isStatic(method.getModifiers());
    }

    /**
     * Returns true if this method is covariant with the specified method (this method may above or below the specified
     * method in the class hierarchy)
     */
    public boolean isCovariantWith(MethodInfo method) {
        return method.getMethod().getName().equals(this.getMethod().getName())
                && (method.getMethod().getReturnType().isAssignableFrom(this.getMethod().getReturnType())
                        || this.getMethod().getReturnType().isAssignableFrom(method.getMethod().getReturnType()))
                && Arrays.deepEquals(method.getMethod().getParameterTypes(), this.getMethod().getParameterTypes());
    }

    protected Object invoke(Method mth, Object pojo, Object[] arguments, Exchange exchange) throws InvocationTargetException {
        try {
            return ObjectHelper.invokeMethodSafe(mth, pojo, arguments);
        } catch (IllegalAccessException e) {
            throw new RuntimeExchangeException(
                    "IllegalAccessException occurred invoking method: " + mth + " using arguments: " + asList(arguments),
                    exchange, e);
        } catch (IllegalArgumentException e) {
            throw new RuntimeExchangeException(
                    "IllegalArgumentException occurred invoking method: " + mth + " using arguments: " + asList(arguments)
                                               + argumentsHint(mth, arguments),
                    exchange, e);
        }
    }

    /**
     * A method with several parameters gets the body as the first and nothing for the others: say that the arguments
     * are written in the method name.
     */
    private static String argumentsHint(Method mth, Object[] arguments) {
        Class<?>[] types = mth.getParameterTypes();
        if (types.length < 2 || arguments == null) {
            return "";
        }
        boolean nullForPrimitive = false;
        for (int i = 0; i < types.length && i < arguments.length; i++) {
            if (arguments[i] == null && types[i].isPrimitive()) {
                nullForPrimitive = true;
            }
        }
        if (!nullForPrimitive && arguments.length == types.length) {
            return "";
        }
        StringBuilder sb = new StringBuilder(" (the method takes ").append(types.length)
                .append(" parameters and only the message body is bound by default: pass them in the method name, for"
                        + " example method: \"")
                .append(mth.getName()).append("(${body}");
        for (int i = 1; i < types.length; i++) {
            sb.append(", ").append(types[i].isPrimitive() || Number.class.isAssignableFrom(types[i]) ? "1" : "'value'");
        }
        sb.append(")\"; ${header.name} and ${exchangeProperty.name} work too)");
        return sb.toString();
    }

    protected Expression[] createParameterExpressions() {
        final int size = parameters.size();
        LOG.trace("Creating parameters expression for {} parameters", size);

        final Expression[] expressions = new Expression[size];
        for (int i = 0; i < size; i++) {
            Expression parameterExpression = parameters.get(i).getExpression();
            expressions[i] = parameterExpression;
            LOG.trace("Parameter #{} has expression: {}", i, parameterExpression);
        }

        return expressions;
    }

    protected Expression createParametersExpression() {
        return new ParameterExpression(createParameterExpressions());
    }

    protected ExchangePattern findExchangePatternAnnotation(Map<Class<?>, Annotation> collectedMethodAnnotation) {
        if (collectedMethodAnnotation.get(InOnly.class) != null) {
            return ExchangePattern.InOnly;
        } else if (collectedMethodAnnotation.get(InOut.class) != null) {
            return ExchangePattern.InOut;
        } else {
            Pattern pattern = (Pattern) collectedMethodAnnotation.get(Pattern.class);
            return pattern != null ? pattern.value() : null;
        }
    }

    protected boolean hasExceptionParameter() {
        for (ParameterInfo parameter : parameters) {
            if (Exception.class.isAssignableFrom(parameter.getType())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Expression to evaluate the bean parameter parameters and provide the correct values when the method is invoked.
     */
    private final class ParameterExpression implements Expression {
        private final Expression[] expressions;

        ParameterExpression(Expression[] expressions) {
            this.expressions = expressions;
        }

        @Override
        public void init(CamelContext context) {
            if (expressions != null) {
                for (Expression exp : expressions) {
                    if (exp != null) {
                        exp.init(context);
                    }
                }
            }
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T evaluate(Exchange exchange, Class<T> type) {
            Object body = exchange.getIn().getBody();

            // if there was an explicit method name to invoke, then we should support using
            // any provided parameter values in the method name
            String methodName = exchange.getProperty(BeanConstants.BEAN_METHOD_NAME, String.class);
            // the parameter values is between the parenthesis
            String methodParameters = StringHelper.betweenOuterPair(methodName, '(', ')');
            // use an iterator to walk the parameter values
            Iterator<?> it = null;
            if (methodParameters != null) {
                // split the parameters safely separated by comma, but beware that we can have
                // quoted parameters which contains comma as well, so do a safe quote split (keep quotes)
                // and a parameter such as ${body.substring(0, 3)} can have comma inside parenthesis
                String[] parameters = StringQuoteHelper.splitSafeQuote(methodParameters, ',', true, true, true);
                it = ObjectHelper.createIterator(parameters, ",", true);
            }

            // remove headers as they should not be propagated
            // we need to do this before the expressions gets evaluated as it may contain
            // a @Bean expression which would by mistake read these headers. So the headers
            // must be removed at this point of time
            if (methodName != null) {
                exchange.removeProperty(BeanConstants.BEAN_METHOD_NAME);
            }

            Object[] answer = evaluateParameterExpressions(exchange, body, it);
            return (T) answer;
        }

        /**
         * Evaluates all the parameter expressions
         */
        private Object[] evaluateParameterExpressions(Exchange exchange, Object body, Iterator<?> it) {
            Object[] answer = new Object[expressions != null ? expressions.length : 1];
            for (int i = 0; expressions == null || i < expressions.length; i++) {
                if (body instanceof StreamCache streamcache2) {
                    // need to reset stream cache for each expression as you may access the message body in multiple parameters
                    (streamcache2).reset();
                }

                // whether its vararg
                boolean varargs = parameters.get(i).isVarargs();
                // and the expected parameter type
                Class<?> parameterType = parameters.get(i).getType();
                // the value for the parameter to use
                Object value = null;

                if (varargs) {
                    value = evaluateVarargsParameterExpressions(exchange, body, it);
                } else {
                    // grab the parameter value for the given index
                    Object parameterValue = it != null && it.hasNext() ? it.next() : null;
                    // prefer to use parameter value if given, as they override any bean parameter binding
                    // we should skip * as its a type placeholder to indicate any type
                    if (parameterValue != null && !parameterValue.equals("*")) {
                        // evaluate the parameter value binding
                        value = evaluateParameterValue(exchange, i, parameterValue, parameterType, false);
                    }
                }
                // use bean parameter binding, if still no value
                Expression expression = expressions != null ? expressions[i] : null;
                if (value == null && expression != null) {
                    value = evaluateParameterBinding(exchange, expression, i, parameterType, false);
                }
                // remember the value to use
                if (value != Void.TYPE) {
                    answer[i] = value;
                }
            }

            return answer;
        }

        /**
         * Evaluate the remainder parameter as a single vararg
         */
        private Object evaluateVarargsParameterExpressions(Exchange exchange, Object body, Iterator<?> it) {
            // special for varargs
            if (body instanceof StreamCache streamcache) {
                // need to reset stream cache for each expression as you may access the message body in multiple parameters
                (streamcache).reset();
            }
            List<Object> answer = new ArrayList<>();
            int i = 0;
            while (it.hasNext()) {
                Object parameterValue = it.next();
                Object value = null;
                // prefer to use parameter value if given, as they override any bean parameter binding
                // we should skip * as its a type placeholder to indicate any type
                if (parameterValue != null && !parameterValue.equals("*")) {
                    // evaluate the parameter value binding
                    value = evaluateParameterValue(exchange, i, parameterValue, Object.class, true);
                }
                // remember the value to use
                if (value != Void.TYPE) {
                    answer.add(value);
                }
                i++;
            }
            return answer.toArray(new Object[0]);
        }

        /**
         * Evaluate using parameter values where the values can be provided in the method name syntax.
         * <p>
         * This method returns accordingly:
         * <ul>
         * <li><code>null</code> - if not a parameter value</li>
         * <li><code>Void.TYPE</code> - if an explicit null, forcing Camel to pass in <code>null</code> for that given
         * parameter</li>
         * <li>a non <code>null</code> value - if the parameter was a parameter value, and to be used</li>
         * </ul>
         */
        private Object evaluateParameterValue(
                Exchange exchange, int index, Object parameterValue, Class<?> parameterType,
                boolean varargs) {
            String exp = exchange.getContext().getTypeConverter().convertTo(String.class, exchange, parameterValue);
            if (exp == null) {
                return null;
            }

            exp = clipClassSuffix(exp);

            if (isParameterTypeNotValue(exchange, exp, parameterType, varargs)) {
                return null;
            }

            // an explicit null parameter value
            if ("null".equals(exp)) {
                return Void.TYPE;
            }

            parameterValue = evaluateSimpleExpression(exchange, index, exp);

            // the expression evaluated to null, which is a valid value we need to honor
            if (parameterValue == null) {
                return Void.TYPE;
            }

            // we need to unquote a quoted String parameter value, as the enclosing quotes is there to denote a
            // parameter value, but a value from an expression such as ${body} or ${header.foo} is used as-is
            if (StringHelper.isQuoted(exp.trim()) && parameterValue instanceof String string) {
                parameterValue = StringHelper.removeLeadingAndEndingQuotes(string);
            }

            boolean valid = isValidParameterValue(exchange, exp, parameterValue, parameterType, varargs);
            if (!valid) {
                return null;
            }

            return convertParameterValue(exchange, index, parameterValue, parameterType, varargs);
        }

        private String clipClassSuffix(String exp) {
            int pos1 = exp.indexOf(' ');
            int pos2 = exp.indexOf(".class");
            if (pos1 != -1 && pos2 != -1 && pos1 > pos2) {
                return exp.substring(pos2 + 7);
            }
            return exp;
        }

        private boolean isParameterTypeNotValue(Exchange exchange, String exp, Class<?> parameterType, boolean varargs) {
            boolean valid = BeanHelper.isValidParameterValue(exp);
            if (!valid && !varargs) {
                Boolean isClass = BeanHelper.isAssignableToExpectedType(
                        exchange.getContext().getClassResolver(), exp, parameterType);
                return isClass != null;
            }
            return false;
        }

        private Object evaluateSimpleExpression(Exchange exchange, int index, String exp) {
            Expression expression = null;
            try {
                expression = exchange.getContext().resolveLanguage("simple").createExpression(exp);
                return expression.evaluate(exchange, Object.class);
            } catch (Exception e) {
                throw new ExpressionEvaluationException(
                        expression, "Cannot create/evaluate simple expression: " + exp
                                    + " to be bound to parameter at index: " + index + " on method: " + getMethod(),
                        exchange, e);
            }
        }

        private boolean isValidParameterValue(
                Exchange exchange, String exp, Object parameterValue, Class<?> parameterType, boolean varargs) {
            if (varargs || parameterType.isAssignableFrom(parameterValue.getClass())) {
                return true;
            }
            boolean valid = BeanHelper.isValidParameterValue(exp);
            if (valid) {
                return true;
            }
            if (parameterValue instanceof String) {
                return true;
            }
            String reEvaluated = exchange.getContext().getTypeConverter().tryConvertTo(String.class, parameterValue);
            return BeanHelper.isValidParameterValue(reEvaluated);
        }

        private Object convertParameterValue(
                Exchange exchange, int index, Object parameterValue, Class<?> parameterType, boolean varargs) {
            if (varargs) {
                return parameterValue;
            }
            try {
                Object answer = exchange.getContext().getTypeConverter().mandatoryConvertTo(
                        parameterType, exchange, parameterValue);
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Parameter #{} evaluated as: {} type: {}", index, answer,
                            org.apache.camel.util.ObjectHelper.type(answer));
                }
                return answer;
            } catch (Exception e) {
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Cannot convert from type: {} to type: {} for parameter #{}",
                            org.apache.camel.util.ObjectHelper.type(parameterValue), parameterType, index);
                }
                throw new ParameterBindingException(e, method, index, parameterType, parameterValue);
            }
        }

        /**
         * Evaluate using classic parameter binding using the pre compute expression
         */
        private Object evaluateParameterBinding(
                Exchange exchange, Expression expression, int index, Class<?> parameterType, boolean varargs) {
            Object answer = null;

            // use object first to avoid type conversion so we know if there is a value or not
            Object result = expression.evaluate(exchange, Object.class);
            if (result != null) {
                if (varargs) {
                    answer = result;
                } else {
                    try {
                        if (parameterType.isInstance(result)) {
                            // optimize if the value is already the same type
                            answer = result;
                        } else {
                            // we got a value now try to convert it to the expected type
                            answer = exchange.getContext().getTypeConverter().mandatoryConvertTo(parameterType, result);
                        }
                        if (LOG.isTraceEnabled()) {
                            LOG.trace("Parameter #{} evaluated as: {} type: {}", index, answer,
                                    org.apache.camel.util.ObjectHelper.type(answer));
                        }
                    } catch (NoTypeConversionAvailableException e) {
                        if (LOG.isDebugEnabled()) {
                            LOG.debug("Cannot convert from type: {} to type: {} for parameter #{}",
                                    org.apache.camel.util.ObjectHelper.type(result), parameterType, index);
                        }
                        throw new ParameterBindingException(e, method, index, parameterType, result);
                    }
                }
            } else {
                LOG.trace("Parameter #{} evaluated as null", index);
            }

            return answer;
        }

        @Override
        public String toString() {
            return "ParametersExpression: " + Arrays.asList(expressions);
        }

    }
}
