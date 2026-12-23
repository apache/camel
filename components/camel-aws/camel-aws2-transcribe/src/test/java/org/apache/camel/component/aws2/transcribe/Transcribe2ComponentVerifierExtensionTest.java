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
package org.apache.camel.component.aws2.transcribe;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.apache.camel.component.extension.ComponentVerifierExtension;
import org.apache.camel.component.extension.ComponentVerifierExtension.Result;
import org.apache.camel.component.extension.ComponentVerifierExtension.Scope;
import org.apache.camel.component.extension.ComponentVerifierExtension.VerificationError;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.transcribe.TranscribeClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class Transcribe2ComponentVerifierExtensionTest extends CamelTestSupport {

    private ComponentVerifierExtension verifier() {
        return context.getComponent("aws2-transcribe", Transcribe2Component.class)
                .getExtension(ComponentVerifierExtension.class).orElseThrow();
    }

    private static Map<String, Object> parameters() {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("label", "transcribe");
        parameters.put("operation", "listVocabularies");
        return parameters;
    }

    @Test
    public void staticKeysAreRequiredWithoutAnotherCredentialsOption() {
        Map<String, Object> parameters = parameters();

        Result result = verifier().verify(Scope.PARAMETERS, parameters);

        assertThat(result.getStatus()).isEqualTo(Result.Status.ERROR);
        assertThat(result.getErrors())
                .extracting(e -> e.getParameterKeys())
                .contains(Set.of("accessKey"), Set.of("secretKey"));
    }

    @Test
    public void defaultCredentialsProviderNeedsNoKeysAndNoRegion() {
        Map<String, Object> parameters = parameters();
        parameters.put("useDefaultCredentialsProvider", "true");

        Result result = verifier().verify(Scope.PARAMETERS, parameters);

        assertThat(result.getErrors()).isEmpty();
        assertThat(result.getStatus()).isEqualTo(Result.Status.OK);
    }

    @Test
    public void profileAndSessionCredentialsNeedNoStaticKeys() {
        Map<String, Object> profile = parameters();
        profile.put("useProfileCredentialsProvider", true);
        Map<String, Object> session = parameters();
        session.put("useSessionCredentials", "true");

        assertThat(verifier().verify(Scope.PARAMETERS, profile).getErrors()).isEmpty();
        assertThat(verifier().verify(Scope.PARAMETERS, session).getErrors()).isEmpty();
    }

    @Test
    public void customClientNeedsNoKeys() {
        Map<String, Object> parameters = parameters();
        parameters.put("transcribeClient", mock(TranscribeClient.class));

        Result result = verifier().verify(Scope.PARAMETERS, parameters);

        assertThat(result.getErrors()).isEmpty();
    }

    @Test
    public void operationIsRequired() {
        Map<String, Object> parameters = parameters();
        parameters.remove("operation");
        parameters.put("useDefaultCredentialsProvider", "true");

        Result result = verifier().verify(Scope.PARAMETERS, parameters);

        assertThat(result.getErrors())
                .anySatisfy(e -> {
                    assertThat(e.getCode()).isEqualTo(VerificationError.StandardCode.MISSING_PARAMETER);
                    assertThat(e.getParameterKeys()).containsExactly("operation");
                });
    }

    @Test
    public void connectivityUsesTheCustomClientAndDoesNotCloseIt() {
        TranscribeClient client = mock(TranscribeClient.class);
        Map<String, Object> parameters = parameters();
        parameters.put("transcribeClient", client);

        Result result = verifier().verify(Scope.CONNECTIVITY, parameters);

        assertThat(result.getErrors()).isEmpty();
        assertThat(result.getStatus()).isEqualTo(Result.Status.OK);
        verify(client).listTranscriptionJobs();
        verify(client, never()).close();
    }
}
