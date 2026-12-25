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
package org.apache.camel.component.optaplanner;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultAsyncProducer;
import org.optaplanner.core.api.solver.SolverJob;
import org.optaplanner.core.api.solver.SolverManager;
import org.optaplanner.core.api.solver.change.ProblemChange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OptaPlannerProducer extends DefaultAsyncProducer {

    private static final Logger LOGGER = LoggerFactory.getLogger(OptaPlannerProducer.class);

    private final Lock executorLock = new ReentrantLock();
    private volatile ExecutorService executor;
    private final OptaPlannerEndpoint endpoint;
    private final OptaPlannerConfiguration configuration;

    public OptaPlannerProducer(OptaPlannerEndpoint endpoint, OptaPlannerConfiguration configuration) {
        super(endpoint);
        this.endpoint = endpoint;
        this.configuration = configuration;
    }

    @Override
    protected void doStart() throws Exception {
        if (configuration.isAsync()) {
            getOrCreateExecutor();
        }
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        executorLock.lock();
        try {
            if (executor != null) {
                endpoint.getCamelContext().getExecutorServiceManager().shutdown(executor);
                executor = null;
            }
        } finally {
            executorLock.unlock();
        }
        super.doStop();
    }

    /**
     * Gets the thread pool of the async exchanges, creating it on first use: with the async option false, an exchange
     * with the CamelOptaPlannerIsAsync header true needs it too.
     */
    private ExecutorService getOrCreateExecutor() {
        ExecutorService answer = executor;
        if (answer == null) {
            executorLock.lock();
            try {
                answer = executor;
                if (answer == null) {
                    answer = endpoint.getCamelContext().getExecutorServiceManager().newFixedThreadPool(this,
                            endpoint.getEndpointUri(), configuration.getThreadPoolSize());
                    executor = answer;
                }
            } finally {
                executorLock.unlock();
            }
        }
        return answer;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            final Object body = exchange.getIn().getMandatoryBody();
            // using Solver Manager :: Optaplanner creates the Solver under the hood
            final SolverManager solverManager = getSolverManager(exchange);

            final Long problemId = getProblemId(exchange);
            LOGGER.debug("Solving problem: [{}] with id [{}]", body, problemId);

            if (body instanceof ProblemChange<?>) {
                solverManager.addProblemChange(problemId, (ProblemChange) body);
            } else if (isAsync(exchange)) {
                getOrCreateExecutor().submit(() -> {
                    try {
                        // create a consumer for best solution
                        OptaplannerEventSupport eventSupport = new OptaplannerEventSupport(endpoint, problemId);
                        // start solving :: Solver Job is a thread
                        SolverJob solverJob
                                = solverManager.solveAndListen(problemId, t -> body, eventSupport::updateBestSolution);

                        // wait for result
                        populateResult(exchange, solverJob);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        exchange.setException(e);
                    } catch (Exception e) {
                        exchange.setException(e);
                    } finally {
                        callback.done(false);
                    }
                });
                return false;
            } else {
                // the consumers of the same problemId also get the best solutions of a sync call
                OptaplannerEventSupport eventSupport = new OptaplannerEventSupport(endpoint, problemId);
                SolverJob solverJob = solverManager.solveAndListen(problemId, t -> body, eventSupport::updateBestSolution);
                // wait for result
                populateResult(exchange, solverJob);
            }

            // synchronous or wrong type of body
            callback.done(true);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            exchange.setException(e);
        } catch (Exception e) {
            exchange.setException(e);
        }
        callback.done(true);
        return true;
    }

    private void populateResult(Exchange exchange, SolverJob<?, ?> solverJob)
            throws InterruptedException, ExecutionException {
        exchange.getIn().setBody(solverJob.getFinalBestSolution());
        exchange.getIn().setHeader(OptaPlannerConstants.IS_SOLVING, false);
    }

    private Long getProblemId(Exchange exchange) {
        Long problemId = exchange.getIn().getHeader(OptaPlannerConstants.PROBLEM_ID, Long.class);
        return problemId != null ? problemId : configuration.getProblemId();
    }

    private boolean isAsync(Exchange exchange) {
        Boolean isAsync = exchange.getIn().getHeader(OptaPlannerConstants.IS_ASYNC, Boolean.class);
        return isAsync != null ? isAsync : configuration.isAsync();
    }

    private SolverManager<?, Long> getSolverManager(Exchange exchange) {
        // prioritize the solverManager from configuration
        if (configuration.getSolverManager() != null) {
            return configuration.getSolverManager();
        }
        // if no Solver Manager, check on headers
        var solverManager = exchange.getIn().getHeader(OptaPlannerConstants.SOLVER_MANAGER, SolverManager.class);
        // if no SolverManager, check if configFile exists and create one based on it
        if (solverManager == null) {
            if (configuration.getConfigFile() == null || configuration.getConfigFile().isBlank()) {
                throw new IllegalArgumentException(
                        "A SolverManager or the configFile option is required: set the solverManager option, the "
                                                   + OptaPlannerConstants.SOLVER_MANAGER
                                                   + " header, or the configFile option");
            }
            // created once per endpoint, which closes it when it stops
            solverManager = endpoint.getOrCreateSolverManager();
        }
        return solverManager;
    }

}
