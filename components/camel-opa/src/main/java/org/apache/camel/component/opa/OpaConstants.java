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
package org.apache.camel.component.opa;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class OpaConstants {
    private static final String HEADER_PREFIX = "CamelOpa";

    /**
     * The verdict of the policy evaluation: true when the policy allowed the message, or when it proceeded because of
     * failOpen; false when the policy denied it, or when the decision has no boolean verdict at allowKey. A value the
     * incoming message carries is removed before the evaluation, and the header is not set when the evaluation fails,
     * nor in batch mode.
     */
    @Metadata(label = "producer",
              description = "The verdict of the policy evaluation: true when the policy allowed the message, or when it"
                            + " proceeded because of failOpen; false when the policy denied it, or when the decision has no"
                            + " boolean verdict at allowKey. A value the incoming message carries is removed before the"
                            + " evaluation, and the header is not set when the evaluation fails, nor in batch mode.",
              javaType = "Boolean")
    public static final String DECISION_ALLOW = HEADER_PREFIX + "DecisionAllow";

    /**
     * The policy decision as OPA returned it (the value of the rule, such as a Boolean or a Map), for policies that
     * return more than a verdict, such as deny reasons, obligations or row filters. Null when the message proceeded
     * because of failOpen. Not set in batch mode.
     */
    @Metadata(label = "producer",
              description = "The policy decision as OPA returned it (the value of the rule, such as a Boolean or a Map),"
                            + " for policies that return more than a verdict, such as deny reasons, obligations or row"
                            + " filters. Null when the message proceeded because of failOpen. Not set in batch mode.",
              javaType = "Object")
    public static final String DECISION = HEADER_PREFIX + "Decision";

    /**
     * The policy path that was evaluated. Set by the component for observability; it is not read as an input and cannot
     * be used to select a different policy.
     */
    @Metadata(label = "producer",
              description = "The policy path that was evaluated. Set by the component for observability; it is not"
                            + " read as an input and cannot be used to select a different policy.",
              javaType = "String")
    public static final String POLICY_PATH = HEADER_PREFIX + "PolicyPath";

    /**
     * Set to true only when the exchange proceeded because failOpen is enabled and the policy could not be evaluated -
     * nothing authorized it. Absent on every decision an actual policy made, so a route or an audit trail can tell the
     * two apart rather than seeing the same CamelOpaDecisionAllow=true for both. For a batch, set when any element
     * proceeded because failOpen was enabled; CamelOpaBatchOutcomes identifies the elements.
     */
    @Metadata(label = "producer",
              description = "Set to true only when the exchange proceeded because failOpen is enabled and the policy"
                            + " could not be evaluated - nothing authorized it. Absent on every decision an actual"
                            + " policy made, so a route or an audit trail can tell the two apart rather than seeing"
                            + " the same CamelOpaDecisionAllow=true for both. For a batch, set when any element"
                            + " proceeded because failOpen was enabled; CamelOpaBatchOutcomes identifies the elements.",
              javaType = "Boolean")
    public static final String DECISION_FAILED_OPEN = HEADER_PREFIX + "DecisionFailedOpen";

    /**
     * The verdicts of a batch evaluation (batch=true): a List of Boolean with one verdict per element of the List body,
     * in the same order. An element whose evaluation failed is false, unless failOpen is set and its decision point was
     * unavailable. A value the incoming message carries is removed before the evaluation.
     */
    @Metadata(label = "producer",
              description = "The verdicts of a batch evaluation (batch=true): a List of Boolean with one verdict per"
                            + " element of the List body, in the same order. An element whose evaluation failed is false,"
                            + " unless failOpen is set and its decision point was unavailable. A value the incoming"
                            + " message carries is removed before the evaluation.",
              javaType = "java.util.List<Boolean>")
    public static final String BATCH_DECISION = HEADER_PREFIX + "BatchDecision";

    /**
     * The outcome of each element of a batch evaluation (batch=true): an immutable List of OpaBatchOutcome in the order
     * of the List body, each with allowed (the verdict that applies), decision (the Boolean verdict of the policy, or
     * null when none was obtained), failureCategory (NONE, UNAVAILABLE, EVALUATION_ERROR, MISSING_RESULT or
     * INTERRUPTED) and failedOpen. Holds no exception or error message.
     */
    @Metadata(label = "producer",
              description = "The outcome of each element of a batch evaluation (batch=true): an immutable List of"
                            + " OpaBatchOutcome in the order of the List body, each with allowed (the verdict that"
                            + " applies), decision (the Boolean verdict of the policy, or null when none was obtained),"
                            + " failureCategory (NONE, UNAVAILABLE, EVALUATION_ERROR, MISSING_RESULT or INTERRUPTED) and"
                            + " failedOpen. Holds no exception or error message.",
              javaType = "java.util.List<org.apache.camel.component.opa.OpaBatchOutcome>")
    public static final String BATCH_OUTCOMES = HEADER_PREFIX + "BatchOutcomes";

    /**
     * The simple class name of the OpaSecurityPolicy that denied the message, or that could not evaluate the policy.
     * The OpaSecurityPolicy sets it before it throws a CamelAuthorizationException, so an onException handler can read
     * it; the opa endpoint does not set it.
     */
    @Metadata(label = "producer",
              description = "The simple class name of the OpaSecurityPolicy that denied the message, or that could not"
                            + " evaluate the policy. The OpaSecurityPolicy sets it before it throws a"
                            + " CamelAuthorizationException, so an onException handler can read it; the opa endpoint does"
                            + " not set it.",
              javaType = "String")
    public static final String AUTHENTICATION_FAILURE_POLICY_ID = Exchange.AUTHENTICATION_FAILURE_POLICY_ID;

    private OpaConstants() {
    }
}
