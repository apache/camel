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

import org.apache.camel.CamelContext;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.NamedNode;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.InterceptDefinition;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.ProcessorDefinitionHelper;
import org.apache.camel.processor.FilterProcessor;
import org.apache.camel.processor.Pipeline;
import org.apache.camel.spi.InterceptStrategy;

public class InterceptReifier extends ProcessorReifier<InterceptDefinition> {

    public InterceptReifier(Route route, ProcessorDefinition<?> definition) {
        super(route, (InterceptDefinition) definition);
    }

    @Override
    public Processor createProcessor() throws Exception {
        // create the output processor
        Processor child = this.createChildProcessor(true);

        Predicate when = null;
        if (definition.getOnWhen() != null) {
            definition.getOnWhen().preCreateProcessor();
            when = createPredicate(definition.getOnWhen().getExpression());
        }
        if (when != null) {
            child = new FilterProcessor(getCamelContext(), when, child);
        }
        final Processor output = child;

        // add the output as an intercept strategy to the route, so it is invoked on each processing step of the main
        // route path (the steps of onException, onCompletion, intercept, interceptFrom and interceptSendToEndpoint are
        // not intercepted, see ProcessorReifier)
        route.getInterceptStrategies().add(new InterceptDefinitionStrategy(route, output));

        // the intercept is not a processor in the route (the definition is abstract, and is kept in the route, so the
        // intercept is created again when the route is created again, such as when CamelContext is restarted)
        // and return no processor to invoke next from me
        return null;
    }

    /**
     * The intercept strategy of an intercept definition, which runs the output of the intercept before each processing
     * step of the main route path.
     */
    static final class InterceptDefinitionStrategy implements InterceptStrategy {

        private final Route route;
        private final Processor output;

        InterceptDefinitionStrategy(Route route, Processor output) {
            this.route = route;
            this.output = output;
        }

        @Override
        public Processor wrapProcessorInInterceptors(
                CamelContext context, NamedNode definition, Processor target, Processor nextTarget)
                throws Exception {

            Processor p = exchange -> {
                exchange.setProperty(ExchangePropertyKey.INTERCEPTED_ROUTE_ID,
                        ProcessorDefinitionHelper.getRouteId(definition.getParent()));
                exchange.setProperty(ExchangePropertyKey.INTERCEPTED_NODE_ID, definition.getId());
                exchange.setProperty(ExchangePropertyKey.INTERCEPTED_ROUTE_ENDPOINT_URI,
                        route.getEndpoint().getEndpointUri());
            };

            // wrap in a pipeline so we continue routing to the next
            if (target != null) {
                return Pipeline.newInstance(context, p, output, target);
            } else {
                return Pipeline.newInstance(context, p, output);
            }
        }

        @Override
        public String toString() {
            return "intercept[" + output + "]";
        }
    }
}
