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
package org.apache.camel.component.ignite.compute;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.ignite.AbstractIgniteEndpoint;
import org.apache.camel.component.ignite.ClusterGroupExpression;
import org.apache.camel.component.ignite.IgniteConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.ignite.Ignite;
import org.apache.ignite.IgniteCompute;

import static org.apache.camel.component.ignite.IgniteConstants.SCHEME_COMPUTE;

/**
 * Run <a href="https://apacheignite.readme.io/docs/compute-grid">compute operations</a> on an Ignite cluster.
 *
 * You can pass an IgniteCallable, an IgniteRunnable, an IgniteClosure, or collections of them, along with their
 * parameters if necessary. This endpoint only supports producers.
 */
@UriEndpoint(firstVersion = "2.17.0", scheme = SCHEME_COMPUTE, title = "Ignite Compute", syntax = "ignite-compute:endpointId",
             category = { Category.CACHE, Category.CLUSTERING }, producerOnly = true, headersClass = IgniteConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.POJO, Carrier.LIST }, dependsOn = "taskName",
                                  description = "The job to run on the cluster, by executionType: an IgniteCallable for CALL"
                                                + " and AFFINITY_CALL, an IgniteRunnable for RUN and AFFINITY_RUN, a Collection"
                                                + " of them for CALL and RUN, an IgniteCallable, IgniteRunnable or"
                                                + " IgniteClosure for BROADCAST, an IgniteClosure for APPLY, and a ComputeTask or"
                                                + " its Class for EXECUTE. Its parameters are in the CamelIgniteComputeParameters"
                                                + " header. With taskName, EXECUTE runs that task with the body as its"
                                                + " argument, or with that header when there is no body. Otherwise text or no"
                                                + " body fails"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   dependsOn = "propagateIncomingBodyIfNoReturnValue",
                                   byOption = {
                                           @BodyType.When(option = "executionType", value = "RUN",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "executionType", value = "AFFINITY_RUN",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "executionType", value = "BROADCAST",
                                                          carriers = { Carrier.LIST, Carrier.NULL }) },
                                   description = "The result of the job. A Collection of callables, a broadcast and an APPLY"
                                                 + " of a Collection of parameters give a Collection of the results, unless an"
                                                 + " IgniteReducer in the CamelIgniteComputeReducer header reduces them. RUN and"
                                                 + " AFFINITY_RUN have no result and keep the body, or leave no body with"
                                                 + " propagateIncomingBodyIfNoReturnValue=false. A broadcast IgniteRunnable"
                                                 + " leaves no body"))
public class IgniteComputeEndpoint extends AbstractIgniteEndpoint {

    @UriPath
    @Metadata(required = true,
              description = "An identifier of the endpoint, not used by the component: it only tells endpoints apart.")
    private String endpointId;

    @UriParam(label = "producer",
              description = "A ClusterGroupExpression that returns the ClusterGroup whose nodes run the jobs"
                            + " (Ignite.compute(ClusterGroup)), such as one of ClusterGroupExpressions. By default"
                            + " the jobs run on the server nodes of the cluster.")
    private ClusterGroupExpression clusterGroupExpression;

    @UriParam(label = "producer")
    @Metadata(required = true,
              description = "The compute operation, which decides what the body must be: CALL runs an IgniteCallable"
                            + " or a Collection of them, RUN an IgniteRunnable or a Collection of them, BROADCAST an"
                            + " IgniteCallable, IgniteRunnable or IgniteClosure on each node, APPLY an IgniteClosure"
                            + " with the CamelIgniteComputeParameters header, EXECUTE a ComputeTask or its Class (or"
                            + " the task of taskName), and AFFINITY_CALL and AFFINITY_RUN an IgniteCallable or"
                            + " IgniteRunnable on the node of an affinity key. The CamelIgniteComputeExecutionType"
                            + " header overrides it.")
    private IgniteComputeExecutionType executionType;

    @UriParam(label = "producer",
              description = "The name of a ComputeTask deployed in the cluster that EXECUTE runs"
                            + " (IgniteCompute.execute(String, Object)) when the body is not a ComputeTask or its"
                            + " Class. The body is the argument of the task, or the CamelIgniteComputeParameters"
                            + " header when there is no body.")
    private String taskName;

    @UriParam(label = "producer",
              description = "The task name that Ignite gives the jobs (IgniteCompute.withName), as in its task"
                            + " events.")
    private String computeName;

    @UriParam(label = "producer",
              description = "The timeout in milliseconds of the task (IgniteCompute.withTimeout): the task fails when"
                            + " it runs longer. 0 or unset means no timeout.")
    private Long timeoutMillis;

    public IgniteComputeEndpoint(String uri, String remaining, Map<String, Object> parameters,
                                 IgniteComputeComponent igniteComponent) {
        super(uri, igniteComponent);
    }

    @Override
    public Producer createProducer() throws Exception {
        return new IgniteComputeProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("The Ignite Compute endpoint does not support consumers.");
    }

    public IgniteCompute createIgniteCompute() {
        Ignite ignite = ignite();
        IgniteCompute compute = clusterGroupExpression == null
                ? ignite.compute() : ignite.compute(clusterGroupExpression.getClusterGroup(ignite));

        if (computeName != null) {
            compute = compute.withName(computeName);
        }

        if (timeoutMillis != null) {
            compute = compute.withTimeout(timeoutMillis);
        }

        return compute;
    }

    public String getEndpointId() {
        return endpointId;
    }

    /**
     * An identifier of the endpoint, not used by the component: it only tells endpoints apart.
     */
    public void setEndpointId(String endpointId) {
        this.endpointId = endpointId;
    }

    public ClusterGroupExpression getClusterGroupExpression() {
        return clusterGroupExpression;
    }

    /**
     * A ClusterGroupExpression that returns the ClusterGroup whose nodes run the jobs (Ignite.compute(ClusterGroup)),
     * such as one of ClusterGroupExpressions. By default the jobs run on the server nodes of the cluster.
     */
    public void setClusterGroupExpression(ClusterGroupExpression clusterGroupExpression) {
        this.clusterGroupExpression = clusterGroupExpression;
    }

    public IgniteComputeExecutionType getExecutionType() {
        return executionType;
    }

    /**
     * The compute operation, which decides what the body must be: CALL runs an IgniteCallable or a Collection of them,
     * RUN an IgniteRunnable or a Collection of them, BROADCAST an IgniteCallable, IgniteRunnable or IgniteClosure on
     * each node, APPLY an IgniteClosure with the CamelIgniteComputeParameters header, EXECUTE a ComputeTask or its
     * Class (or the task of taskName), and AFFINITY_CALL and AFFINITY_RUN an IgniteCallable or IgniteRunnable on the
     * node of an affinity key. The CamelIgniteComputeExecutionType header overrides it.
     */
    public void setExecutionType(IgniteComputeExecutionType executionType) {
        this.executionType = executionType;
    }

    public String getTaskName() {
        return taskName;
    }

    /**
     * The name of a ComputeTask deployed in the cluster that EXECUTE runs (IgniteCompute.execute(String, Object)) when
     * the body is not a ComputeTask or its Class. The body is the argument of the task, or the
     * CamelIgniteComputeParameters header when there is no body.
     */
    public void setTaskName(String taskName) {
        this.taskName = taskName;
    }

    public String getComputeName() {
        return computeName;
    }

    /**
     * The task name that Ignite gives the jobs (IgniteCompute.withName), as in its task events.
     */
    public void setComputeName(String computeName) {
        this.computeName = computeName;
    }

    public Long getTimeoutMillis() {
        return timeoutMillis;
    }

    /**
     * The timeout in milliseconds of the task (IgniteCompute.withTimeout): the task fails when it runs longer. 0 or
     * unset means no timeout.
     */
    public void setTimeoutMillis(Long timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
    }

}
