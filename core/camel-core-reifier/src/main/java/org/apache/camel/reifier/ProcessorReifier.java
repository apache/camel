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

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BiFunction;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Channel;
import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.StartupStep;
import org.apache.camel.model.A2ASubTaskDefinition;
import org.apache.camel.model.AggregateDefinition;
import org.apache.camel.model.AggregationStrategyAwareDefinition;
import org.apache.camel.model.BeanDefinition;
import org.apache.camel.model.CacheDefinition;
import org.apache.camel.model.CatchDefinition;
import org.apache.camel.model.ChoiceDefinition;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.model.CircuitBreakerDefinition;
import org.apache.camel.model.ClaimCheckDefinition;
import org.apache.camel.model.ConvertBodyDefinition;
import org.apache.camel.model.ConvertHeaderDefinition;
import org.apache.camel.model.ConvertVariableDefinition;
import org.apache.camel.model.DelayDefinition;
import org.apache.camel.model.DisabledAwareDefinition;
import org.apache.camel.model.DynamicRouterDefinition;
import org.apache.camel.model.EnrichDefinition;
import org.apache.camel.model.ExecutorServiceAwareDefinition;
import org.apache.camel.model.FilterDefinition;
import org.apache.camel.model.FinallyDefinition;
import org.apache.camel.model.IdempotentConsumerDefinition;
import org.apache.camel.model.InterceptDefinition;
import org.apache.camel.model.InterceptFromDefinition;
import org.apache.camel.model.InterceptSendToEndpointDefinition;
import org.apache.camel.model.KameletDefinition;
import org.apache.camel.model.LoadBalanceDefinition;
import org.apache.camel.model.LogDefinition;
import org.apache.camel.model.LoopDefinition;
import org.apache.camel.model.MarshalDefinition;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.MulticastDefinition;
import org.apache.camel.model.OnCompletionDefinition;
import org.apache.camel.model.OnExceptionDefinition;
import org.apache.camel.model.OptionalIdentifiedDefinition;
import org.apache.camel.model.PausableDefinition;
import org.apache.camel.model.PipelineDefinition;
import org.apache.camel.model.PolicyDefinition;
import org.apache.camel.model.PollDefinition;
import org.apache.camel.model.PollEnrichDefinition;
import org.apache.camel.model.ProcessDefinition;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.ProcessorDefinitionHelper;
import org.apache.camel.model.RecipientListDefinition;
import org.apache.camel.model.RemoveHeaderDefinition;
import org.apache.camel.model.RemoveHeadersDefinition;
import org.apache.camel.model.RemovePropertiesDefinition;
import org.apache.camel.model.RemovePropertyDefinition;
import org.apache.camel.model.RemoveVariableDefinition;
import org.apache.camel.model.ResequenceDefinition;
import org.apache.camel.model.ResumableDefinition;
import org.apache.camel.model.RollbackDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.RouteDefinitionHelper;
import org.apache.camel.model.RoutingSlipDefinition;
import org.apache.camel.model.SagaDefinition;
import org.apache.camel.model.SamplingDefinition;
import org.apache.camel.model.ScriptDefinition;
import org.apache.camel.model.SetBodyDefinition;
import org.apache.camel.model.SetExchangePatternDefinition;
import org.apache.camel.model.SetHeaderDefinition;
import org.apache.camel.model.SetHeadersDefinition;
import org.apache.camel.model.SetPropertyDefinition;
import org.apache.camel.model.SetVariableDefinition;
import org.apache.camel.model.SetVariablesDefinition;
import org.apache.camel.model.SortDefinition;
import org.apache.camel.model.SplitDefinition;
import org.apache.camel.model.StepDefinition;
import org.apache.camel.model.StopDefinition;
import org.apache.camel.model.SwitchDefinition;
import org.apache.camel.model.ThreadsDefinition;
import org.apache.camel.model.ThrottleDefinition;
import org.apache.camel.model.ThrowExceptionDefinition;
import org.apache.camel.model.ToDefinition;
import org.apache.camel.model.ToDynamicDefinition;
import org.apache.camel.model.TokenizerDefinition;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.model.TransformDataTypeDefinition;
import org.apache.camel.model.TransformDefinition;
import org.apache.camel.model.TryDefinition;
import org.apache.camel.model.UnmarshalDefinition;
import org.apache.camel.model.ValidateDefinition;
import org.apache.camel.model.WireTapDefinition;
import org.apache.camel.processor.InterceptEndpointProcessor;
import org.apache.camel.processor.Pipeline;
import org.apache.camel.processor.aggregate.AggregationStrategyBeanAdapter;
import org.apache.camel.processor.aggregate.AggregationStrategyBiFunctionAdapter;
import org.apache.camel.reifier.tokenizer.TokenizerReifier;
import org.apache.camel.spi.ErrorHandlerAware;
import org.apache.camel.spi.ExecutorServiceManager;
import org.apache.camel.spi.IdAware;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.NodeIdFactory;
import org.apache.camel.spi.ProcessorFactory;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.RouteIdAware;
import org.apache.camel.spi.StepIdAware;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class ProcessorReifier<T extends ProcessorDefinition<?>> extends AbstractReifier {

    /**
     * Global option on {@link CamelContext#getGlobalOptions()} that tooling can use to disable all route processors,
     * which allows to startup Camel without wiring up and initializing all route EIPs that may use custom processors,
     * beans, and other services that may not be available, or is unwanted to be in use; for example to have fast
     * startup, and being able to introspect CamelContext and the route models.
     */
    public static final String DISABLE_ALL_PROCESSORS = "DisableAllProcessors";

    /**
     * Global option on {@link CamelContext#getGlobalOptions()} that tooling can use to disable route processors (bean
     * and custom process), which allows to startup Camel without wiring up and initializing using custom
     * bean/processors, that may not be available, or is unwanted to be in use; for example to have fast startup, and
     * being able to introspect CamelContext and the route models.
     */
    public static final String DISABLE_BEAN_OR_PROCESS_PROCESSORS = "DisableBeanOrProcessProcessors";

    private static final Logger LOG = LoggerFactory.getLogger(ProcessorReifier.class);

    // for custom reifiers
    private static final Map<Class<?>, BiFunction<Route, ProcessorDefinition<?>, ProcessorReifier<? extends ProcessorDefinition<?>>>> PROCESSORS
            = new HashMap<>(
                    0);

    protected final T definition;

    protected ProcessorReifier(Route route, T definition) {
        super(route);
        this.definition = definition;
    }

    protected ProcessorReifier(CamelContext camelContext, T definition) {
        super(camelContext);
        this.definition = definition;
    }

    public static void registerReifier(
            Class<?> processorClass,
            BiFunction<Route, ProcessorDefinition<?>, ProcessorReifier<? extends ProcessorDefinition<?>>> creator) {
        PROCESSORS.put(processorClass, creator);
    }

    public static void clearReifiers() {
        PROCESSORS.clear();
    }

    public static ProcessorReifier<? extends ProcessorDefinition<?>> reifier(
            Route route,
            ProcessorDefinition<?> definition) {
        ProcessorReifier<? extends ProcessorDefinition<?>> answer = null;

        if (!PROCESSORS.isEmpty()) {
            // custom take precedence
            BiFunction<Route, ProcessorDefinition<?>, ProcessorReifier<? extends ProcessorDefinition<?>>> reifier = PROCESSORS
                    .get(definition.getClass());
            if (reifier != null) {
                answer = reifier.apply(route, definition);
            }
        }
        if (answer == null) {
            answer = coreReifier(route, definition);
        }
        if (answer == null) {
            throw new IllegalStateException("Unsupported definition: " + definition);
        }
        return answer;
    }

    public static ProcessorReifier<? extends ProcessorDefinition<?>> coreReifier(
            Route route, ProcessorDefinition<?> definition) {

        if (definition instanceof A2ASubTaskDefinition) {
            return new A2ASubTaskReifier(route, definition);
        } else if (definition instanceof AggregateDefinition) {
            return new AggregateReifier(route, definition);
        } else if (definition instanceof BeanDefinition) {
            return new BeanReifier(route, definition);
        } else if (definition instanceof CacheDefinition) {
            return new CacheReifier(route, definition);
        } else if (definition instanceof CatchDefinition) {
            return new CatchReifier(route, definition);
        } else if (definition instanceof ChunkDefinition) {
            return new ChunkReifier(route, definition);
        } else if (definition instanceof SwitchDefinition) {
            return new SwitchReifier(route, definition);
        } else if (definition instanceof ChoiceDefinition) {
            return new ChoiceReifier(route, definition);
        } else if (definition instanceof CircuitBreakerDefinition) {
            return new CircuitBreakerReifier(route, definition);
        } else if (definition instanceof ClaimCheckDefinition) {
            return new ClaimCheckReifier(route, definition);
        } else if (definition instanceof ConvertBodyDefinition) {
            return new ConvertBodyReifier(route, definition);
        } else if (definition instanceof ConvertHeaderDefinition) {
            return new ConvertHeaderReifier(route, definition);
        } else if (definition instanceof ConvertVariableDefinition) {
            return new ConvertVariableReifier(route, definition);
        } else if (definition instanceof DelayDefinition) {
            return new DelayReifier(route, definition);
        } else if (definition instanceof DynamicRouterDefinition) {
            return new DynamicRouterReifier(route, definition);
        } else if (definition instanceof EnrichDefinition) {
            return new EnrichReifier(route, definition);
        } else if (definition instanceof FilterDefinition) {
            return new FilterReifier(route, definition);
        } else if (definition instanceof FinallyDefinition) {
            return new FinallyReifier(route, definition);
        } else if (definition instanceof IdempotentConsumerDefinition) {
            return new IdempotentConsumerReifier(route, definition);
        } else if (definition instanceof InterceptFromDefinition) {
            return new InterceptFromReifier(route, definition);
        } else if (definition instanceof InterceptDefinition) {
            return new InterceptReifier(route, definition);
        } else if (definition instanceof InterceptSendToEndpointDefinition) {
            return new InterceptSendToEndpointReifier(route, definition);
        } else if (definition instanceof KameletDefinition) {
            return new KameletReifier(route, definition);
        } else if (definition instanceof LoadBalanceDefinition) {
            return new LoadBalanceReifier(route, definition);
        } else if (definition instanceof LogDefinition) {
            return new LogReifier(route, definition);
        } else if (definition instanceof LoopDefinition) {
            return new LoopReifier(route, definition);
        } else if (definition instanceof MarshalDefinition) {
            return new MarshalReifier(route, definition);
        } else if (definition instanceof MulticastDefinition) {
            return new MulticastReifier(route, definition);
        } else if (definition instanceof OnCompletionDefinition) {
            return new OnCompletionReifier(route, definition);
        } else if (definition instanceof OnExceptionDefinition) {
            return new OnExceptionReifier(route, definition);
        } else if (definition instanceof PipelineDefinition) {
            return new PipelineReifier(route, definition);
        } else if (definition instanceof PolicyDefinition) {
            return new PolicyReifier(route, definition);
        } else if (definition instanceof PollDefinition) {
            return new PollReifier(route, definition);
        } else if (definition instanceof PollEnrichDefinition) {
            return new PollEnrichReifier(route, definition);
        } else if (definition instanceof ProcessDefinition) {
            return new ProcessReifier(route, definition);
        } else if (definition instanceof RecipientListDefinition) {
            return new RecipientListReifier(route, definition);
        } else if (definition instanceof RemoveHeaderDefinition) {
            return new RemoveHeaderReifier(route, definition);
        } else if (definition instanceof RemoveHeadersDefinition) {
            return new RemoveHeadersReifier(route, definition);
        } else if (definition instanceof RemovePropertyDefinition) {
            return new RemovePropertyReifier(route, definition);
        } else if (definition instanceof RemovePropertiesDefinition) {
            return new RemovePropertiesReifier(route, definition);
        } else if (definition instanceof RemoveVariableDefinition) {
            return new RemoveVariableReifier(route, definition);
        } else if (definition instanceof ResequenceDefinition) {
            return new ResequenceReifier(route, definition);
        } else if (definition instanceof RollbackDefinition) {
            return new RollbackReifier(route, definition);
        } else if (definition instanceof RoutingSlipDefinition) {
            return new RoutingSlipReifier(route, definition);
        } else if (definition instanceof SagaDefinition) {
            return new SagaReifier(route, definition);
        } else if (definition instanceof SamplingDefinition) {
            return new SamplingReifier(route, definition);
        } else if (definition instanceof ScriptDefinition) {
            return new ScriptReifier(route, definition);

        } else if (definition instanceof SetBodyDefinition) {
            return new SetBodyReifier(route, definition);
        } else if (definition instanceof SetExchangePatternDefinition) {
            return new SetExchangePatternReifier(route, definition);
        } else if (definition instanceof SetHeaderDefinition) {
            return new SetHeaderReifier(route, definition);
        } else if (definition instanceof SetHeadersDefinition) {
            return new SetHeadersReifier(route, definition);
        } else if (definition instanceof SetPropertyDefinition) {
            return new SetPropertyReifier(route, definition);
        } else if (definition instanceof SetVariableDefinition) {
            return new SetVariableReifier(route, definition);
        } else if (definition instanceof SetVariablesDefinition) {
            return new SetVariablesReifier(route, definition);
        } else if (definition instanceof SortDefinition) {
            return new SortReifier<>(route, definition);
        } else if (definition instanceof SplitDefinition) {
            return new SplitReifier(route, definition);
        } else if (definition instanceof StepDefinition) {
            return new StepReifier(route, definition);
        } else if (definition instanceof StopDefinition) {
            return new StopReifier(route, definition);
        } else if (definition instanceof ThreadsDefinition) {
            return new ThreadsReifier(route, definition);
        } else if (definition instanceof ThrottleDefinition) {
            return new ThrottleReifier(route, definition);
        } else if (definition instanceof ThrowExceptionDefinition) {
            return new ThrowExceptionReifier(route, definition);
        } else if (definition instanceof ToDefinition) {
            return new SendReifier(route, definition);
        } else if (definition instanceof WireTapDefinition) {
            return new WireTapReifier(route, definition);
        } else if (definition instanceof ToDynamicDefinition) {
            return new ToDynamicReifier<>(route, definition);
        } else if (definition instanceof TransactedDefinition) {
            return new TransactedReifier(route, definition);
        } else if (definition instanceof TransformDefinition) {
            return new TransformReifier(route, definition);
        } else if (definition instanceof TransformDataTypeDefinition) {
            return new TransformDataTypeReifier(route, definition);
        } else if (definition instanceof TryDefinition) {
            return new TryReifier(route, definition);
        } else if (definition instanceof UnmarshalDefinition) {
            return new UnmarshalReifier(route, definition);
        } else if (definition instanceof ValidateDefinition) {
            return new ValidateReifier(route, definition);
        } else if (definition instanceof ResumableDefinition) {
            return new ResumableReifier(route, definition);
        } else if (definition instanceof PausableDefinition) {
            return new PausableReifier(route, definition);
        } else if (definition instanceof TokenizerDefinition td) {
            return new TokenizerReifier<>(route, td);
        }
        return null;
    }

    /**
     * Determines whether a new thread pool will be created or not.
     * <p>
     * This is used to know if a new thread pool will be created, and therefore is not shared by others, and therefore
     * exclusive to the definition.
     *
     * @param  definition the node definition which may leverage executor service.
     * @param  useDefault whether to fallback and use a default thread pool, if none is explicitly configured
     * @return            <code>true</code> if a new thread pool will be created, <code>false</code> if not
     * @see               #getConfiguredExecutorService(String, ExecutorServiceAwareDefinition, boolean)
     */
    public boolean willCreateNewThreadPool(ExecutorServiceAwareDefinition<?> definition, boolean useDefault) {
        ExecutorServiceManager manager = camelContext.getExecutorServiceManager();
        ObjectHelper.notNull(manager, "ExecutorServiceManager", camelContext);

        if (definition.getExecutorServiceBean() != null) {
            // no there is a custom thread pool configured
            return false;
        } else if (definition.getExecutorServiceRef() != null) {
            ExecutorService answer = lookupByNameAndType(definition.getExecutorServiceRef(), ExecutorService.class);
            // if no existing thread pool, then we will have to create a new
            // thread pool
            return answer == null;
        } else if (useDefault) {
            return true;
        }

        return false;
    }

    /**
     * Will look up and get the configured {@link ExecutorService} from the given definition.
     * <p>
     * This method will look up for configured thread pool in the following order
     * <ul>
     * <li>from the definition, if an executor service is explicitly configured.</li>
     * <li>from the {@link org.apache.camel.spi.Registry} if found</li>
     * <li>from the known list of {@link org.apache.camel.spi.ThreadPoolProfile ThreadPoolProfile(s)}.</li>
     * <li>if none found, then <code>null</code> is returned.</li>
     * </ul>
     * The various {@link ExecutorServiceAwareDefinition} should use this helper method to ensure they support
     * configured executor services in the same coherent way.
     *
     * @param  name                     name which is appended to the thread name, when the {@link ExecutorService} is
     *                                  created based on a {@link org.apache.camel.spi.ThreadPoolProfile}.
     * @param  definition               the node definition which may leverage executor service.
     * @param  useDefault               whether to fallback and use a default thread pool, if none is explicitly
     *                                  configured
     * @return                          the configured executor service, or <code>null</code> if none was configured.
     * @throws IllegalArgumentException is thrown if lookup of executor service in {@link org.apache.camel.spi.Registry}
     *                                  was not found
     */
    public ExecutorService getConfiguredExecutorService(
            String name, ExecutorServiceAwareDefinition<?> definition, boolean useDefault)
            throws IllegalArgumentException {
        ExecutorServiceManager manager = camelContext.getExecutorServiceManager();
        ObjectHelper.notNull(manager, "ExecutorServiceManager", camelContext);

        // prefer to use explicit configured executor on the definition
        String ref = parseString(definition.getExecutorServiceRef());
        if (definition.getExecutorServiceBean() != null) {
            return definition.getExecutorServiceBean();
        } else if (ref != null) {
            // lookup in registry first and use existing thread pool if exists
            ExecutorService answer = lookupExecutorServiceRef(name, definition, ref);
            if (answer == null) {
                throw new IllegalArgumentException(
                        "ExecutorServiceRef " + definition.getExecutorServiceRef()
                                                   + " not found in registry (as an ExecutorService instance) or as a thread pool profile.");
            }
            return answer;
        } else if (useDefault) {
            return manager.newDefaultThreadPool(definition, name);
        }

        return null;
    }

    /**
     * Will look up and get the configured {@link java.util.concurrent.ScheduledExecutorService} from the given
     * definition.
     * <p>
     * This method will look up for configured thread pool in the following order
     * <ul>
     * <li>from the definition, if an executor service is explicitly configured.</li>
     * <li>from the {@link org.apache.camel.spi.Registry} if found</li>
     * <li>from the known list of {@link org.apache.camel.spi.ThreadPoolProfile ThreadPoolProfile(s)}.</li>
     * <li>if none found, then <code>null</code> is returned.</li>
     * </ul>
     * The various {@link ExecutorServiceAwareDefinition} should use this helper method to ensure they support
     * configured executor services in the same coherent way.
     *
     * @param  name                     name which is appended to the thread name, when the {@link ExecutorService} is
     *                                  created based on a {@link org.apache.camel.spi.ThreadPoolProfile}.
     * @param  definition               the node definition which may leverage executor service.
     * @param  useDefault               whether to fallback and use a default thread pool, if none is explicitly
     *                                  configured
     * @return                          the configured executor service, or <code>null</code> if none was configured.
     * @throws IllegalArgumentException is thrown if the found instance is not a ScheduledExecutorService type, or
     *                                  lookup of executor service in {@link org.apache.camel.spi.Registry} was not
     *                                  found
     */
    public ScheduledExecutorService getConfiguredScheduledExecutorService(
            String name, ExecutorServiceAwareDefinition<?> definition,
            boolean useDefault)
            throws IllegalArgumentException {
        ExecutorServiceManager manager = camelContext.getExecutorServiceManager();
        ObjectHelper.notNull(manager, "ExecutorServiceManager", camelContext);

        // prefer to use explicit configured executor on the definition
        if (definition.getExecutorServiceBean() != null) {
            ExecutorService executorService = definition.getExecutorServiceBean();
            if (executorService instanceof ScheduledExecutorService scheduledExecutorService) {
                return scheduledExecutorService;
            }
            throw new IllegalArgumentException(
                    "ExecutorServiceRef " + definition.getExecutorServiceRef()
                                               + " is not an ScheduledExecutorService instance");
        } else if (definition.getExecutorServiceRef() != null) {
            ScheduledExecutorService answer = lookupScheduledExecutorServiceRef(name, definition,
                    parseString(definition.getExecutorServiceRef()));
            if (answer == null) {
                throw new IllegalArgumentException(
                        "ExecutorServiceRef " + definition.getExecutorServiceRef()
                                                   + " not found in registry (as an ScheduledExecutorService instance) or as a thread pool profile.");
            }
            return answer;
        } else if (useDefault) {
            return manager.newDefaultScheduledThreadPool(definition, name);
        }

        return null;
    }

    /**
     * Will lookup in {@link org.apache.camel.spi.Registry} for a {@link ScheduledExecutorService} registered with the
     * given <code>executorServiceRef</code> name.
     * <p>
     * This method will lookup for configured thread pool in the following order
     * <ul>
     * <li>from the {@link org.apache.camel.spi.Registry} if found</li>
     * <li>from the known list of {@link org.apache.camel.spi.ThreadPoolProfile ThreadPoolProfile(s)}.</li>
     * <li>if none found, then <code>null</code> is returned.</li>
     * </ul>
     *
     * @param  name               name which is appended to the thread name, when the {@link ExecutorService} is created
     *                            based on a {@link org.apache.camel.spi.ThreadPoolProfile}.
     * @param  source             the source to use the thread pool
     * @param  executorServiceRef reference name of the thread pool
     * @return                    the executor service, or <code>null</code> if none was found.
     */
    public ScheduledExecutorService lookupScheduledExecutorServiceRef(
            String name, Object source,
            String executorServiceRef) {
        ExecutorServiceManager manager = camelContext.getExecutorServiceManager();
        ObjectHelper.notNull(manager, "ExecutorServiceManager", camelContext);
        ObjectHelper.notNull(executorServiceRef, "executorServiceRef");

        // lookup in registry first and use existing thread pool if exists
        ScheduledExecutorService answer = lookupByNameAndType(executorServiceRef, ScheduledExecutorService.class);
        if (answer == null) {
            // then create a thread pool assuming the ref is a thread pool
            // profile id
            answer = manager.newScheduledThreadPool(source, name, executorServiceRef);
        }
        return answer;
    }

    /**
     * Will lookup in {@link org.apache.camel.spi.Registry} for a {@link ExecutorService} registered with the given
     * <code>executorServiceRef</code> name.
     * <p>
     * This method will lookup for configured thread pool in the following order
     * <ul>
     * <li>from the {@link org.apache.camel.spi.Registry} if found</li>
     * <li>from the known list of {@link org.apache.camel.spi.ThreadPoolProfile ThreadPoolProfile(s)}.</li>
     * <li>if none found, then <code>null</code> is returned.</li>
     * </ul>
     *
     * @param  name               name which is appended to the thread name, when the {@link ExecutorService} is created
     *                            based on a {@link org.apache.camel.spi.ThreadPoolProfile}.
     * @param  source             the source to use the thread pool
     * @param  executorServiceRef reference name of the thread pool
     * @return                    the executor service, or <code>null</code> if none was found.
     */
    public ExecutorService lookupExecutorServiceRef(String name, Object source, String executorServiceRef) {
        ExecutorServiceManager manager = camelContext.getExecutorServiceManager();
        ObjectHelper.notNull(manager, "ExecutorServiceManager", camelContext);
        ObjectHelper.notNull(executorServiceRef, "executorServiceRef");

        // lookup in registry first and use existing thread pool if exists
        ExecutorService answer = lookupByNameAndType(executorServiceRef, ExecutorService.class);
        if (answer == null) {
            // then create a thread pool assuming the ref is a thread pool
            // profile id
            answer = manager.newThreadPool(source, name, executorServiceRef);
        }
        return answer;
    }

    /**
     * Are there any outputs in the given list.
     * <p>
     * Is used to check if the route output has any real outputs (non abstracts)
     *
     * @param  outputs         the outputs
     * @param  excludeAbstract whether or not to exclude abstract outputs (e.g. skip onException etc.)
     * @return                 <code>true</code> if has outputs, otherwise <code>false</code> is returned
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    public boolean hasOutputs(List<ProcessorDefinition<?>> outputs, boolean excludeAbstract) {
        if (outputs == null || outputs.isEmpty()) {
            return false;
        }
        if (!excludeAbstract) {
            return true;
        }
        for (ProcessorDefinition output : outputs) {
            if (output.isWrappingEntireOutput()) {
                // special for those as they wrap entire output, so we should
                // just check its output
                return hasOutputs(output.getOutputs(), excludeAbstract);
            }
            if (!output.isAbstract()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Override this in definition class and implement logic to create the processor based on the definition model.
     */
    public abstract Processor createProcessor() throws Exception;

    /**
     * Prefer to use {#link #createChildProcessor}.
     */
    protected Processor createOutputsProcessor() throws Exception {
        Collection<ProcessorDefinition<?>> outputs = definition.getOutputs();
        return createOutputsProcessor(outputs);
    }

    /**
     * Creates the child processor (outputs) from the current definition
     *
     * @param  mandatory whether or not children are mandatory (ie the definition should have outputs)
     * @return           the created children, or <code>null</code> if definition had no output
     * @throws Exception is thrown if error creating the child or if it was mandatory and there was no output defined on
     *                   definition
     */
    protected Processor createChildProcessor(boolean mandatory) throws Exception {
        Processor children = null;
        // at first use custom factory
        final ProcessorFactory processorFactory = PluginHelper.getProcessorFactory(camelContext);
        if (processorFactory != null) {
            children = processorFactory.createChildProcessor(route,
                    definition, mandatory);
        }
        // fallback to default implementation if factory did not create the
        // child
        if (children == null) {
            children = createOutputsProcessor();
        }

        if (children == null && mandatory) {
            String name = definition.getShortName();
            throw new IllegalArgumentException(
                    name + " has no steps: add at least one step inside the block (in Java DSL before .end()): " + definition);
        }
        return children;
    }

    public void addRoutes() throws Exception {
        Channel processor = makeProcessor();
        if (processor == null) {
            // no processor to add
            return;
        }

        // are we routing to an endpoint interceptor, if so we should not
        // add it as an event driven
        // processor as we use the producer to trigger the interceptor
        boolean endpointInterceptor = processor.getNextProcessor() instanceof InterceptEndpointProcessor;

        // only add regular processors as event driven
        if (endpointInterceptor) {
            LOG.debug("Endpoint interceptor should not be added as an event driven consumer route: {}", processor);
        } else {
            LOG.trace("Adding event driven processor: {}", processor);
            route.getEventDrivenProcessors().add(processor);
        }
    }

    /**
     * Wraps the child processor in whatever necessary interceptors and error handlers
     */
    public Channel wrapProcessor(Processor processor) throws Exception {
        // don't double wrap
        if (processor instanceof Channel channel) {
            return channel;
        }
        return wrapChannel(processor, null);
    }

    protected Channel wrapChannel(Processor processor, ProcessorDefinition<?> child) throws Exception {
        return wrapChannel(processor, child, parseBoolean(definition.getInheritErrorHandler()));
    }

    protected Channel wrapChannel(Processor processor, ProcessorDefinition<?> child, Boolean inheritErrorHandler)
            throws Exception {
        // put a channel in between this and each output to control the route flow logic
        Channel channel = PluginHelper.getInternalProcessorFactory(camelContext)
                .createChannel(camelContext);

        // add interceptor strategies to the channel must be in this order:
        // camel context, route context, local
        List<InterceptStrategy> interceptors = new ArrayList<>();
        interceptors.addAll(camelContext.getCamelContextExtension().getInterceptStrategies());
        if (isMainRoutePath(definition) && (child == null || isMainRoutePath(child))) {
            interceptors.addAll(route.getInterceptStrategies());
        } else {
            // an intercept is for the steps of the main route path only
            for (InterceptStrategy strategy : route.getInterceptStrategies()) {
                if (!(strategy instanceof InterceptReifier.InterceptDefinitionStrategy)) {
                    interceptors.add(strategy);
                }
            }
        }
        interceptors.addAll(definition.getInterceptStrategies());

        // force the creation of an id
        RouteDefinitionHelper.forceAssignIds(camelContext, definition);

        // fix parent/child relationship. This will be the case of the routes
        // has been
        // defined using XML DSL or end user may have manually assembled a route
        // from the model.
        // Background note: parent/child relationship is assembled on-the-fly
        // when using Java DSL (fluent builders)
        // where as when using XML DSL (JAXB) then it fixed after, but if people
        // are using custom interceptors
        // then we need to fix the parent/child relationship beforehand, and
        // thus we can do it here
        // ideally we need the design time route -> runtime route to be a
        // 2-phase pass (scheduled work for Camel 3.0)
        if (child != null && definition != child) {
            child.setParent(definition);
        }

        // set the child before init the channel
        RouteDefinition route = ProcessorDefinitionHelper.getRoute(definition);
        boolean first = false;
        if (route != null) {
            first = firstRouteStep(route) == definition;
        }
        // special for aggregate which output are regarded as a new first
        NamedNode targetOutputDef = child != null ? child : definition;
        if (!first && targetOutputDef.getParent() instanceof AggregateDefinition agg) {
            first = agg.getOutputs().get(0) == targetOutputDef;
        }
        // initialize the channel
        channel.initChannel(this.route, definition, child, interceptors, processor, route, first);

        // set the error handler, must be done after init as we can set the
        // error handler as first in the chain
        boolean wrap = ProcessorDefinitionHelper.shouldWrapInErrorHandler(camelContext, definition, child,
                inheritErrorHandler);
        if (wrap) {
            wrapChannelInErrorHandler(channel, inheritErrorHandler);
        }

        // do post init at the end
        channel.postInitChannel();
        LOG.trace("{} wrapped in Channel: {}", definition, channel);

        return channel;
    }

    /**
     * Whether the node is on the main route path, which is not the case for the steps of onException, onCompletion,
     * intercept, interceptFrom and interceptSendToEndpoint (and these nodes themselves).
     */
    private static boolean isMainRoutePath(NamedNode node) {
        while (node != null) {
            if (isOffMainRoutePath(node)) {
                return false;
            }
            node = node.getParent();
        }
        return true;
    }

    /**
     * The first step of the route the route author wrote, which is not one of the onException, onCompletion, intercept,
     * interceptFrom and interceptSendToEndpoint that are added to the outputs of the route when it is prepared.
     */
    private static ProcessorDefinition<?> firstRouteStep(RouteDefinition route) {
        for (ProcessorDefinition<?> output : route.getOutputs()) {
            if (!isOffMainRoutePath(output)) {
                return output;
            }
        }
        return null;
    }

    /**
     * The onException, onCompletion, intercept, interceptFrom and interceptSendToEndpoint are not on the main route
     * path (an interceptFrom is an intercept as well).
     */
    private static boolean isOffMainRoutePath(NamedNode node) {
        return node instanceof OnExceptionDefinition || node instanceof OnCompletionDefinition
                || node instanceof InterceptDefinition || node instanceof InterceptSendToEndpointDefinition;
    }

    /**
     * Wraps the given channel in error handler (if error handler is inherited)
     *
     * @param  channel             the channel
     * @param  inheritErrorHandler whether to inherit error handler
     * @throws Exception           can be thrown if failed to create error handler builder
     */
    private void wrapChannelInErrorHandler(Channel channel, Boolean inheritErrorHandler) throws Exception {
        if (inheritErrorHandler == null || inheritErrorHandler) {
            LOG.trace("{} is configured to inheritErrorHandler", definition);
            Processor output = channel.getOutput();
            Processor errorHandler = wrapInErrorHandler(output);
            // set error handler on channel
            channel.setErrorHandler(errorHandler);
        } else {
            LOG.debug("{} is configured to not inheritErrorHandler.", definition);
        }
    }

    /**
     * Wraps the given output in an error handler
     *
     * @param  output    the output
     * @return           the output wrapped with the error handler
     * @throws Exception can be thrown if failed to create error handler builder
     */
    protected Processor wrapInErrorHandler(Processor output) throws Exception {
        ErrorHandlerFactory builder = route.getErrorHandlerFactory();

        // create error handler
        Processor errorHandler = ((ModelCamelContext) camelContext).getModelReifierFactory().createErrorHandler(route,
                builder, output);

        if (output instanceof ErrorHandlerAware errorHandlerAware) {
            errorHandlerAware.setErrorHandler(errorHandler);
        }

        return errorHandler;
    }

    /**
     * Injects the id, route id and step id of the definition into the processor (when it is aware of them).
     */
    protected void injectIds(Processor processor, ProcessorDefinition<?> output) {
        if (processor instanceof IdAware idAware) {
            String id = getId(output);
            idAware.setId(id);
        }
        if (processor instanceof RouteIdAware routeIdAware) {
            routeIdAware.setRouteId(route.getRouteId());
        }
        if (processor instanceof StepIdAware stepIdAware) {
            StepDefinition step = ProcessorDefinitionHelper.findFirstParentOfType(
                    StepDefinition.class, output, true);
            if (step != null) {
                stepIdAware.setStepId(step.idOrCreate(
                        camelContext.getCamelContextExtension().getContextPlugin(NodeIdFactory.class)));
            }
        }
    }

    /**
     * Creates a new instance of some kind of composite processor which defaults to using a {@link Pipeline} but derived
     * classes could change the behaviour
     */
    protected Processor createCompositeProcessor(List<Processor> list) throws Exception {
        return Pipeline.newInstance(camelContext, list);
    }

    protected Processor createOutputsProcessor(Collection<ProcessorDefinition<?>> outputs) throws Exception {
        return createOutputsProcessor(outputs, true);
    }

    protected Processor createOutputsProcessor(Collection<ProcessorDefinition<?>> outputs, boolean optimize)
            throws Exception {
        List<Processor> list = new ArrayList<>();
        for (ProcessorDefinition<?> output : outputs) {

            // allow any custom logic before we create the processor
            reifier(route, output).preCreateProcessor();

            Processor processor = createProcessor(output);

            injectIds(processor, output);

            if (output instanceof Channel && processor == null) {
                continue;
            }

            Processor channel = wrapChannel(processor, output);
            list.add(channel);
        }

        // if more than one output wrap than in a composite processor else just
        // keep it as is
        Processor processor = null;
        if (!list.isEmpty()) {
            if (optimize && list.size() == 1) {
                processor = list.get(0);
            } else {
                processor = createCompositeProcessor(list);
            }
        }

        return processor;
    }

    protected Processor createProcessor(ProcessorDefinition<?> output) throws Exception {
        // ensure node has id assigned
        String outputId = output
                .idOrCreate(camelContext.getCamelContextExtension().getContextPlugin(NodeIdFactory.class));
        StartupStep step = camelContext.getCamelContextExtension().getStartupStepRecorder().beginStep(
                ProcessorReifier.class,
                outputId, "Create processor");

        return camelContext.getCamelContextExtension().createProcessor(outputId, () -> {
            Processor processor = null;
            // at first use custom factory
            final ProcessorFactory processorFactory = PluginHelper.getProcessorFactory(camelContext);
            if (processorFactory != null) {
                processor = processorFactory.createProcessor(route, output);
            }
            // fallback to default implementation if factory did not create the processor
            if (processor == null) {
                processor = reifier(route, output).createProcessor();
            }
            camelContext.getCamelContextExtension().getStartupStepRecorder().endStep(step);
            return processor;
        });
    }

    /**
     * Creates the processor and wraps it in any necessary interceptors and error handlers
     */
    protected Channel makeProcessor() throws Exception {
        String outputId = definition
                .idOrCreate(camelContext.getCamelContextExtension().getContextPlugin(NodeIdFactory.class));
        return camelContext.getCamelContextExtension().createProcessor(outputId, () -> {
            Processor processor = null;

            // allow any custom logic before we create the processor
            preCreateProcessor();

            // at first use custom factory
            final ProcessorFactory processorFactory = PluginHelper.getProcessorFactory(camelContext);
            if (processorFactory != null) {
                processor = processorFactory.createProcessor(route, definition);
            }
            // fallback to default implementation if factory did not create the
            // processor
            if (processor == null) {
                processor = createProcessor();
            }

            injectIds(processor, definition);

            if (processor == null) {
                // no processor to make
                return null;
            }
            return wrapProcessor(processor);
        });
    }

    /**
     * Strategy to execute any custom logic before the {@link Processor} is created.
     */
    protected void preCreateProcessor() {
        definition.preCreateProcessor();
    }

    /**
     * Strategy for children to do any custom configuration
     *
     * @param output the child to be added as output to this
     */
    public void configureChild(ProcessorDefinition<?> output) {
        // noop
    }

    protected String getId(OptionalIdentifiedDefinition<?> def) {
        String id = def.idOrCreate(camelContext.getCamelContextExtension().getContextPlugin(NodeIdFactory.class));
        id = parseString(id);
        return id;
    }

    /**
     * Will lookup and get the configured {@link AggregationStrategy} from the given definition.
     * <p>
     * This method will lookup for configured aggregation strategy in the following order
     * <ul>
     * <li>from the definition, if an aggregation strategy is explicitly configured.</li>
     * <li>from the {@link org.apache.camel.spi.Registry} if found</li>
     * <li>if none found, then <code>null</code> is returned.</li>
     * </ul>
     * The various {@link AggregationStrategyAwareDefinition} should use this helper method to ensure they support
     * configured aggregation strategies in the same coherent way.
     *
     * @param  definition               the node definition which may leverage aggregation strategy
     * @throws IllegalArgumentException is thrown if lookup of aggregation strategy in
     *                                  {@link org.apache.camel.spi.Registry} was not found
     */
    public AggregationStrategy getConfiguredAggregationStrategy(AggregationStrategyAwareDefinition<?> definition) {
        AggregationStrategy strategy = definition.getAggregationStrategyBean();
        if (strategy == null && definition.getAggregationStrategyRef() != null) {
            Object aggStrategy = lookupByName(definition.getAggregationStrategyRef(), AggregationStrategy.class);
            if (aggStrategy == null) {
                aggStrategy = lookupByNameAndType(definition.getAggregationStrategyRef(), AggregationStrategy.class);
            }
            if (aggStrategy instanceof AggregationStrategy aggregationStrategy) {
                strategy = aggregationStrategy;
            } else if (aggStrategy instanceof BiFunction biFunction) {
                AggregationStrategyBiFunctionAdapter adapter = new AggregationStrategyBiFunctionAdapter(biFunction);
                if (definition.getAggregationStrategyMethodAllowNull() != null) {
                    adapter.setAllowNullNewExchange(
                            parseBoolean(definition.getAggregationStrategyMethodAllowNull(), false));
                    adapter.setAllowNullOldExchange(
                            parseBoolean(definition.getAggregationStrategyMethodAllowNull(), false));
                }
                strategy = adapter;
            } else if (aggStrategy != null) {
                @SuppressWarnings("resource")
                // NOTE: the adapter holds no leaking resources, so we can safely ignore its
                // closure.
                AggregationStrategyBeanAdapter adapter = new AggregationStrategyBeanAdapter(
                        aggStrategy,
                        parseString(definition.getAggregationStrategyMethodName()));
                if (definition.getAggregationStrategyMethodAllowNull() != null) {
                    adapter.setAllowNullNewExchange(
                            parseBoolean(definition.getAggregationStrategyMethodAllowNull(), false));
                    adapter.setAllowNullOldExchange(
                            parseBoolean(definition.getAggregationStrategyMethodAllowNull(), false));
                }
                strategy = adapter;
            } else {
                throw new IllegalArgumentException(
                        "Cannot find AggregationStrategy in Registry with name: "
                                                   + definition.getAggregationStrategyRef());
            }
        }

        CamelContextAware.trySetCamelContext(strategy, camelContext);
        return strategy;
    }

    /**
     * Checks if a URI is an optional property placeholder that resolved to null/empty, meaning the endpoint is not
     * needed and the processor should be skipped.
     */
    protected static boolean isOptionalUriAndNotResolved(CamelContext camelContext, String rawUri) {
        if (rawUri == null || !rawUri.contains(PropertiesComponent.PREFIX_OPTIONAL_TOKEN)) {
            return false;
        }
        String resolved = EndpointHelper.resolveEndpointUriPropertyPlaceholders(camelContext, rawUri);
        // if resolved is null/empty, or still contains unresolved optional placeholders, then skip
        return resolved == null || resolved.isEmpty()
                || resolved.contains(PropertiesComponent.PREFIX_OPTIONAL_TOKEN);
    }

    /**
     * Is the given node marked as disabled
     */
    public static boolean isDisabled(CamelContext camelContext, NamedNode definition) {
        Boolean disabled = null;
        if (definition instanceof DisabledAwareDefinition def) {
            disabled = CamelContextHelper.parseBoolean(camelContext, def.getDisabled());
        }
        if (disabled == null) {
            String sn = definition.getShortName();
            if ("process".equals(sn) || "bean".equals(sn)) {
                disabled = "true"
                        .equalsIgnoreCase(camelContext.getGlobalOption(DISABLE_BEAN_OR_PROCESS_PROCESSORS));
            }
        }
        if (disabled == null) {
            disabled = "true".equalsIgnoreCase(camelContext.getGlobalOption(DISABLE_ALL_PROCESSORS));
        }
        return disabled;
    }

    /**
     * Sets the step id (of the step the definition is inside) on the processor
     */
    protected void injectStepId(Object processor) {
        if (processor instanceof StepIdAware stepIdAware) {
            StepDefinition step = ProcessorDefinitionHelper.findFirstParentOfType(StepDefinition.class, definition, true);
            if (step != null) {
                stepIdAware.setStepId(
                        step.idOrCreate(camelContext.getCamelContextExtension().getContextPlugin(NodeIdFactory.class)));
            }
        }
    }
}
