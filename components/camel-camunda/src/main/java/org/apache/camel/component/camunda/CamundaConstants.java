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
package org.apache.camel.component.camunda;

import org.apache.camel.spi.Metadata;

public final class CamundaConstants {

    public static final String HEADER_PREFIX = "CamelCamunda";

    /**
     * (consumer) Job key of the worker job that was activated. (producer) Job key of the job to act on, when the body
     * does not carry one. With this header, the variables are taken from a Map body: unmarshal a JSON body to a Map
     * first.
     */
    @Metadata(description = "(consumer) Job key of the worker job that was activated."
                            + " (producer) Job key of the job to act on, when the body does not carry one. With this"
                            + " header, the variables are taken from a Map body: unmarshal a JSON body to a Map first.",
              javaType = "long")
    public static final String JOB_KEY = HEADER_PREFIX + "JobKey";

    /**
     * deployResource: the name of the resource to deploy, such as order.bpmn, when the body is the content of the
     * resource (text, bytes or a stream); its extension, such as .bpmn or .dmn, tells Camunda the type of the resource.
     * After the deployment of a BPMN process, the resource name of the deployed process.
     */
    @Metadata(label = "producer",
              description = "deployResource: the name of the resource to deploy, such as order.bpmn, when the body is the"
                            + " content of the resource (text, bytes or a stream); its extension, such as .bpmn or .dmn,"
                            + " tells Camunda the type of the resource. After the deployment of a BPMN process, the"
                            + " resource name of the deployed process.",
              javaType = "String")
    public static final String RESOURCE_NAME = HEADER_PREFIX + "ResourceName";

    /**
     * deployResource: whether the deployment succeeded. When it failed, the exchange fails too.
     */
    @Metadata(label = "producer",
              description = "deployResource: whether the deployment succeeded. When it failed, the exchange fails too.",
              javaType = "boolean")
    public static final String IS_SUCCESS = HEADER_PREFIX + "IsSuccess";

    /**
     * failJob and throwError: the error message to send, read only when the body is not a JobRequest (the body is a Map
     * of variables, empty, or the job of the job worker). deployResource: the error message when the deployment failed.
     */
    @Metadata(label = "producer",
              description = "failJob and throwError: the error message to send, read only when the body is not a"
                            + " JobRequest (the body is a Map of variables, empty, or the job of the job worker)."
                            + " deployResource: the error message when the deployment failed.",
              javaType = "String")
    public static final String ERROR_MESSAGE = HEADER_PREFIX + "ErrorMessage";

    /**
     * throwError: the error code of the BPMN error to throw, which an error catch event with the same code catches.
     * Read only when the body is not a JobRequest (the body is a Map of variables, empty, or the job of the job
     * worker).
     */
    @Metadata(label = "producer",
              description = "throwError: the error code of the BPMN error to throw, which an error catch event with the"
                            + " same code catches. Read only when the body is not a JobRequest (the body is a Map of"
                            + " variables, empty, or the job of the job worker).",
              javaType = "String")
    public static final String ERROR_CODE = HEADER_PREFIX + "ErrorCode";

    /**
     * failJob and updateJobRetries: the number of retries the job has left, read only when the body is not a JobRequest
     * (the body is a Map of variables, empty, or the job of the job worker). With retries 0, failJob creates an
     * incident. Without this header, failJob of the job of the job worker sends one retry less than the job has, as the
     * consumer does when the route fails; otherwise 0 is sent.
     */
    @Metadata(label = "producer",
              description = "failJob and updateJobRetries: the number of retries the job has left, read only when the"
                            + " body is not a JobRequest (the body is a Map of variables, empty, or the job of the job"
                            + " worker). With retries 0, failJob creates an incident. Without this header, failJob of the"
                            + " job of the job worker sends one retry less than the job has, as the consumer does when"
                            + " the route fails; otherwise 0 is sent.",
              javaType = "int")
    public static final String RETRIES = HEADER_PREFIX + "Retries";

    /**
     * deployResource: the BPMN process id of the deployed process (the first one, when the deployment has several).
     */
    @Metadata(label = "producer",
              description = "deployResource: the BPMN process id of the deployed process (the first one, when the"
                            + " deployment has several).",
              javaType = "String")
    public static final String BPMN_PROCESS_ID = HEADER_PREFIX + "BPMNProcessId";

    /**
     * deployResource: the version of the deployed process definition.
     */
    @Metadata(label = "producer", description = "deployResource: the version of the deployed process definition.",
              javaType = "int")
    public static final String VERSION = HEADER_PREFIX + "Version";

    /**
     * deployResource: the key of the deployed process definition.
     */
    @Metadata(label = "producer", description = "deployResource: the key of the deployed process definition.",
              javaType = "long")
    public static final String PROCESS_DEFINITION_KEY = HEADER_PREFIX + "ProcessDefinitionKey";

    /**
     * Exchange property set by completeJob/failJob/throwError producers to signal the worker consumer that the job was
     * already handled and auto-complete/auto-fail should be skipped.
     */
    public static final String JOB_HANDLED = "CamundaJobHandled";

    private CamundaConstants() {
    }
}
