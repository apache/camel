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
package org.apache.camel.component.fhir.api;

import java.util.Map;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IOperationProcessMsg;
import ca.uhn.fhir.rest.gclient.IOperationProcessMsgMode;
import ca.uhn.fhir.rest.gclient.IOperationUnnamed;
import ca.uhn.fhir.rest.gclient.IOperationUntyped;
import ca.uhn.fhir.rest.gclient.IOperationUntypedWithInput;
import org.apache.camel.util.ObjectHelper;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;

/**
 * API to invoke extended FHIR operations, such as $everything, on the server, a resource type or a resource.
 */
public class FhirOperation {

    private final IGenericClient client;

    public FhirOperation(IGenericClient client) {
        this.client = client;
    }

    /**
     * Invokes the operation on the given resource type.
     *
     * @param  resourceType        the resource type, as a class such as org.hl7.fhir.r4.model.Patient
     * @param  name                the name of the operation, such as $everything (the $ is added when missing)
     * @param  parameters          the input parameters, as a Parameters resource of the FHIR version. Required unless
     *                             outputParameterType is set
     * @param  outputParameterType the Parameters class of the FHIR version, such as org.hl7.fhir.r4.model.Parameters,
     *                             to invoke the operation without input parameters. When set, parameters is not used.
     *                             May be null
     * @param  useHttpGet          whether to invoke the operation with HTTP GET, with the parameters in the URL, rather
     *                             than POST
     * @param  returnType          the class of the resource that the operation returns, when it returns a resource
     *                             other than Parameters, such as org.hl7.fhir.r4.model.Bundle for $everything. May be
     *                             null
     * @param  extraParameters     extra settings of the request, as a map from ExtraParameters to their values:
     *                             encodeJson, encodeXml, cacheControlDirective, subsetElements, encodingEnum,
     *                             preferredResponseType, preferredResponseTypes, prettyPrint and summaryEnum. A
     *                             producer also takes each of them from a header named CamelFhir. followed by its name,
     *                             such as CamelFhir.encodeJson. May be null
     * @param  <T>                 extends {@link IBaseParameters}
     * @return                     the {@link IBaseResource}
     */
    public <T extends IBaseParameters> IBaseResource onType(
            Class<IBaseResource> resourceType, String name,
            T parameters, Class<T> outputParameterType, boolean useHttpGet, Class<IBaseResource> returnType,
            Map<ExtraParameters, Object> extraParameters) {
        IOperationUnnamed operationUnnamed = client.operation().onType(resourceType);
        IOperationUntypedWithInput<? extends IBaseResource> operationUntypedWithInput = processNamedOperationParameters(
                name, parameters, outputParameterType, useHttpGet, returnType, extraParameters, operationUnnamed);
        return operationUntypedWithInput.execute();
    }

    /**
     * Invokes the operation on the whole server.
     *
     * @param  name                the name of the operation, such as $everything (the $ is added when missing)
     * @param  parameters          the input parameters, as a Parameters resource of the FHIR version. Required unless
     *                             outputParameterType is set
     * @param  outputParameterType the Parameters class of the FHIR version, such as org.hl7.fhir.r4.model.Parameters,
     *                             to invoke the operation without input parameters. When set, parameters is not used.
     *                             May be null
     * @param  useHttpGet          whether to invoke the operation with HTTP GET, with the parameters in the URL, rather
     *                             than POST
     * @param  returnType          the class of the resource that the operation returns, when it returns a resource
     *                             other than Parameters, such as org.hl7.fhir.r4.model.Bundle for $everything. May be
     *                             null
     * @param  extraParameters     extra settings of the request, as a map from ExtraParameters to their values:
     *                             encodeJson, encodeXml, cacheControlDirective, subsetElements, encodingEnum,
     *                             preferredResponseType, preferredResponseTypes, prettyPrint and summaryEnum. A
     *                             producer also takes each of them from a header named CamelFhir. followed by its name,
     *                             such as CamelFhir.encodeJson. May be null
     * @param  <T>                 extends {@link IBaseParameters}
     * @return                     the {@link IBaseResource}
     */
    public <T extends IBaseParameters> IBaseResource onServer(
            String name, T parameters, Class<T> outputParameterType, boolean useHttpGet, Class<IBaseResource> returnType,
            Map<ExtraParameters, Object> extraParameters) {
        IOperationUnnamed operationUnnamed = client.operation().onServer();
        IOperationUntypedWithInput<? extends IBaseResource> operationUntypedWithInput = processNamedOperationParameters(
                name, parameters, outputParameterType, useHttpGet, returnType, extraParameters, operationUnnamed);
        return operationUntypedWithInput.execute();
    }

    /**
     * Invokes the operation on the given resource.
     *
     * @param  id                       the ID of the resource, with its resource type, such as Patient/123
     * @param  name                     the name of the operation, such as $everything (the $ is added when missing)
     * @param  parameters               the input parameters, as a Parameters resource of the FHIR version. Required
     *                                  unless outputParameterType is set
     * @param  outputParameterType      the Parameters class of the FHIR version, such as
     *                                  org.hl7.fhir.r4.model.Parameters, to invoke the operation without input
     *                                  parameters. When set, parameters is not used. May be null
     * @param  useHttpGet               whether to invoke the operation with HTTP GET, with the parameters in the URL,
     *                                  rather than POST
     * @param  returnType               the class of the resource that the operation returns, when it returns a resource
     *                                  other than Parameters, such as org.hl7.fhir.r4.model.Bundle for $everything. May
     *                                  be null
     * @param  extraParameters          extra settings of the request, as a map from ExtraParameters to their values:
     *                                  encodeJson, encodeXml, cacheControlDirective, subsetElements, encodingEnum,
     *                                  preferredResponseType, preferredResponseTypes, prettyPrint and summaryEnum. A
     *                                  producer also takes each of them from a header named CamelFhir. followed by its
     *                                  name, such as CamelFhir.encodeJson. May be null
     * @param  <T>                      extends {@link IBaseParameters}
     * @throws IllegalArgumentException If <code>theId</code> does not contain at least a resource type and ID
     * @return                          the {@link IBaseResource}
     */
    public <T extends IBaseParameters> IBaseResource onInstance(
            IIdType id, String name, T parameters, Class<T> outputParameterType, boolean useHttpGet,
            Class<IBaseResource> returnType, Map<ExtraParameters, Object> extraParameters) {
        IOperationUnnamed operationUnnamed = client.operation().onInstanceVersion(id);
        IOperationUntypedWithInput<? extends IBaseResource> operationUntypedWithInput = processNamedOperationParameters(
                name, parameters, outputParameterType, useHttpGet, returnType, extraParameters, operationUnnamed);
        return operationUntypedWithInput.execute();
    }

    /**
     * Invokes the operation on the given version of a resource.
     *
     * @param  id                  the ID of the resource, with its resource type and version, such as
     *                             Patient/123/_history/2
     * @param  name                the name of the operation, such as $everything (the $ is added when missing)
     * @param  parameters          the input parameters, as a Parameters resource of the FHIR version. Required unless
     *                             outputParameterType is set
     * @param  outputParameterType the Parameters class of the FHIR version, such as org.hl7.fhir.r4.model.Parameters,
     *                             to invoke the operation without input parameters. When set, parameters is not used.
     *                             May be null
     * @param  useHttpGet          whether to invoke the operation with HTTP GET, with the parameters in the URL, rather
     *                             than POST
     * @param  returnType          the class of the resource that the operation returns, when it returns a resource
     *                             other than Parameters, such as org.hl7.fhir.r4.model.Bundle for $everything. May be
     *                             null
     * @param  extraParameters     extra settings of the request, as a map from ExtraParameters to their values:
     *                             encodeJson, encodeXml, cacheControlDirective, subsetElements, encodingEnum,
     *                             preferredResponseType, preferredResponseTypes, prettyPrint and summaryEnum. A
     *                             producer also takes each of them from a header named CamelFhir. followed by its name,
     *                             such as CamelFhir.encodeJson. May be null
     * @param  <T>                 extends {@link IBaseParameters}
     * @return                     the {@link IBaseResource}
     */
    public <T extends IBaseParameters> IBaseResource onInstanceVersion(
            IIdType id, String name, T parameters, Class<T> outputParameterType, boolean useHttpGet,
            Class<IBaseResource> returnType, Map<ExtraParameters, Object> extraParameters) {
        IOperationUnnamed operationUnnamed = client.operation().onInstanceVersion(id);
        IOperationUntypedWithInput<? extends IBaseResource> operationUntypedWithInput = processNamedOperationParameters(
                name, parameters, outputParameterType, useHttpGet, returnType, extraParameters, operationUnnamed);
        return operationUntypedWithInput.execute();
    }

    /**
     * Sends a message Bundle to the server with the $process-message operation.
     *
     * @param  respondToUri    the URL that the server sends the response to, in the response-url parameter. May be null
     * @param  msgBundle       the message Bundle to send
     * @param  asynchronous    whether to ask the server to process the message asynchronously (the async parameter),
     *                         rather than synchronously
     * @param  responseClass   the Bundle class of the FHIR version to return the response in, such as
     *                         org.hl7.fhir.r4.model.Bundle
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @param  <T>             extends {@link IBaseBundle}
     * @return                 the {@link IBaseBundle}
     */
    public <T extends IBaseBundle> T processMessage(
            String respondToUri, IBaseBundle msgBundle, boolean asynchronous, Class<T> responseClass,
            Map<ExtraParameters, Object> extraParameters) {
        IOperationProcessMsg operationProcessMsg = client.operation().processMessage();

        if (ObjectHelper.isNotEmpty(respondToUri)) {
            operationProcessMsg.setResponseUrlParam(respondToUri);
        }

        IOperationProcessMsgMode<T> operationProcessMsgMode = operationProcessMsg.setMessageBundle(msgBundle);

        if (asynchronous) {
            operationProcessMsgMode.asynchronous(responseClass);
        } else {
            operationProcessMsgMode.synchronous(responseClass);
        }

        ExtraParameters.process(extraParameters, operationProcessMsgMode);
        return operationProcessMsgMode.execute();
    }

    private <T extends IBaseParameters> IOperationUntypedWithInput<? extends IBaseResource> processNamedOperationParameters(
            String name, T parameters, Class<T> outputParameterType,
            boolean useHttpGet, Class<? extends IBaseResource> returnType, Map<ExtraParameters, Object> extraParameters,
            IOperationUnnamed operationUnnamed) {
        IOperationUntyped named = operationUnnamed.named(name);
        IOperationUntypedWithInput<? extends IBaseResource> operationUntypedWithInput;
        if (outputParameterType != null) {
            operationUntypedWithInput = named.withNoParameters(outputParameterType);
        } else {
            operationUntypedWithInput = named.withParameters(parameters);
        }
        if (useHttpGet) {
            operationUntypedWithInput.useHttpGet();
        }
        if (returnType != null) {
            operationUntypedWithInput.returnResourceType(returnType);
        }
        ExtraParameters.process(extraParameters, operationUntypedWithInput);
        return operationUntypedWithInput;
    }
}
