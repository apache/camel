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
import org.apache.camel.component.fhir.api.FhirOperation;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Parameters;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FhirOperationOnInstanceTest {

    @Mock
    private IGenericClient client;
    @Mock
    private IOperation operation;
    @Mock
    private IOperationUnnamed operationUnnamed;
    @Mock
    private IOperationUntyped operationUntyped;
    @Mock
    private IOperationUntypedWithInput<IBaseResource> operationUntypedWithInput;

    @Test
    void onInstanceCallsOnInstanceNotOnInstanceVersion() {
        IdType id = new IdType("Patient", "123", "2");
        when(client.operation()).thenReturn(operation);
        when(operation.onInstance(id)).thenReturn(operationUnnamed);
        when(operationUnnamed.named(anyString())).thenReturn(operationUntyped);
        doReturn(operationUntypedWithInput).when(operationUntyped).withNoParameters(any());
        when(operationUntypedWithInput.execute()).thenReturn(new Parameters());

        FhirOperation fhirOperation = new FhirOperation(client);
        fhirOperation.onInstance(id, "everything", null, Parameters.class, false, null, null);

        verify(operation).onInstance(id);
        verify(operation, never()).onInstanceVersion(any());
    }

    @Test
    void onInstanceVersionCallsOnInstanceVersion() {
        IdType id = new IdType("Patient", "123", "2");
        when(client.operation()).thenReturn(operation);
        when(operation.onInstanceVersion(id)).thenReturn(operationUnnamed);
        when(operationUnnamed.named(anyString())).thenReturn(operationUntyped);
        doReturn(operationUntypedWithInput).when(operationUntyped).withNoParameters(any());
        when(operationUntypedWithInput.execute()).thenReturn(new Parameters());

        FhirOperation fhirOperation = new FhirOperation(client);
        fhirOperation.onInstanceVersion(id, "everything", null, Parameters.class, false, null, null);

        verify(operation).onInstanceVersion(id);
    }
}
