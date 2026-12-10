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
package org.apache.camel.component.fhir;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IOperation;
import ca.uhn.fhir.rest.gclient.IOperationUnnamed;
import ca.uhn.fhir.rest.gclient.IOperationUntyped;
import ca.uhn.fhir.rest.gclient.IOperationUntypedWithInput;
import ca.uhn.fhir.rest.gclient.IRead;
import ca.uhn.fhir.rest.gclient.IReadExecutable;
import ca.uhn.fhir.rest.gclient.IReadIfNoneMatch;
import ca.uhn.fhir.rest.gclient.IReadTyped;
import org.apache.camel.component.fhir.api.FhirOperation;
import org.apache.camel.component.fhir.api.FhirRead;
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Mockito unit tests for CAMEL-27969 bug fixes in the FHIR API classes.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
public class FhirBugFixesTest {

    @Mock
    private IGenericClient client;

    @Mock
    private IRead readFluent;

    @Mock
    private IReadTyped<IBaseResource> readTyped;

    @Mock
    private IReadExecutable<IBaseResource> readExecutable;

    @Mock
    private IReadIfNoneMatch<IBaseResource> readIfNoneMatch;

    /**
     * CAMEL-27969 Bug 2: throwError=false must NOT call throwNotModifiedException(). Before the fix, the null-check
     * {@code throwError != null} evaluated to true even when throwError was Boolean.FALSE, so the exception was always
     * thrown.
     */
    @Test
    public void testThrowErrorFalseDoesNotThrow() {
        when(client.read()).thenReturn(readFluent);
        when(readFluent.resource(any(Class.class))).thenReturn(readTyped);
        when(readTyped.withId(any(IdType.class))).thenReturn(readExecutable);
        when(readExecutable.ifVersionMatches("1")).thenReturn(readIfNoneMatch);
        // returnNull().execute() returns null — simulate version-matched response
        when(readIfNoneMatch.returnNull()).thenReturn(readExecutable);
        when(readExecutable.execute()).thenReturn(null);

        FhirRead fhirRead = new FhirRead(client);
        IdType id = new IdType("Patient/123/_history/1");

        // throwError=false: must NOT invoke throwNotModifiedException()
        fhirRead.resourceById(
                (Class<IBaseResource>) (Class<?>) Patient.class,
                id,
                "1",          // ifVersionMatches
                Boolean.TRUE, // returnNull = true
                null,         // returnResource
                Boolean.FALSE, // throwError = false — the bug: was treated as true
                null);

        verify(readIfNoneMatch, never()).throwNotModifiedException();
    }

    /**
     * CAMEL-27969 Bug 1: onInstance must call client.operation().onInstance(id), NOT onInstanceVersion(id), so the
     * version is stripped from the resource URL before the operation is invoked on the server.
     */
    @Test
    public void testOnInstanceUsesOnInstanceNotOnInstanceVersion() {
        IOperation operationFluent = mock(IOperation.class);
        IOperationUnnamed operationUnnamed = mock(IOperationUnnamed.class);
        IOperationUntyped operationUntyped = mock(IOperationUntyped.class);
        IOperationUntypedWithInput<IBaseResource> operationUntypedWithInput = mock(IOperationUntypedWithInput.class);

        when(client.operation()).thenReturn(operationFluent);
        when(operationFluent.onInstance(any(org.hl7.fhir.instance.model.api.IIdType.class)))
                .thenReturn(operationUnnamed);
        when(operationUnnamed.named(any())).thenReturn(operationUntyped);
        when(operationUntyped.withNoParameters(any())).thenReturn(operationUntypedWithInput);
        when(operationUntypedWithInput.useHttpGet()).thenReturn(operationUntypedWithInput);
        when(operationUntypedWithInput.execute()).thenReturn(new Parameters());

        FhirOperation fhirOperation = new FhirOperation(client);
        IdType versionedId = new IdType("Patient", "123", "1");

        fhirOperation.onInstance(
                versionedId,
                "everything",
                null,                                                        // parameters
                (Class<IBaseParameters>) (Class<?>) Parameters.class,       // outputParameterType
                true,                                                        // useHttpGet
                null,                                                        // returnType
                null);                                                       // extraParameters

        // Must call onInstance (strips version), never onInstanceVersion (keeps version)
        verify(operationFluent).onInstance(versionedId);
        verify(operationFluent, never()).onInstanceVersion(any());
    }
}
