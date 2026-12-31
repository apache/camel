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
package org.apache.camel.component.resilience4j;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Predicate;

import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.CircuitBreakerDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.Resilience4jConfigurationCommon;
import org.apache.camel.model.Resilience4jConfigurationDefinition;
import org.apache.camel.reifier.ProcessorReifier;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.spi.ExtendedPropertyConfigurerGetter;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;
import org.apache.camel.util.function.Suppliers;

public class ResilienceReifier extends ProcessorReifier<CircuitBreakerDefinition> {

    public ResilienceReifier(Route route, CircuitBreakerDefinition definition) {
        super(route, definition);
    }

    @Override
    public Processor createProcessor() throws Exception {
        // create the regular and fallback processors
        Processor processor = createChildProcessor(true);
        Processor fallback = null;
        if (definition.getOnFallback() != null && !definition.getOnFallback().getOutputs().isEmpty()) {
            fallback = createOutputsProcessor(definition.getOnFallback().getOutputs());
        }
        boolean fallbackViaNetwork
                = definition.getOnFallback() != null && parseBoolean(definition.getOnFallback().getFallbackViaNetwork(), false);
        if (fallbackViaNetwork) {
            throw new UnsupportedOperationException("camel-resilience4j does not support onFallbackViaNetwork");
        }
        final Resilience4jConfigurationCommon config = buildResilience4jConfiguration();
        CircuitBreakerConfig cbConfig = configureCircuitBreaker(config);
        BulkheadConfig bhConfig = configureBulkHead(config);
        TimeLimiterConfig tlConfig = configureTimeLimiter(config);
        // with the error handler, a rejected call must fail as any other failed call, or the message would be lost
        boolean throwExceptionWhenHalfOpenOrOpenState = parseBoolean(definition.getInheritErrorHandler(), false);
        Boolean b = CamelContextHelper.parseBoolean(camelContext, config.getThrowExceptionWhenHalfOpenOrOpenState());
        if (b != null) {
            throwExceptionWhenHalfOpenOrOpenState = b;
        }
        // a referenced CircuitBreakerConfig can have its own record and ignore exceptions
        boolean baseConfig = config.getConfig() != null;
        Predicate<Throwable> recordPredicate = null;
        if (baseConfig || !config.getRecordExceptions().isEmpty()) {
            recordPredicate = cbConfig.getRecordExceptionPredicate();
        }
        Predicate<Throwable> ignorePredicate = null;
        if (baseConfig || !config.getIgnoreExceptions().isEmpty()) {
            ignorePredicate = cbConfig.getIgnoreExceptionPredicate();
        }

        ResilienceProcessor answer = new ResilienceProcessor(
                cbConfig, bhConfig, tlConfig, processor, fallback, throwExceptionWhenHalfOpenOrOpenState, recordPredicate,
                ignorePredicate);
        answer.setDisabled(isDisabled(camelContext, definition));
        answer.setAsynchronous(parseBoolean(config.getAsynchronous(), false));
        configureTimeoutExecutorService(answer, config);
        // using any existing circuit breakers?
        if (config.getCircuitBreaker() != null) {
            CircuitBreaker cb = mandatoryLookup(parseString(config.getCircuitBreaker()), CircuitBreaker.class);
            answer.setCircuitBreaker(cb);
        }
        configureResilience4jRegistries(camelContext, answer);
        return answer;
    }

    private void configureResilience4jRegistries(CamelContext camelContext, ResilienceProcessor processor) {
        CircuitBreakerRegistry registry = CamelContextHelper.findSingleByType(camelContext, CircuitBreakerRegistry.class);
        if (registry == null) {
            registry = camelContext.getCamelContextExtension().getContextPlugin(CircuitBreakerRegistry.class);
        }
        if (registry == null) {
            registry = CircuitBreakerRegistry.ofDefaults();
            camelContext.getCamelContextExtension().addContextPlugin(CircuitBreakerRegistry.class, registry);
        }
        processor.setCircuitBreakerRegistry(registry);
        TimeLimiterRegistry registry2 = CamelContextHelper.findSingleByType(camelContext, TimeLimiterRegistry.class);
        if (registry2 == null) {
            registry2 = camelContext.getCamelContextExtension().getContextPlugin(TimeLimiterRegistry.class);
        }
        if (registry2 == null) {
            registry2 = TimeLimiterRegistry.ofDefaults();
            camelContext.getCamelContextExtension().addContextPlugin(TimeLimiterRegistry.class, registry2);
        }
        processor.setTimeLimiterRegistry(registry2);
        BulkheadRegistry registry3 = CamelContextHelper.findSingleByType(camelContext, BulkheadRegistry.class);
        if (registry3 == null) {
            registry3 = camelContext.getCamelContextExtension().getContextPlugin(BulkheadRegistry.class);
        }
        if (registry3 == null) {
            registry3 = BulkheadRegistry.ofDefaults();
            camelContext.getCamelContextExtension().addContextPlugin(BulkheadRegistry.class, registry3);
        }
        processor.setBulkheadRegistry(registry3);
    }

    private CircuitBreakerConfig configureCircuitBreaker(Resilience4jConfigurationCommon config) throws ClassNotFoundException {
        CircuitBreakerConfig.Builder builder;
        if (config.getConfig() != null) {
            // use the referenced config as the base, and apply the other options on top
            CircuitBreakerConfig base = mandatoryLookup(parseString(config.getConfig()), CircuitBreakerConfig.class);
            builder = CircuitBreakerConfig.from(base);
        } else {
            builder = CircuitBreakerConfig.custom();
        }
        if (config.getAutomaticTransitionFromOpenToHalfOpenEnabled() != null) {
            builder.automaticTransitionFromOpenToHalfOpenEnabled(
                    parseBoolean(config.getAutomaticTransitionFromOpenToHalfOpenEnabled()));
        }
        if (config.getFailureRateThreshold() != null) {
            builder.failureRateThreshold(parseFloat(config.getFailureRateThreshold()));
        }
        if (config.getMinimumNumberOfCalls() != null) {
            builder.minimumNumberOfCalls(parseInt(config.getMinimumNumberOfCalls()));
        }
        if (config.getPermittedNumberOfCallsInHalfOpenState() != null) {
            builder.permittedNumberOfCallsInHalfOpenState(parseInt(config.getPermittedNumberOfCallsInHalfOpenState()));
        }
        if (config.getSlidingWindowSize() != null) {
            builder.slidingWindowSize(parseInt(config.getSlidingWindowSize()));
        }
        if (config.getSlidingWindowType() != null) {
            builder.slidingWindowType(CircuitBreakerConfig.SlidingWindowType.valueOf(config.getSlidingWindowType()));
        }
        if (config.getSlidingWindowSynchronizationStrategy() != null) {
            builder.slidingWindowSynchronizationStrategy(
                    CircuitBreakerConfig.SlidingWindowSynchronizationStrategy
                            .valueOf(config.getSlidingWindowSynchronizationStrategy()));
        }
        if (config.getSlowCallDurationThreshold() != null) {
            builder.slowCallDurationThreshold(Duration.ofMillis(parseDuration(config.getSlowCallDurationThreshold())));
        }
        if (config.getSlowCallRateThreshold() != null) {
            builder.slowCallRateThreshold(parseFloat(config.getSlowCallRateThreshold()));
        }
        if (config.getWaitDurationInOpenState() != null) {
            builder.waitDurationInOpenState(Duration.ofMillis(parseDuration(config.getWaitDurationInOpenState())));
        }
        if (config.getMaxWaitDurationInHalfOpenState() != null) {
            builder.maxWaitDurationInHalfOpenState(
                    Duration.ofMillis(parseDuration(config.getMaxWaitDurationInHalfOpenState())));
        }
        if (config.getWritableStackTraceEnabled() != null) {
            builder.writableStackTraceEnabled(parseBoolean(config.getWritableStackTraceEnabled()));
        }
        if (!config.getRecordExceptions().isEmpty()) {
            builder.recordException(createExceptionPredicate(resolveExceptions(config.getRecordExceptions())));
        }
        if (!config.getIgnoreExceptions().isEmpty()) {
            builder.ignoreException(createExceptionPredicate(resolveExceptions(config.getIgnoreExceptions())));
        }
        CircuitBreakerConfig answer = builder.build();
        if (config.getConfig() != null) {
            // the exception lists of the base config only test the top-level exception, but Camel wraps a checked
            // exception in a RuntimeCamelException, so also test the exceptions in the cause chain
            answer = CircuitBreakerConfig.from(answer)
                    .recordException(testCauseChain(answer.getRecordExceptionPredicate()))
                    .ignoreException(testCauseChain(answer.getIgnoreExceptionPredicate()))
                    .build();
        }
        return answer;
    }

    private static Predicate<Throwable> testCauseChain(Predicate<Throwable> predicate) {
        return t -> {
            for (Throwable te : ObjectHelper.createExceptionIterable(t)) {
                if (predicate.test(te)) {
                    return true;
                }
            }
            return false;
        };
    }

    private BulkheadConfig configureBulkHead(Resilience4jConfigurationCommon config) {
        if (!parseBoolean(config.getBulkheadEnabled(), false)) {
            return null;
        }

        BulkheadConfig.Builder builder = BulkheadConfig.custom();
        if (config.getBulkheadMaxConcurrentCalls() != null) {
            builder.maxConcurrentCalls(parseInt(config.getBulkheadMaxConcurrentCalls()));
        }
        if (config.getBulkheadMaxWaitDuration() != null) {
            long duration = parseDuration(config.getBulkheadMaxWaitDuration());
            if (duration <= 0) {
                builder.maxWaitDuration(Duration.ZERO);
            } else {
                builder.maxWaitDuration(Duration.ofMillis(duration));
            }
        }
        if (config.getBulkheadFairCallHandlingEnabled() != null) {
            builder.fairCallHandlingStrategyEnabled(parseBoolean(config.getBulkheadFairCallHandlingEnabled()));
        }
        return builder.build();
    }

    private TimeLimiterConfig configureTimeLimiter(Resilience4jConfigurationCommon config) {
        if (!parseBoolean(config.getTimeoutEnabled(), false)) {
            return null;
        }

        TimeLimiterConfig.Builder builder = TimeLimiterConfig.custom();
        if (config.getTimeoutDuration() != null) {
            builder.timeoutDuration(Duration.ofMillis(parseDuration(config.getTimeoutDuration())));
        }
        if (config.getTimeoutCancelRunningFuture() != null) {
            builder.cancelRunningFuture(parseBoolean(config.getTimeoutCancelRunningFuture()));
        }
        return builder.build();
    }

    private void configureTimeoutExecutorService(ResilienceProcessor processor, Resilience4jConfigurationCommon config) {
        if (!parseBoolean(config.getTimeoutEnabled(), false)) {
            return;
        }

        boolean isAsync = parseBoolean(config.getAsynchronous(), false);

        ExecutorService executorService;
        boolean shutdownThreadPool = false;

        if (config.getTimeoutExecutorService() != null) {
            String ref = config.getTimeoutExecutorService();
            executorService = lookupByNameAndType(ref, ExecutorService.class);
            if (executorService == null) {
                executorService = lookupExecutorServiceRef("CircuitBreaker", definition, ref);
                shutdownThreadPool = true;
            }
            if (isAsync && !(executorService instanceof ScheduledExecutorService)) {
                throw new IllegalArgumentException(
                        "timeoutExecutorService must be a ScheduledExecutorService when asynchronous mode is enabled");
            }
        } else if (isAsync) {
            executorService = camelContext.getExecutorServiceManager()
                    .newDefaultScheduledThreadPool(this, "CircuitBreaker");
            shutdownThreadPool = true;
        } else {
            // the default thread pool profile, but a call is rejected when all the threads are busy and the queue is
            // full: with CallerRuns (the default) the call would run on the caller thread before the time limiter
            // waits for it, so it would never time out
            ThreadPoolProfile profile = camelContext.getExecutorServiceManager().getDefaultThreadPoolProfile().clone();
            profile.setRejectedPolicy(ThreadPoolRejectedPolicy.Abort);
            executorService = camelContext.getExecutorServiceManager().newThreadPool(this, "CircuitBreaker", profile);
            shutdownThreadPool = true;
        }

        // the thread pool runs the calls; in asynchronous mode the processor schedules the timeouts on its own threads
        processor.setExecutorService(executorService);
        processor.setShutdownExecutorService(shutdownThreadPool);
    }

    // *******************************
    // Helpers
    // *******************************

    Resilience4jConfigurationDefinition buildResilience4jConfiguration() throws Exception {
        Map<String, Object> properties = new HashMap<>();

        final PropertyConfigurer configurer = PluginHelper.getConfigurerResolver(camelContext)
                .resolvePropertyConfigurer(Resilience4jConfigurationDefinition.class.getName(), camelContext);

        // Extract properties from default configuration, the one configured on
        // camel context takes the precedence over those in the registry
        loadProperties(properties, Suppliers.firstNotNull(
                () -> camelContext.getCamelContextExtension().getContextPlugin(Model.class).getResilience4jConfiguration(null),
                () -> lookupByNameAndType(ResilienceConstants.DEFAULT_RESILIENCE_CONFIGURATION_ID,
                        Resilience4jConfigurationDefinition.class)),
                configurer);

        // Extract properties from referenced configuration, the one configured
        // on camel context takes the precedence over those in the registry
        if (definition.getConfiguration() != null) {
            final String ref = parseString(definition.getConfiguration());
            loadProperties(properties, Suppliers.firstNotNull(
                    () -> camelContext.getCamelContextExtension().getContextPlugin(Model.class)
                            .getResilience4jConfiguration(ref),
                    () -> mandatoryLookup(ref, Resilience4jConfigurationDefinition.class)),
                    configurer);
        }

        // Extract properties from local configuration
        loadProperties(properties, Optional.ofNullable(definition.getResilience4jConfiguration()), configurer);

        // Apply properties to a new configuration
        Resilience4jConfigurationDefinition config = new Resilience4jConfigurationDefinition();
        PropertyBindingSupport.build()
                .withCamelContext(camelContext)
                .withIgnoreCase(true)
                .withConfigurer(configurer)
                .withProperties(properties)
                .withTarget(config)
                .bind();

        return config;
    }

    private void loadProperties(Map<String, Object> properties, Optional<?> optional, PropertyConfigurer configurer) {
        BeanIntrospection beanIntrospection = PluginHelper.getBeanIntrospection(camelContext);
        optional.ifPresent(bean -> {
            if (configurer instanceof ExtendedPropertyConfigurerGetter) {
                ExtendedPropertyConfigurerGetter getter = (ExtendedPropertyConfigurerGetter) configurer;
                Map<String, Object> types = getter.getAllOptions(bean);
                types.forEach((k, t) -> {
                    Object value = getter.getOptionValue(bean, k, true);
                    // a list of exceptions that is not configured is empty, and must not replace the one of a configuration
                    // that was loaded before
                    if (value != null && !(value instanceof Collection<?> list && list.isEmpty())) {
                        properties.put(k, value);
                    }
                });
            } else {
                // no configurer found so use bean introspection (reflection)
                beanIntrospection.getProperties(bean, properties, null, false);
            }
        });
    }

    private Class<? extends Throwable>[] resolveExceptions(List<String> list) throws ClassNotFoundException {
        // must use the class resolver from CamelContext to load classes to ensure it can
        // be loaded in all kind of environments such as JEE servers and OSGi etc.
        List<Class<? extends Throwable>> answer = new ArrayList<>(list.size());
        for (String name : list) {
            name = parseString(name);
            Class<Throwable> type = camelContext.getClassResolver().resolveMandatoryClass(name, Throwable.class);
            answer.add(type);
        }
        return answer.toArray(new Class[0]);
    }

    private Predicate<Throwable> createExceptionPredicate(final Class<? extends Throwable>[] exceptions) {
        return t -> {
            for (Throwable te : ObjectHelper.createExceptionIterable(t)) {
                for (var ex : exceptions) {
                    if (ex.isInstance(te)) {
                        return true;
                    }
                }
            }
            return false;
        };
    }

}
