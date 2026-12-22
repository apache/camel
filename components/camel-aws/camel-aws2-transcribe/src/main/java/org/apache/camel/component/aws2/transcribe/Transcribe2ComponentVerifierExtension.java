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

import java.util.Map;

import org.apache.camel.component.extension.verifier.DefaultComponentVerifierExtension;
import org.apache.camel.component.extension.verifier.ResultBuilder;
import org.apache.camel.component.extension.verifier.ResultErrorBuilder;
import org.apache.camel.component.extension.verifier.ResultErrorHelper;
import org.apache.camel.util.ObjectHelper;
import software.amazon.awssdk.services.transcribe.TranscribeClient;

public class Transcribe2ComponentVerifierExtension extends DefaultComponentVerifierExtension {

    public Transcribe2ComponentVerifierExtension() {
        this("aws2-transcribe");
    }

    public Transcribe2ComponentVerifierExtension(String scheme) {
        super(scheme);
    }

    // *********************************
    // Parameters validation
    // *********************************

    @Override
    protected Result verifyParameters(Map<String, Object> parameters) {

        ResultBuilder builder = ResultBuilder.withStatusAndScope(Result.Status.OK, Scope.PARAMETERS);

        // the same combinations as Transcribe2Component.createEndpoint(): the static keys are needed only when no
        // other way to get the credentials (or a client) is configured
        if (!isTrue(parameters, "useDefaultCredentialsProvider")
                && !isTrue(parameters, "useProfileCredentialsProvider")
                && !isTrue(parameters, "useSessionCredentials")
                && ObjectHelper.isEmpty(parameters.get("transcribeClient"))) {
            builder.error(ResultErrorHelper.requiresOption("accessKey", parameters))
                    .error(ResultErrorHelper.requiresOption("secretKey", parameters));
        }

        // Validate using the catalog

        super.verifyParametersAgainstCatalog(builder, parameters);

        return builder.build();
    }

    // *********************************
    // Connectivity validation
    // *********************************

    @Override
    protected Result verifyConnectivity(Map<String, Object> parameters) {
        ResultBuilder builder = ResultBuilder.withStatusAndScope(Result.Status.OK, Scope.CONNECTIVITY);

        try {
            Transcribe2Configuration configuration = setProperties(new Transcribe2Configuration(), parameters);
            // build the client as the endpoint does, so the credentials, proxy and endpoint options are used,
            // and only close a client that is built here
            TranscribeClient client = configuration.getTranscribeClient();
            if (client != null) {
                client.listTranscriptionJobs();
            } else {
                try (TranscribeClient built = Transcribe2ClientFactory.getTranscribeClient(configuration)) {
                    built.listTranscriptionJobs();
                }
            }
        } catch (Exception e) {
            ResultErrorBuilder errorBuilder
                    = ResultErrorBuilder.withCodeAndDescription(VerificationError.StandardCode.AUTHENTICATION, e.getMessage())
                            .detail("transcribe_exception_message", e.getMessage())
                            .detail(VerificationError.ExceptionAttribute.EXCEPTION_CLASS, e.getClass().getName())
                            .detail(VerificationError.ExceptionAttribute.EXCEPTION_INSTANCE, e);

            builder.error(errorBuilder.build());
        }

        return builder.build();
    }

    private boolean isTrue(Map<String, Object> parameters, String key) {
        return getOption(parameters, key, Boolean.class).orElse(Boolean.FALSE);
    }
}
