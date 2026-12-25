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
package org.apache.camel.component.openfga;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import dev.openfga.sdk.api.client.OpenFgaClient;
import dev.openfga.sdk.api.client.model.ClientCheckRequest;
import dev.openfga.sdk.api.client.model.ClientTupleKey;
import dev.openfga.sdk.api.configuration.ClientCheckOptions;
import dev.openfga.sdk.api.model.ConsistencyPreference;
import dev.openfga.sdk.errors.FgaError;
import dev.openfga.sdk.errors.SdkSerializationException;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Message;
import org.apache.camel.support.security.AuthorizationDecisionEvent.Engine;
import org.apache.camel.support.security.AuthorizationDecisionEvent.Failure;
import org.apache.camel.support.security.AuthorizationDecisionEvent.Operation;
import org.apache.camel.support.security.AuthorizationDecisionEvent.Outcome;
import org.apache.camel.support.security.AuthorizationObservation;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Asks OpenFGA whether an exchange may proceed, and records the answer on it.
 * <p/>
 * Shared by the {@code openfga:check} producer and by {@code OpenFgaSecurityPolicy} so that both resolve the subject
 * the same way, apply the same guards, and leave the same headers behind - a route behaves identically whichever of the
 * two enforces it.
 * <p/>
 * <b>What is asked is fixed by configuration.</b> The store, the authorization model revision, the relation and the
 * expression that produces the subject all come from the endpoint or the policy bean. A message can influence the
 * <em>object</em> - naming which resource it wants is its job - but it cannot choose the store that judges it, the
 * model revision, the permission demanded, or who it is.
 */
public class OpenFgaAuthorizer {

    private static final Logger LOG = LoggerFactory.getLogger(OpenFgaAuthorizer.class);

    /**
     * Added to the worst case the SDK's own timeouts and retries allow for, as the bound on how long one exchange may
     * wait. It is not a tuning knob: it exists so that a routing thread cannot park indefinitely if a future never
     * completes, and it is deliberately generous enough never to fire before the SDK has given up on its own.
     */
    private static final long AWAIT_SAFETY_MARGIN_MILLIS = 5000;

    private final OpenFgaClient client;
    private final String storeId;
    private final String authorizationModelId;
    private final Expression user;
    private final Expression object;
    private final Expression relation;
    private final List<Expression[]> contextualTuples;
    private final Map<String, Object> conditionContext;
    private final Expression continuationToken;
    private final ConsistencyPreference consistency;
    private final boolean failOpen;
    private final long perRequestTimeoutMillis;
    private final long awaitTimeoutMillis;

    public OpenFgaAuthorizer(OpenFgaClient client, OpenFgaConfiguration configuration, CamelContext camelContext) {
        this.client = ObjectHelper.notNull(client, "client");
        this.storeId = configuration.getStoreId();
        this.authorizationModelId = configuration.getAuthorizationModelId();
        this.user = compile(camelContext, configuration.getUser());
        this.object = compile(camelContext, configuration.getObject());
        this.relation = compile(camelContext, configuration.getRelation());
        this.contextualTuples = compileContextualTuples(camelContext, configuration.getContextualTuples());
        this.conditionContext = configuration.getConditionContext();
        this.continuationToken = compile(camelContext, configuration.getContinuationToken());
        this.consistency = parseConsistency(configuration.getConsistency());
        this.failOpen = configuration.isFailOpen();
        this.perRequestTimeoutMillis = perRequestTimeout(configuration);
        this.awaitTimeoutMillis = perRequestTimeoutMillis + AWAIT_SAFETY_MARGIN_MILLIS;
    }

    /**
     * Compiles an option into a Simple expression, so a literal is used as written and a
     * <code>${exchangeProperty.subject}</code> resolves per exchange.
     * <p/>
     * Evaluating the option is safe because the option is written by the route author, who is trusted to run arbitrary
     * code anyway. What the expression <em>reads</em> is the thing to be careful about, and that is a matter for the
     * documentation of {@code user} rather than for this method.
     */
    private static Expression compile(CamelContext camelContext, String text) {
        if (ObjectHelper.isEmpty(text)) {
            return null;
        }
        Expression expression = camelContext.resolveLanguage("simple").createExpression(text);
        expression.init(camelContext);
        return expression;
    }

    /**
     * Compiles the {@code contextualTuples} option into one expression triple per tuple.
     * <p/>
     * Done once at startup rather than per exchange, both because compiling a Simple expression is not free and because
     * a malformed option should stop the endpoint starting rather than deny every message at runtime with something
     * that looks like a policy decision.
     */
    private static List<Expression[]> compileContextualTuples(CamelContext camelContext, String configured) {
        if (ObjectHelper.isEmpty(configured)) {
            return List.of();
        }
        List<Expression[]> compiled = new ArrayList<>();
        for (String tuple : configured.split(";")) {
            if (tuple.isBlank()) {
                continue;
            }
            String[] parts = tuple.split(",");
            if (parts.length != 3) {
                throw new IllegalArgumentException(
                        "Each contextual tuple must be user,relation,object but '" + tuple.trim() + "' has "
                                                   + parts.length + " part(s); separate several tuples with ';'");
            }
            compiled.add(new Expression[] {
                    compile(camelContext, parts[0].trim()),
                    compile(camelContext, parts[1].trim()),
                    compile(camelContext, parts[2].trim()) });
        }
        return List.copyOf(compiled);
    }

    private static ConsistencyPreference parseConsistency(String consistency) {
        if (ObjectHelper.isEmpty(consistency)) {
            return null;
        }
        ConsistencyPreference parsed = ConsistencyPreference.fromValue(consistency);
        // fromValue does not reject an unknown value, it answers UNKNOWN_DEFAULT_OPEN_API - and its wire form,
        // "unknown_default_open_api", would then be sent on every request. The enums= on the @UriParam is only
        // metadata for the catalog and tooling, so nothing else stops a typo like "higher_consistency" either
        if (parsed == null || parsed == ConsistencyPreference.UNKNOWN_DEFAULT_OPEN_API) {
            throw new IllegalArgumentException(
                    "Unknown consistency '" + consistency + "'; expected one of "
                                               + ConsistencyPreference.UNSPECIFIED.getValue() + ", "
                                               + ConsistencyPreference.MINIMIZE_LATENCY.getValue() + ", "
                                               + ConsistencyPreference.HIGHER_CONSISTENCY.getValue());
        }
        return parsed;
    }

    /**
     * What the SDK itself allows for one request - a connect and a request per attempt, across the first attempt and
     * every retry. The safety margin is not included here: {@link #awaitTimeoutMillis} adds it once for a single call,
     * and {@link #batchAwaitTimeoutMillis} adds it once on top of the whole fan-out.
     */
    private static long perRequestTimeout(OpenFgaConfiguration configuration) {
        long perAttempt = configuration.getConnectTimeout() + configuration.getReadTimeout();
        long attempts = Math.max(0, configuration.getMaxRetries()) + 1L;
        return perAttempt * attempts;
    }

    /**
     * The longest a {@code batchCheck} of {@code objectCount} objects may wait. The SDK issues the batch as one request
     * per object with at most {@code maxParallelRequests} in flight, so the fan-out runs in
     * {@code ceil(objectCount / maxParallelRequests)} serialized waves. Bounding the whole batch by the single-request
     * timeout would cancel a large batch against a slow server mid-flight and report it as a spurious timeout, so the
     * per-request time is multiplied by the number of waves - the safety margin is still added only once.
     */
    long batchAwaitTimeoutMillis(int objectCount, int maxParallelRequests) {
        int parallel = Math.max(1, maxParallelRequests);
        long waves = Math.max(1L, (objectCount + parallel - 1L) / parallel);
        return perRequestTimeoutMillis * waves + AWAIT_SAFETY_MARGIN_MILLIS;
    }

    /**
     * Asks OpenFGA whether the exchange may proceed and records the verdict on it.
     *
     * @param  exchange                   the exchange to authorize
     * @return                            true when the relationship exists and the exchange may proceed
     * @throws OpenFgaEvaluationException when no answer could be obtained and {@code failOpen} is false
     */
    public boolean check(Exchange exchange) throws OpenFgaEvaluationException {
        AuthorizationObservation observation
                = AuthorizationObservation.begin(exchange, Engine.OPENFGA, Operation.DECISION, authorizationModelId);
        if (!observation.isEnabled()) {
            return checkInternal(exchange);
        }
        try {
            boolean allowed = checkInternal(exchange);
            boolean failedOpen = Boolean.TRUE.equals(exchange.getMessage().getHeader(OpenFgaConstants.FAILED_OPEN));
            observation.complete(failedOpen ? Outcome.FAILED_OPEN : allowed ? Outcome.ALLOW : Outcome.DENY,
                    failedOpen ? Failure.UNAVAILABLE : Failure.NONE);
            return allowed;
        } catch (OpenFgaEvaluationException | RuntimeException e) {
            boolean unavailable = isDecisionPointUnavailable(e);
            observation.complete(unavailable ? Outcome.UNAVAILABLE : Outcome.ERROR,
                    AuthorizationObservation.interrupted(e) ? Failure.INTERRUPTED
                            : unavailable ? Failure.UNAVAILABLE : Failure.EVALUATION);
            throw e;
        }
    }

    private boolean checkInternal(Exchange exchange) throws OpenFgaEvaluationException {
        // Clear first, and before anything is resolved. A verdict a message arrived with is a claim, not evidence, and
        // overwriting at the end would not be enough: the paths that throw never reach the end, and a route that
        // handles the exception would carry on with the sender's own verdict still on the message. Clearing before the
        // expressions are evaluated also means an endpoint mistakenly configured to read one of these headers back
        // resolves to blank and is denied, rather than inheriting a subject from an earlier decision.
        clearDecisionHeaders(exchange);

        String resolvedUser = resolveUser(exchange);
        String resolvedRelation = resolveRelation(exchange);
        String resolvedObject = resolveObject(exchange);
        if (resolvedUser == null || resolvedRelation == null || resolvedObject == null) {
            return false;
        }

        List<ClientTupleKey> resolvedContextualTuples = resolveContextualTuples(exchange);
        if (resolvedContextualTuples == null) {
            return false;
        }

        ClientCheckRequest request = new ClientCheckRequest()
                .user(resolvedUser)
                .relation(resolvedRelation)
                ._object(resolvedObject);
        if (!resolvedContextualTuples.isEmpty()) {
            request.contextualTuples(resolvedContextualTuples);
        }
        if (conditionContext != null && !conditionContext.isEmpty()) {
            request.context(conditionContext);
        }

        Boolean allowed;
        try {
            allowed = await(exchange, "check " + resolvedRelation + " on " + resolvedObject,
                    () -> client.check(request, checkOptions())).getAllowed();
        } catch (OpenFgaEvaluationException e) {
            if (failOpen && isDecisionPointUnavailable(e)) {
                LOG.warn("Could not ask OpenFGA whether {} has {} on {}, allowing the exchange to proceed because"
                         + " failOpen is enabled. Reason: {}",
                        resolvedUser, resolvedRelation, resolvedObject, e.getMessage());
                setDecision(exchange, true);
                // the verdict header alone cannot distinguish "OpenFGA allowed this" from "OpenFGA was never
                // reached and we were told to proceed". An auditor asking which exchanges went through
                // unauthorized needs something to filter on, not a log line
                exchange.getMessage().setHeader(OpenFgaConstants.FAILED_OPEN, true);
                return true;
            }
            if (failOpen) {
                // worth saying out loud: the operator asked to fail open and did not get it, and the reason is that
                // this was not the kind of failure failOpen is for. Deliberately does not say OpenFGA rejected
                // anything - this also fires for an interrupt, a request the SDK refused to build and input that
                // could not be serialised, where OpenFGA was never reached at all
                LOG.warn("failOpen is enabled but does not cover this failure, so the exchange is denied: nothing"
                         + " established whether {} has {} on {}, and the failure is not an unreachable decision"
                         + " point. Reason: {}",
                        resolvedUser, resolvedRelation, resolvedObject, e.getMessage());
            }
            throw e;
        }

        // an answer with no verdict in it is not an answer; treat it as a deny rather than as a failure, so that
        // failOpen cannot turn a malformed response into an allow
        boolean permitted = Boolean.TRUE.equals(allowed);
        setDecision(exchange, permitted);
        if (!permitted) {
            exchange.getMessage().setHeader(OpenFgaConstants.DENY_REASON, "denied");
        }
        return permitted;
    }

    /** Captures this check once; running the returned action submits the SDK future without waiting for its result. */
    public OpenFgaAsyncRequests.Action prepareCheckAsync(Exchange exchange, OpenFgaAsyncRequests executor) {
        // opened with the admission and completed with the decision, on whichever thread delivers it, so the
        // asynchronous check publishes the same decision event as the synchronous one
        AuthorizationObservation observation
                = AuthorizationObservation.begin(exchange, Engine.OPENFGA, Operation.DECISION, authorizationModelId);
        try {
            clearDecisionHeaders(exchange);
            String resolvedUser = resolveUser(exchange);
            String resolvedRelation = resolveRelation(exchange);
            String resolvedObject = resolveObject(exchange);
            if (resolvedUser == null || resolvedRelation == null || resolvedObject == null) {
                return denied(observation);
            }
            List<ClientTupleKey> contextual = resolveContextualTuples(exchange);
            if (contextual == null) {
                return denied(observation);
            }
            ClientCheckRequest request
                    = new ClientCheckRequest().user(resolvedUser).relation(resolvedRelation)._object(resolvedObject);
            if (!contextual.isEmpty()) {
                request.contextualTuples(contextual);
            }
            if (conditionContext != null && !conditionContext.isEmpty()) {
                request.context(new LinkedHashMap<>(conditionContext));
            }
            var options = checkOptions();
            return observedAction(() -> interruptedOnCancel(
                    awaitAsync(executor, exchange, "check " + resolvedRelation + " on " + resolvedObject,
                            () -> client.check(request, options)).handle((response, error) -> {
                                if (error != null) {
                                    Throwable failure
                                            = error instanceof CompletionException && error.getCause() != null
                                                    ? error.getCause() : error;
                                    boolean unavailable = isDecisionPointUnavailable(failure);
                                    if (failOpen && unavailable) {
                                        LOG.warn(
                                                "Could not ask OpenFGA whether {} has {} on {}; allowing the exchange to proceed because failOpen is enabled. Reason: {}",
                                                resolvedUser, resolvedRelation, resolvedObject, failure.getMessage());
                                        setDecision(exchange, true);
                                        exchange.getMessage().setHeader(OpenFgaConstants.FAILED_OPEN, true);
                                        executor.observe(exchange,
                                                () -> observation.complete(Outcome.FAILED_OPEN, Failure.UNAVAILABLE));
                                        return true;
                                    }
                                    if (failOpen) {
                                        LOG.warn(
                                                "failOpen is enabled but does not cover this failure: OpenFGA has not established whether {} has {} on {}, and the failure is not an unreachable decision point. Reason: {}",
                                                resolvedUser, resolvedRelation, resolvedObject, failure.getMessage());
                                    }
                                    executor.observe(exchange, () -> recordFailure(observation, failure));
                                    throw new CompletionException(failure);
                                }
                                boolean allowed = Boolean.TRUE.equals(response.getAllowed());
                                setDecision(exchange, allowed);
                                if (!allowed) {
                                    exchange.getMessage().setHeader(OpenFgaConstants.DENY_REASON, "denied");
                                }
                                executor.observe(exchange,
                                        () -> observation.complete(allowed ? Outcome.ALLOW : Outcome.DENY, Failure.NONE));
                                return allowed;
                            }),
                    observation), observation);

        } catch (RuntimeException e) {
            // a subject, relation, object or contextual tuple that cannot be evaluated is an error of this decision,
            // as it is on the synchronous path
            recordFailure(observation, e);
            throw e;
        }
    }

    private static void recordFailure(AuthorizationObservation observation, Throwable failure) {
        boolean unavailable = isDecisionPointUnavailable(failure);
        observation.complete(unavailable ? Outcome.UNAVAILABLE : Outcome.ERROR,
                AuthorizationObservation.interrupted(failure) ? Failure.INTERRUPTED
                        : unavailable ? Failure.UNAVAILABLE : Failure.EVALUATION);
    }

    /**
     * The executor cancels the stage the action returned when the deadline passes, the policy stops or a caller claims
     * the task. A cancelled stage never runs its function, so the decision is published here as interrupted; the
     * observation publishes once, so a stage that already recorded its decision is not reported again.
     */
    static <T> CompletableFuture<T> interruptedOnCancel(CompletableFuture<T> stage, AuthorizationObservation observation) {
        stage.whenComplete((result, error) -> {
            if (error instanceof CancellationException
                    || error instanceof CompletionException && error.getCause() instanceof CancellationException) {
                observation.complete(Outcome.ERROR, Failure.INTERRUPTED);
            }
        });
        return stage;
    }

    /**
     * The decision is final when the subject, relation, object or a contextual tuple does not resolve: publish it now.
     */
    private static OpenFgaAsyncRequests.Action denied(AuthorizationObservation observation) {
        observation.complete(Outcome.DENY, Failure.NONE);
        return () -> CompletableFuture.completedFuture(false);
    }

    /**
     * Records the end of a check the executor ended on its own: a deadline is the decision point not answering in time,
     * as on the synchronous path; a stop or a caller's cancel is an interrupted decision.
     */
    private static OpenFgaAsyncRequests.Action observedAction(
            OpenFgaAsyncRequests.Action action, AuthorizationObservation observation) {
        return new OpenFgaAsyncRequests.Action() {
            @Override
            public CompletableFuture<?> run() throws Exception {
                return action.run();
            }

            @Override
            public void abandoned(Throwable failure) {
                if (failure instanceof TimeoutException) {
                    observation.complete(Outcome.UNAVAILABLE, Failure.UNAVAILABLE);
                } else if (failure instanceof CancellationException || AuthorizationObservation.interrupted(failure)) {
                    observation.complete(Outcome.ERROR, Failure.INTERRUPTED);
                } else {
                    recordFailure(observation, failure);
                }
            }
        };
    }

    <T> CompletableFuture<T> awaitAsync(
            OpenFgaAsyncRequests executor, Exchange exchange, String what, CallSupplier<T> call) {
        return awaitAsync(executor, exchange, what, call, awaitTimeoutMillis);
    }

    <T> CompletableFuture<T> awaitAsync(
            OpenFgaAsyncRequests executor, Exchange exchange, String what, CallSupplier<T> call, long timeout) {
        try {
            return executor.bound(call.get(), timeout).handle((response, failure) -> {
                if (failure != null) {
                    Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                            ? failure.getCause() : failure;
                    throw new CompletionException(
                            new OpenFgaEvaluationException("OpenFGA failed to " + what, exchange, cause));
                }
                return response;
            });
        } catch (Exception e) {
            return CompletableFuture.failedFuture(
                    new OpenFgaEvaluationException("Could not build the OpenFGA request to " + what, exchange, e));
        }
    }

    /**
     * Whether a failure means OpenFGA could not answer, which is the only thing {@code failOpen} is for.
     * <p/>
     * An HTTP 4xx is not that. It is OpenFGA telling us the question was malformed (400), that we may not ask it
     * (401/403), or that what we asked about does not exist (404) - and none of those is a decision point that has gone
     * away. Letting {@code failOpen} cover them would be a bypass: an object identifier that gets past
     * {@link OpenFgaIdentifiers} but that the server still rejects - {@code document:a:b} or {@code document:x#y}, both
     * HTTP 400 on OpenFGA 1.21.0 - would turn into an allow for any caller who could influence it.
     * <p/>
     * A 429 is the exception that proves the rule: it is a 4xx by status class, but what it says is "not right now",
     * which is precisely a decision point that could not answer.
     */
    static boolean isDecisionPointUnavailable(Throwable failure) {
        boolean looksUnavailable = false;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof FgaError error) {
                // an HTTP status is the most specific evidence there is, so it decides outright. 429 says "not right
                // now" and a 5xx says the server broke; both are an absent decision point. Every other 4xx is OpenFGA
                // telling us the question was malformed or may not be asked, which is not
                return error.isRateLimitError() || error.isServerError();
            }
            if (cause instanceof SdkSerializationException || cause instanceof InterruptedException) {
                // our own request was never formed, or we are shutting down. Disqualifying wherever it sits in the
                // chain: SdkSerializationException extends IOException, and either could be wrapped by an outer layer
                // that looks like a transport failure
                return false;
            }
            if (cause instanceof IOException || cause instanceof TimeoutException) {
                // a connect failure, a dropped connection, or no answer within the bound. Noted rather than returned,
                // because something disqualifying may still sit underneath it
                looksUnavailable = true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        // Whatever the walk found, and false when it found nothing: a request the SDK refused to build
        // (FgaInvalidParameterException for an invalid store id, say) or a plain bug says nothing about whether
        // OpenFGA was reachable. The list above is deliberately an allowlist - a failure this method does not
        // recognise must not become an allow just because it is unfamiliar.
        return looksUnavailable;
    }

    /**
     * Resolves the configured contextual tuples for this exchange.
     * <p/>
     * A part that resolves to blank or to something that cannot be a tuple value denies the exchange instead of being
     * dropped. Dropping it would be the safer direction arithmetically - a contextual tuple grants, so losing one can
     * only make the check stricter - but it would answer a different question than the endpoint was configured to ask,
     * silently, which is a miserable thing to debug on an authorization path.
     *
     * @return the tuples, or null when the exchange has been denied and the reason recorded on it
     */
    List<ClientTupleKey> resolveContextualTuples(Exchange exchange) {
        if (contextualTuples.isEmpty()) {
            return List.of();
        }
        List<ClientTupleKey> resolved = new ArrayList<>(contextualTuples.size());
        for (Expression[] parts : contextualTuples) {
            String tupleUser = evaluate(exchange, parts[0]);
            String tupleRelation = evaluate(exchange, parts[1]);
            String tupleObject = evaluate(exchange, parts[2]);
            // a wildcard is allowed here, unlike on the check subject: "user:* reader document:x" is how a route says
            // "this one is public for this request", and the route author wrote it
            if (OpenFgaIdentifiers.validateTupleValue(tupleUser) != null
                    || OpenFgaIdentifiers.validateRelation(tupleRelation) != null
                    || OpenFgaIdentifiers.validateTupleValue(tupleObject) != null) {
                deny(exchange, "invalid-contextual-tuple", "contextual tuple");
                return null;
            }
            resolved.add(new ClientTupleKey()
                    .user(tupleUser)
                    .relation(tupleRelation)
                    ._object(tupleObject));
        }
        return resolved;
    }

    Map<String, Object> getConditionContext() {
        return conditionContext;
    }

    /**
     * Resolves the subject, denying the exchange when the expression produced something unusable.
     *
     * @return the resolved subject, or null when the exchange has been denied and the reason recorded on it
     */
    String resolveUser(Exchange exchange) {
        return resolveIdentifier(exchange, user, "user", "missing-user");
    }

    /**
     * Resolves the object, denying the exchange when the expression produced something unusable.
     *
     * @return the resolved object, or null when the exchange has been denied and the reason recorded on it
     */
    String resolveObject(Exchange exchange) {
        return resolveIdentifier(exchange, object, "object", "missing-object");
    }

    /**
     * Resolves the relation, denying the exchange when it is not configured or resolved to blank. A relation is a bare
     * name rather than a {@code type:id} identifier, so it is not put through the identifier guards.
     *
     * @return the resolved relation, or null when the exchange has been denied and the reason recorded on it
     */
    String resolveRelation(Exchange exchange) {
        String value = evaluate(exchange, relation);
        String reason = OpenFgaIdentifiers.validateRelation(value);
        if (reason != null) {
            return deny(exchange, reason, "relation");
        }
        exchange.getMessage().setHeader(OpenFgaConstants.RELATION, value);
        return value;
    }

    private String resolveIdentifier(Exchange exchange, Expression expression, String what, String missingReason) {
        String value = evaluate(exchange, expression);
        if (ObjectHelper.isEmpty(value) || OpenFgaIdentifiers.hasBlankId(value)) {
            // not a failure of the decision point, so failOpen must not reach it: an exchange that carried no
            // identity, or named no resource, has not been authorized by anything.
            // hasBlankId covers the usual shape of that - a configured "user:" prefix whose expression resolved to
            // nothing - which is malformed, but saying so would bury what went wrong
            return deny(exchange, missingReason, what);
        }
        String reason = OpenFgaIdentifiers.validate(value);
        if (reason != null) {
            return deny(exchange, reason, what);
        }
        exchange.getMessage().setHeader("user".equals(what) ? OpenFgaConstants.USER : OpenFgaConstants.OBJECT, value);
        return value;
    }

    private String evaluate(Exchange exchange, Expression expression) {
        if (expression == null) {
            return null;
        }
        String value = expression.evaluate(exchange, String.class);
        return value != null ? value.trim() : null;
    }

    /**
     * Records a deny that OpenFGA was never asked about, and returns null so the caller stops.
     */
    private String deny(Exchange exchange, String reason, String what) {
        LOG.debug("Denying exchange {}: the {} could not be used for an authorization check ({})",
                exchange.getExchangeId(), what, reason);
        setDecision(exchange, false);
        // first failure wins. The subject, the relation and the object are all resolved even once one of them has
        // failed, so that the observability headers show as much as could be worked out - but the reason reported
        // should be the most fundamental problem, not whichever part happened to be checked last. Safe to read back
        // because clearDecisionHeaders ran before any of this
        if (exchange.getMessage().getHeader(OpenFgaConstants.DENY_REASON) == null) {
            exchange.getMessage().setHeader(OpenFgaConstants.DENY_REASON, reason);
        }
        return null;
    }

    /**
     * Sets the verdict header, and the store that gave it, so every operation that decides reports both.
     */
    void setDecision(Exchange exchange, boolean allowed) {
        Message message = exchange.getMessage();
        // set unconditionally, so a verdict claimed by an inbound message is always replaced
        message.setHeader(OpenFgaConstants.ALLOWED, allowed);
        if (ObjectHelper.isNotEmpty(storeId)) {
            message.setHeader(OpenFgaConstants.STORE_ID, storeId);
        }
    }

    /**
     * Clears component-owned decision outputs before a producer or policy starts a new authorization attempt.
     *
     * @param exchange the exchange whose previous decision must not survive rejection or cancellation
     */
    public static void clearDecisionHeaders(Exchange exchange) {
        Message message = exchange.getMessage();
        message.removeHeader(OpenFgaConstants.ALLOWED);
        // as worth spoofing as the verdict itself: left in place, a sender could preload it false and make a
        // fail-open allow read as a verdict OpenFGA actually gave
        message.removeHeader(OpenFgaConstants.FAILED_OPEN);
        message.removeHeader(OpenFgaConstants.DENY_REASON);
        message.removeHeader(OpenFgaConstants.USER);
        message.removeHeader(OpenFgaConstants.OBJECT);
        message.removeHeader(OpenFgaConstants.RELATION);
        message.removeHeader(OpenFgaConstants.STORE_ID);
    }

    ClientCheckOptions checkOptions() {
        ClientCheckOptions options = new ClientCheckOptions();
        if (consistency != null) {
            options.consistency(consistency);
        }
        if (ObjectHelper.isNotEmpty(authorizationModelId)) {
            options.authorizationModelId(authorizationModelId);
        }
        return options;
    }

    /**
     * Issues a call and waits for it, turning every way it can fail into an {@link OpenFgaEvaluationException}.
     * <p/>
     * The wait is bounded rather than open-ended. The SDK times out each request and retries a few times, so the bound
     * only has to be wider than that; what it buys is the guarantee that a future which never completes cannot hold a
     * routing thread for ever.
     */
    <T> T await(Exchange exchange, String what, CallSupplier<T> call) throws OpenFgaEvaluationException {
        return await(exchange, what, call, awaitTimeoutMillis);
    }

    /**
     * As {@link #await(Exchange, String, CallSupplier)} but with an explicit bound, for the batch path whose fan-out
     * needs more than a single request's budget (see {@link #batchAwaitTimeoutMillis}).
     */
    <T> T await(Exchange exchange, String what, CallSupplier<T> call, long timeoutMillis)
            throws OpenFgaEvaluationException {
        CompletableFuture<T> future;
        try {
            future = call.get();
        } catch (Exception e) {
            throw new OpenFgaEvaluationException("Could not build the OpenFGA request to " + what, exchange, e);
        }
        try {
            return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // a shutdown, not a failure of the decision point. Restore the flag the interruptible wait cleared and
            // fail: nothing decided that this exchange was permitted, so failOpen must not claim it did either.
            // isDecisionPointUnavailable is what holds that line - an InterruptedException matches nothing on its
            // allowlist, so this fails closed however failOpen is set
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new OpenFgaEvaluationException("Interrupted while waiting for OpenFGA to " + what, exchange, e);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new OpenFgaEvaluationException(
                    "Timed out after " + timeoutMillis + "ms waiting for OpenFGA to " + what, exchange, e);
        } catch (ExecutionException e) {
            // the SDK reports an unreachable server, an HTTP error and a serialization problem all through the
            // future; every one of them is the same thing to a route - no verdict - so they are reported alike
            throw new OpenFgaEvaluationException(
                    "OpenFGA failed to " + what, exchange, e.getCause() != null ? e.getCause() : e);
        }
    }

    /**
     * Whether the endpoint configures a tuple at all, judged from the options as written rather than from what they
     * evaluate to.
     * <p/>
     * The distinction is the whole point. {@code user=${header.u}} on an exchange with no such header evaluates to
     * null, so deciding "is a tuple configured?" from the evaluated values would conclude that none is - and fall
     * through to taking the tuple from the message body, which is exactly the override that configuring one is meant to
     * prevent. A configured expression that resolves to nothing is an error, not an invitation.
     */
    boolean hasConfiguredTuple() {
        return user != null || relation != null || object != null;
    }

    /**
     * Whether the {@code user} option was configured at all, as opposed to having been configured and then resolving to
     * nothing on this exchange. The read filter needs the two kept apart: only an option that was never set means "do
     * not filter on this", for the same reason {@link #hasConfiguredTuple()} asks the compiled expressions rather than
     * the evaluated values.
     */
    boolean hasConfiguredUser() {
        return user != null;
    }

    boolean hasConfiguredRelation() {
        return relation != null;
    }

    boolean hasConfiguredObject() {
        return object != null;
    }

    /**
     * Evaluates the {@code user}, {@code relation} and {@code object} options without the check-path guards and without
     * touching the decision headers, for the operations that write relationship tuples. There the values are not a
     * subject being judged but a tuple the route has decided to write, so a typed wildcard is allowed and the
     * validation that applies is {@link OpenFgaIdentifiers#validateTupleValue}.
     */
    String rawUser(Exchange exchange) {
        return evaluate(exchange, user);
    }

    String rawRelation(Exchange exchange) {
        return evaluate(exchange, relation);
    }

    String rawObject(Exchange exchange) {
        return evaluate(exchange, object);
    }

    /**
     * Evaluates the {@code continuationToken} option, so a route can page by feeding back the token the previous page
     * left on the message.
     */
    String rawContinuationToken(Exchange exchange) {
        return evaluate(exchange, continuationToken);
    }

    ConsistencyPreference getConsistency() {
        return consistency;
    }

    public boolean isFailOpen() {
        return failOpen;
    }

    OpenFgaClient getClient() {
        return client;
    }

    /**
     * A call to OpenFGA, separated out only because every SDK method declares a checked exception before it even
     * returns its future.
     */
    @FunctionalInterface
    interface CallSupplier<T> {
        CompletableFuture<T> get() throws Exception;
    }
}
