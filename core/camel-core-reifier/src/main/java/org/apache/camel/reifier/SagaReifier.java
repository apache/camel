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

import java.util.Map;
import java.util.TreeMap;

import org.apache.camel.CamelContextAware;
import org.apache.camel.Endpoint;
import org.apache.camel.Expression;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.ProcessorDefinitionHelper;
import org.apache.camel.model.PropertyExpressionDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.SagaDefinition;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.processor.saga.SagaCompletionMode;
import org.apache.camel.processor.saga.SagaProcessor;
import org.apache.camel.processor.saga.SagaProcessorBuilder;
import org.apache.camel.processor.saga.SagaPropagation;
import org.apache.camel.saga.CamelSagaService;
import org.apache.camel.saga.CamelSagaStep;
import org.apache.camel.support.EndpointHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SagaReifier extends ProcessorReifier<SagaDefinition> {

    private static final Logger LOG = LoggerFactory.getLogger(SagaReifier.class);

    public SagaReifier(Route route, ProcessorDefinition<?> definition) {
        super(route, (SagaDefinition) definition);
    }

    @Override
    public Processor createProcessor() throws Exception {
        if (definition.getOutputs() == null || definition.getOutputs().isEmpty()) {
            throw new IllegalArgumentException(
                    "The saga in route " + route.getRouteId() + " has no steps. Since Camel 4.25 a saga only covers the"
                                               + " steps nested in it, so add the steps inside the saga block:"
                                               + " .saga()...end() in Java, <saga>...</saga> in XML, or the steps of the"
                                               + " saga in YAML. See the 4.25 upgrade guide.");
        }

        // compensation
        String uri = definition.getCompensationEndpointProducerBuilder() != null ? null : definition.getCompensation();
        // route templates should pre parse uri as they have dynamic values as part of their template parameters
        RouteDefinition rd = ProcessorDefinitionHelper.getRoute(definition);
        if (uri != null && rd != null && rd.isTemplate() != null && rd.isTemplate()) {
            uri = EndpointHelper.resolveEndpointUriPropertyPlaceholders(camelContext, uri);
        }
        Endpoint compensationEndpoint = null;
        if (definition.getCompensationEndpointProducerBuilder() != null) {
            // the builder binds its object-valued options, as for to
            compensationEndpoint = definition.getCompensationEndpointProducerBuilder().resolve(camelContext);
        } else if (uri != null) {
            compensationEndpoint = camelContext.getEndpoint(uri);
        }

        // completion
        uri = definition.getCompletionEndpointProducerBuilder() != null ? null : definition.getCompletion();
        // route templates should pre parse uri as they have dynamic values as part of their template parameters
        if (uri != null && rd != null && rd.isTemplate() != null && rd.isTemplate()) {
            uri = EndpointHelper.resolveEndpointUriPropertyPlaceholders(camelContext, uri);
        }
        Endpoint completionEndpoint = null;
        if (definition.getCompletionEndpointProducerBuilder() != null) {
            completionEndpoint = definition.getCompletionEndpointProducerBuilder().resolve(camelContext);
        } else if (uri != null) {
            completionEndpoint = camelContext.getEndpoint(uri);
        }

        Map<String, Expression> optionsMap = new TreeMap<>();
        if (definition.getOptions() != null) {
            for (PropertyExpressionDefinition def : definition.getOptions()) {
                String optionName = def.getKey();
                Expression expr = createExpression(def.getExpression());
                optionsMap.put(optionName, expr);
            }
        }

        String timeout = definition.getTimeout();
        CamelSagaStep step = new CamelSagaStep(
                compensationEndpoint, completionEndpoint, optionsMap,
                parseDuration(timeout));
        step.setRouteId(route.getRouteId());

        SagaPropagation propagation = parse(SagaPropagation.class, definition.getPropagation());
        if (propagation == null) {
            // default propagation mode
            propagation = SagaPropagation.REQUIRED;
        }

        SagaCompletionMode completionMode = parse(SagaCompletionMode.class, definition.getCompletionMode());
        if (completionMode == null) {
            // default completion mode
            completionMode = SagaCompletionMode.defaultCompletionMode();
        }

        if (completionMode == SagaCompletionMode.MANUAL && timeout == null) {
            LOG.warn("Saga in route '{}' uses MANUAL completion without a timeout."
                     + " The saga will remain open indefinitely if never completed or compensated manually.",
                    route.getRouteId());
        }

        if (completionMode == SagaCompletionMode.AUTO
                && (propagation == SagaPropagation.REQUIRED || propagation == SagaPropagation.REQUIRES_NEW)
                && hasSiblingSteps()) {
            LOG.info("Saga in route '{}' has steps before or after the saga block. Since Camel 4.25 a saga only covers"
                     + " the steps nested in it, so these steps are not part of the saga and are not compensated."
                     + " Move them inside the saga block if they must be. See the 4.25 upgrade guide.",
                    route.getRouteId());
        }

        Processor childProcessor = this.createChildProcessor(true);
        CamelSagaService camelSagaService = resolveSagaService();
        CamelContextAware.trySetCamelContext(camelSagaService, getCamelContext());

        camelSagaService.registerStep(step);

        SagaProcessor answer = new SagaProcessorBuilder().childProcessor(childProcessor)
                .sagaService(camelSagaService).step(step)
                .propagation(propagation).completionMode(completionMode).build();
        answer.setDisabled(isDisabled(camelContext, definition));
        return answer;
    }

    /**
     * Whether the saga is a step of the route (also inside the transacted that wraps the route) next to other regular
     * steps. Before Camel 4.25 these steps were part of the saga.
     */
    private boolean hasSiblingSteps() {
        ProcessorDefinition<?> parent = definition.getParent();
        boolean routeLevel = parent instanceof RouteDefinition
                || (parent instanceof TransactedDefinition && parent.getParent() instanceof RouteDefinition);
        if (!routeLevel) {
            return false;
        }
        for (ProcessorDefinition<?> output : parent.getOutputs()) {
            if (output != definition && !output.isAbstract()) {
                return true;
            }
        }
        return false;
    }

    protected CamelSagaService resolveSagaService() {
        CamelSagaService sagaService = definition.getSagaServiceBean();
        if (sagaService != null) {
            return sagaService;
        }

        String ref = parseString(definition.getSagaService());
        if (ref != null) {
            return mandatoryLookup(ref, CamelSagaService.class);
        }

        sagaService = camelContext.hasService(CamelSagaService.class);
        if (sagaService != null) {
            return sagaService;
        }

        return mandatoryFindSingleByType(CamelSagaService.class);
    }

}
