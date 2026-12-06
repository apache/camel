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
import ca.uhn.fhir.rest.gclient.IRead;
import ca.uhn.fhir.rest.gclient.IReadExecutable;
import ca.uhn.fhir.rest.gclient.IReadIfNoneMatch;
import ca.uhn.fhir.rest.gclient.IReadTyped;
import org.apache.camel.component.fhir.api.FhirRead;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FhirReadThrowErrorTest {

    @Mock
    private IGenericClient client;
    @Mock
    private IRead read;
    @Mock
    private IReadTyped<IBaseResource> readTyped;
    @Mock
    private IReadExecutable<IBaseResource> readExecutable;
    @Mock
    private IReadIfNoneMatch<IBaseResource> readIfNoneMatch;
    @Mock
    private IReadExecutable<IBaseResource> readExecutableAfterNoneMatch;

    @SuppressWarnings("unchecked")
    @Test
    void throwErrorFalseDoesNotThrow() {
        Patient patient = new Patient();
        IdType id = new IdType("Patient", "123");

        when(client.read()).thenReturn(read);
        doReturn(readTyped).when(read).resource((Class<IBaseResource>) (Class<?>) Patient.class);
        when(readTyped.withId(id)).thenReturn(readExecutable);
        when(readExecutable.ifVersionMatches("1")).thenReturn(readIfNoneMatch);
        when(readExecutable.execute()).thenReturn(patient);

        FhirRead fhirRead = new FhirRead(client);
        IBaseResource result = fhirRead.resourceById(
                (Class<IBaseResource>) (Class<?>) Patient.class, id, "1",
                null, null, Boolean.FALSE, null);

        assertNotNull(result);
        verify(readIfNoneMatch, never()).throwNotModifiedException();
        verify(readExecutable).execute();
    }

    @SuppressWarnings("unchecked")
    @Test
    void throwErrorTrueThrows() {
        Patient patient = new Patient();
        IdType id = new IdType("Patient", "123");

        when(client.read()).thenReturn(read);
        doReturn(readTyped).when(read).resource((Class<IBaseResource>) (Class<?>) Patient.class);
        when(readTyped.withId(id)).thenReturn(readExecutable);
        when(readExecutable.ifVersionMatches("1")).thenReturn(readIfNoneMatch);
        when(readIfNoneMatch.throwNotModifiedException()).thenReturn(readExecutableAfterNoneMatch);
        when(readExecutableAfterNoneMatch.execute()).thenReturn(patient);

        FhirRead fhirRead = new FhirRead(client);
        IBaseResource result = fhirRead.resourceById(
                (Class<IBaseResource>) (Class<?>) Patient.class, id, "1",
                null, null, Boolean.TRUE, null);

        assertNotNull(result);
        verify(readIfNoneMatch).throwNotModifiedException();
    }
}
