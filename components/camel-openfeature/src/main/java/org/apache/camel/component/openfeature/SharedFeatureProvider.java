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
package org.apache.camel.component.openfeature;

import java.util.List;

import dev.openfeature.sdk.EvaluationContext;
import dev.openfeature.sdk.FeatureProvider;
import dev.openfeature.sdk.Hook;
import dev.openfeature.sdk.Metadata;
import dev.openfeature.sdk.ProviderEvaluation;
import dev.openfeature.sdk.TrackingEventDetails;
import dev.openfeature.sdk.Value;

/**
 * A FeatureProvider that the component does not own, such as a provider bean from the registry, as the component
 * registers it with its OpenFeature API. Every call goes to the provider, except shutdown: the API shuts down all its
 * providers when the component stops or a provider is replaced, and the provider belongs to the application, which may
 * use it elsewhere or start the CamelContext again.
 * <p>
 * The events of a provider that extends EventProvider (such as configuration changed or stale) are not forwarded to the
 * API: the OpenFeature SDK has no public way to forward them (attach and detach of EventProvider are package-private).
 * The state of the provider that the API tracks comes from initialize only.
 */
final class SharedFeatureProvider implements FeatureProvider {

    private final FeatureProvider delegate;

    SharedFeatureProvider(FeatureProvider delegate) {
        this.delegate = delegate;
    }

    @Override
    public Metadata getMetadata() {
        return delegate.getMetadata();
    }

    @Override
    public List<Hook> getProviderHooks() {
        return delegate.getProviderHooks();
    }

    @Override
    public ProviderEvaluation<Boolean> getBooleanEvaluation(String key, Boolean defaultValue, EvaluationContext ctx) {
        return delegate.getBooleanEvaluation(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<String> getStringEvaluation(String key, String defaultValue, EvaluationContext ctx) {
        return delegate.getStringEvaluation(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<Integer> getIntegerEvaluation(String key, Integer defaultValue, EvaluationContext ctx) {
        return delegate.getIntegerEvaluation(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<Double> getDoubleEvaluation(String key, Double defaultValue, EvaluationContext ctx) {
        return delegate.getDoubleEvaluation(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<Long> getLongEvaluation(String key, Long defaultValue, EvaluationContext ctx) {
        return delegate.getLongEvaluation(key, defaultValue, ctx);
    }

    @Override
    public ProviderEvaluation<Value> getObjectEvaluation(String key, Value defaultValue, EvaluationContext ctx) {
        return delegate.getObjectEvaluation(key, defaultValue, ctx);
    }

    @Override
    public void initialize(EvaluationContext evaluationContext) throws Exception {
        delegate.initialize(evaluationContext);
    }

    @Override
    public void initialize(EvaluationContext evaluationContext, String domain) throws Exception {
        delegate.initialize(evaluationContext, domain);
    }

    @Override
    public boolean isDomainScoped() {
        return delegate.isDomainScoped();
    }

    @Override
    public void track(String eventName, EvaluationContext context, TrackingEventDetails details) {
        delegate.track(eventName, context, details);
    }

    @Override
    public void shutdown() {
        // the provider is owned by the application, so the component does not shut it down
    }
}
