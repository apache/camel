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

public interface OptaPlannerConstants {
    String DEFAULT_SOLVER_ID = "DEFAULT_SOLVER";
    /**
     * Not in use: the producer solves with a SolverManager, which builds a new Solver for each problem.
     */
    @Metadata(label = "producer",
              description = "Not in use: the producer solves with a SolverManager, which builds a new Solver for each problem.",
              javaType = "String",
              deprecationNote = "It has no effect, and will be removed in a future release")
    @Deprecated(since = "4.25")
    String SOLVER_ID = "CamelOptaPlannerSolverId";
    /**
     * Whether to wait for the final best solution on a thread of the producer's thread pool instead of the calling
     * thread, overriding the async option for this exchange. When the async option is false, the producer creates its
     * thread pool on the first exchange with this header true.
     */
    @Metadata(label = "producer",
              description = "Whether to wait for the final best solution on a thread of the producer's thread pool"
                            + " instead of the calling thread, overriding the async option for this exchange."
                            + " When the async option is false, the producer creates its thread pool on the first"
                            + " exchange with this header true.",
              javaType = "Boolean")
    String IS_ASYNC = "CamelOptaPlannerIsAsync";
    /**
     * The new best solution that the solver found, an instance of the planning solution class.
     */
    @Metadata(label = "consumer",
              description = "The new best solution that the solver found, an instance of the planning solution class.",
              javaType = "Object")
    String BEST_SOLUTION = "CamelOptaPlannerBestSolution";
    /**
     * Set to false by the producer when solving has ended, with the final best solution in the body.
     */
    @Metadata(label = "producer",
              description = "Set to false by the producer when solving has ended, with the final best solution in the body.",
              javaType = "Boolean")
    String IS_SOLVING = "CamelOptaPlannerIsSolving";
    /**
     * The SolverManager to solve the problem with, used when the solverManager option is not set.
     */
    @Metadata(label = "producer",
              description = "The SolverManager to solve the problem with, used when the solverManager option is not set.",
              javaType = "org.optaplanner.core.api.solver.SolverManager")
    String SOLVER_MANAGER = "CamelOptaPlannerSolverManager";
    /**
     * The problem id to solve the problem with, or to add the ProblemChange to, overriding the problemId option for
     * this exchange. The consumers of the endpoint receive the best solutions of the problem id of their own problemId
     * option.
     */
    @Metadata(label = "producer",
              description = "The problem id to solve the problem with, or to add the ProblemChange to, overriding the"
                            + " problemId option for this exchange. The consumers of the endpoint receive the best"
                            + " solutions of the problem id of their own problemId option.",
              javaType = "Long")
    String PROBLEM_ID = "CamelOptaPlannerProblemId";
}
