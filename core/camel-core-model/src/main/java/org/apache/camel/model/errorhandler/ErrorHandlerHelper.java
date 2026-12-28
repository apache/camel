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
package org.apache.camel.model.errorhandler;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.Route;
import org.apache.camel.model.CopyableDefinition;
import org.apache.camel.model.ErrorHandlerDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.RedeliveryPolicyDefinition;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.support.CamelContextHelper;

public final class ErrorHandlerHelper {

    public static final String DEFAULT_ERROR_HANDLER_BUILDER = "CamelDefaultErrorHandlerBuilder";

    private ErrorHandlerHelper() {
    }

    /**
     * Lookup the error handler by the given ref
     *
     * @param  route     the route
     * @param  ref       reference id for the error handler
     * @param  mandatory whether the error handler must exists, if not a {@link org.apache.camel.NoSuchBeanException} is
     *                   thrown
     * @return           the error handler
     */
    public static ErrorHandlerFactory lookupErrorHandlerFactory(Route route, String ref, boolean mandatory) {
        ErrorHandlerFactory source;
        ErrorHandlerFactory answer = null;
        CamelContext camelContext = route.getCamelContext();

        // if the ref is the default then we do not have any explicit error
        // handler configured
        // if that is the case then use error handlers configured on the route,
        // as for instance
        // the transacted error handler could have been configured on the route
        // so we should use that one
        if (!isErrorHandlerFactoryConfigured(ref)) {
            // see if there has been configured a error handler builder on the route
            source = route.getErrorHandlerFactory();
            // check if its also a ref with no error handler configuration like me
            if (source instanceof RefErrorHandlerDefinition other) {
                String otherRef = other.getRef();
                if (!isErrorHandlerFactoryConfigured(otherRef)) {
                    // the other has also no explicit error handler configured
                    // then fallback to the handler
                    // configured on the parent camel context
                    answer = lookupErrorHandlerFactory(camelContext);
                }
                if (answer == null) {
                    // the other has also no explicit error handler configured
                    // then fallback to the default error handler
                    // otherwise we could recursive loop forever (triggered by
                    // createErrorHandler method)
                    answer = ((ModelCamelContext) camelContext).getModelReifierFactory().createDefaultErrorHandler();
                }
                // inherit the error handlers from the other as they are to be
                // shared
                // this is needed by camel-spring when none error handler has
                // been explicit configured
                route.addErrorHandlerFactoryReference(source, answer);
            }
        } else {
            // use specific configured error handler
            if (mandatory) {
                answer = CamelContextHelper.mandatoryLookup(camelContext, ref, ErrorHandlerFactory.class);
            } else {
                answer = CamelContextHelper.lookup(camelContext, ref, ErrorHandlerFactory.class);
            }
        }

        return answer;
    }

    private static ErrorHandlerFactory lookupErrorHandlerFactory(CamelContext camelContext) {
        ErrorHandlerFactory answer = camelContext.getCamelContextExtension().getErrorHandlerFactory();
        if (answer instanceof RefErrorHandlerDefinition other) {
            String otherRef = other.getRef();
            if (isErrorHandlerFactoryConfigured(otherRef)) {
                answer = CamelContextHelper.lookup(camelContext, otherRef, ErrorHandlerFactory.class);
                if (answer == null) {
                    throw new IllegalArgumentException("ErrorHandlerBuilder with id " + otherRef + " not found in registry.");
                }
            }
        }

        return answer;
    }

    /**
     * Returns whether a specific error handler builder has been configured or not.
     * <p>
     * Can be used to test if none has been configured and then install a custom error handler builder replacing the
     * default error handler (that would have been used as fallback otherwise). <br>
     * This is for instance used by the transacted policy to setup a TransactedErrorHandlerBuilder in camel-spring.
     */
    public static boolean isErrorHandlerFactoryConfigured(String ref) {
        return !RefErrorHandlerDefinition.DEFAULT_ERROR_HANDLER_BUILDER.equals(ref);
    }

    /**
     * The error handler a route uses, as configured: its own (set on the route, by its route builder or by a route
     * configuration), else the one of the context.
     */
    public static ErrorHandlerFactory errorHandlerOf(CamelContext camelContext, RouteDefinition route) {
        return route.isErrorHandlerFactorySet()
                ? route.getErrorHandlerFactory() : camelContext.getCamelContextExtension().getErrorHandlerFactory();
    }

    /**
     * The error handler a route has from its route builder (the errorHandler of a RouteBuilder in Java, the top-level
     * errorHandler of a YAML file) or from the context, as a definition the model writers can write. Null when there is
     * none, when the route has an error handler of its own or one of a route configuration (both are written where they
     * are), and for a custom error handler, which cannot be written.
     */
    public static ErrorHandlerDefinition inheritedErrorHandler(CamelContext camelContext, RouteDefinition route) {
        if (route.getErrorHandler() != null || route.getErrorHandlerRef() != null) {
            return null;
        }
        ErrorHandlerFactory factory = route.isErrorHandlerFactorySet() ? route.getErrorHandlerFactory() : null;
        if (factory == null
                || factory instanceof RefErrorHandlerDefinition ref && !isErrorHandlerFactoryConfigured(ref.getRef())) {
            factory = camelContext != null ? camelContext.getCamelContextExtension().getErrorHandlerFactory() : null;
        }
        if (factory == null || isInRouteConfiguration(camelContext, factory)) {
            return null;
        }
        if (factory instanceof CopyableDefinition<?> copyable
                && copyable.copyDefinition() instanceof ErrorHandlerFactory copy) {
            // deadLetterChannel() in Java gives a DeadLetterChannelBuilder, which the model writers do not know
            factory = copy;
        }
        if (!(factory instanceof DefaultErrorHandlerDefinition) && !(factory instanceof NoErrorHandlerDefinition)
                && !(factory instanceof RefErrorHandlerDefinition)) {
            return null;
        }
        ErrorHandlerDefinition answer = new ErrorHandlerDefinition();
        answer.setErrorHandlerType(factory);
        return answer;
    }

    private static boolean isInRouteConfiguration(CamelContext camelContext, ErrorHandlerFactory factory) {
        Model model = camelContext != null
                ? camelContext.getCamelContextExtension().getContextPlugin(Model.class) : null;
        if (model != null) {
            for (RouteConfigurationDefinition config : model.getRouteConfigurationDefinitions()) {
                if (config.getErrorHandler() != null && config.getErrorHandler().getErrorHandlerType() == factory) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The error handler as tools show it with a route (route-structure, the route diagram, the MCP tools): its type
     * (deadLetterChannel, defaultErrorHandler, noErrorHandler, jtaTransactionErrorHandler,
     * springTransactionErrorHandler or ref), the dead letter uri, the bean it refers to, and the redelivery options
     * that are set, as written (a placeholder is kept). None configured is the default error handler. Null for an error
     * handler this does not know (CAMEL-28482).
     */
    public static Map<String, String> describe(ErrorHandlerFactory errorHandler) {
        Map<String, String> answer = new LinkedHashMap<>();
        if (errorHandler == null) {
            // none configured: Camel creates the default error handler
            answer.put("type", "defaultErrorHandler");
        } else if (errorHandler instanceof NoErrorHandlerDefinition) {
            answer.put("type", "noErrorHandler");
        } else if (errorHandler instanceof RefErrorHandlerDefinition ref) {
            if (isErrorHandlerFactoryConfigured(ref.getRef())) {
                answer.put("type", "ref");
                answer.put("ref", ref.getRef());
            } else {
                answer.put("type", "defaultErrorHandler");
            }
        } else if (errorHandler instanceof DefaultErrorHandlerDefinition def) {
            if (def instanceof DeadLetterChannelDefinition dlc) {
                answer.put("type", "deadLetterChannel");
                putIfSet(answer, "deadLetterUri", dlc.getDeadLetterUri());
            } else if (def instanceof JtaTransactionErrorHandlerDefinition) {
                answer.put("type", "jtaTransactionErrorHandler");
            } else if (def instanceof SpringTransactionErrorHandlerDefinition) {
                answer.put("type", "springTransactionErrorHandler");
            } else {
                answer.put("type", "defaultErrorHandler");
            }
            putIfSet(answer, "redeliveryPolicyRef", def.getRedeliveryPolicyRef());
            if (def.hasRedeliveryPolicy()) {
                RedeliveryPolicyDefinition policy = def.getRedeliveryPolicy();
                putIfSet(answer, "maximumRedeliveries", policy.getMaximumRedeliveries());
                putIfSet(answer, "redeliveryDelay", policy.getRedeliveryDelay());
                putIfSet(answer, "useExponentialBackOff", policy.getUseExponentialBackOff());
                putIfSet(answer, "maximumRedeliveryDelay", policy.getMaximumRedeliveryDelay());
            }
        } else {
            return null;
        }
        return answer;
    }

    private static void putIfSet(Map<String, String> map, String key, String value) {
        if (value != null && !value.isBlank()) {
            map.put(key, value);
        }
    }

}
