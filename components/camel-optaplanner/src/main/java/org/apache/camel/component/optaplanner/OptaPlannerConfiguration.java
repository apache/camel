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

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.optaplanner.core.api.solver.SolverManager;

@UriParams
public class OptaPlannerConfiguration {

    @UriPath(description = "A name of the endpoint. The component also takes this value as the default of the configFile"
                           + " option, so without the configFile option the path is read as the classpath resource of the"
                           + " solver config.")
    @Metadata(required = true)
    private String problemName;
    @UriParam(label = "common", defaultValue = "DEFAULT_SOLVER",
              description = "Not in use: the producer solves with a SolverManager, which builds a new Solver for each"
                            + " problem.")
    @Metadata(deprecationNote = "It has no effect, and will be removed in a future release")
    @Deprecated(since = "4.25")
    private String solverId = OptaPlannerConstants.DEFAULT_SOLVER_ID;
    @UriParam(label = "producer", defaultValue = "10",
              description = "The number of threads of the thread pool that the producer creates when async is true, or on"
                            + " the first exchange with the CamelOptaPlannerIsAsync header true. Each async exchange holds a"
                            + " thread until its problem is solved.")
    private int threadPoolSize = 10;
    @UriParam(label = "producer",
              description = "Whether to wait for the final best solution on a thread of the producer's thread pool instead"
                            + " of the calling thread, so the calling thread is released and the exchange continues once"
                            + " solving ends. The SolverManager solves on its own threads in both cases. The"
                            + " CamelOptaPlannerIsAsync header overrides it per exchange.")
    private boolean async;
    @UriParam(label = "common", defaultValue = "1",
              description = "The problem id that the producer passes to the SolverManager to solve the problem or to add a"
                            + " ProblemChange to it, and of which the consumer receives the best solution events. A"
                            + " SolverManager solves only one problem per problem id at a time: solving a problem while"
                            + " another one with the same problem id is still being solved fails, and a ProblemChange fails"
                            + " when no problem with this problem id is being solved. The CamelOptaPlannerProblemId header"
                            + " overrides it per exchange, so one endpoint can solve several problems at the same time.")
    private long problemId = 1;
    @UriParam(label = "common",
              description = "The classpath resource of the OptaPlanner solver config XML file (without a leading slash),"
                            + " for example org/foo/solverConfig.xml. When no SolverManager is given with the solverManager"
                            + " option or the CamelOptaPlannerSolverManager header, the endpoint creates a SolverManager from"
                            + " it once, on first use, and closes it when the endpoint stops. The solver config should set a"
                            + " termination, as the exchange waits until solving ends. Defaults to the path of the endpoint.")
    private String configFile;
    @UriParam(label = "advanced",
              description = "The SolverManager to solve the problems with. When set, the CamelOptaPlannerSolverManager"
                            + " header and the configFile option are not used.")
    private SolverManager solverManager;

    public String getConfigFile() {
        return configFile;
    }

    /**
     * The classpath resource of the OptaPlanner solver config XML file (without a leading slash), for example
     * org/foo/solverConfig.xml. When no SolverManager is given with the solverManager option or the
     * CamelOptaPlannerSolverManager header, the endpoint creates a SolverManager from it once, on first use, and closes
     * it when the endpoint stops. The solver config should set a termination, as the exchange waits until solving ends.
     * Defaults to the path of the endpoint.
     */
    public void setConfigFile(String configFile) {
        this.configFile = configFile;
    }

    @Deprecated(since = "4.25")
    public String getSolverId() {
        return solverId;
    }

    public String getProblemName() {
        return problemName;
    }

    /**
     * A name of the endpoint. The component also takes this value as the default of the configFile option, so without
     * the configFile option the path is read as the classpath resource of the solver config.
     */
    public void setProblemName(String problemName) {
        this.problemName = problemName;
    }

    /**
     * Not in use: the producer solves with a SolverManager, which builds a new Solver for each problem.
     */
    @Deprecated(since = "4.25")
    public void setSolverId(String solverId) {
        this.solverId = solverId;
    }

    public int getThreadPoolSize() {
        return threadPoolSize;
    }

    /**
     * The number of threads of the thread pool that the producer creates when async is true, or on the first exchange
     * with the CamelOptaPlannerIsAsync header true. Each async exchange holds a thread until its problem is solved.
     */
    public void setThreadPoolSize(int threadPoolSize) {
        this.threadPoolSize = threadPoolSize;
    }

    public boolean isAsync() {
        return async;
    }

    /**
     * Whether to wait for the final best solution on a thread of the producer's thread pool instead of the calling
     * thread, so the calling thread is released and the exchange continues once solving ends. The SolverManager solves
     * on its own threads in both cases. The CamelOptaPlannerIsAsync header overrides it per exchange.
     */
    public void setAsync(boolean async) {
        this.async = async;
    }

    public long getProblemId() {
        return problemId;
    }

    /**
     * The problem id that the producer passes to the SolverManager to solve the problem or to add a ProblemChange to
     * it, and of which the consumer receives the best solution events. A SolverManager solves only one problem per
     * problem id at a time: solving a problem while another one with the same problem id is still being solved fails,
     * and a ProblemChange fails when no problem with this problem id is being solved. The CamelOptaPlannerProblemId
     * header overrides it per exchange, so one endpoint can solve several problems at the same time.
     */
    public void setProblemId(long problemId) {
        this.problemId = problemId;
    }

    public SolverManager getSolverManager() {
        return solverManager;
    }

    /**
     * The SolverManager to solve the problems with. When set, the CamelOptaPlannerSolverManager header and the
     * configFile option are not used.
     */
    public void setSolverManager(SolverManager solverManager) {
        this.solverManager = solverManager;
    }
}
