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
package org.apache.camel.component.google.speechtotext.unit;

import com.google.api.gax.core.NoCredentialsProvider;
import com.google.cloud.speech.v1.SpeechClient;
import com.google.cloud.speech.v1.SpeechSettings;
import org.apache.camel.component.google.speechtotext.GoogleCloudSpeechToTextComponent;
import org.apache.camel.component.google.speechtotext.GoogleCloudSpeechToTextEndpoint;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GoogleCloudSpeechToTextComponentTest extends CamelTestSupport {

    @Test
    public void testCreateEndpoint() throws Exception {
        GoogleCloudSpeechToTextComponent component
                = context.getComponent("google-speech-to-text", GoogleCloudSpeechToTextComponent.class);
        assertNotNull(component);

        GoogleCloudSpeechToTextEndpoint endpoint = (GoogleCloudSpeechToTextEndpoint) component
                .createEndpoint("google-speech-to-text:recognize?serviceAccountKey=test.json");
        assertNotNull(endpoint);
        assertNotNull(endpoint.getConfiguration());
        assertEquals("recognize", endpoint.getConfiguration().getOperation());
    }

    @Test
    public void testCreateEndpointWithoutOperation() {
        GoogleCloudSpeechToTextComponent component
                = context.getComponent("google-speech-to-text", GoogleCloudSpeechToTextComponent.class);
        assertNotNull(component);

        assertThrows(IllegalArgumentException.class,
                () -> component.createEndpoint("google-speech-to-text:?serviceAccountKey=test.json"));
    }

    @Test
    public void testComponentOptions() throws Exception {
        GoogleCloudSpeechToTextComponent component
                = context.getComponent("google-speech-to-text", GoogleCloudSpeechToTextComponent.class);

        // bind with the generated configurer only, as camel.component.google-speech-to-text.xxx properties do
        PropertyBindingSupport.build().withCamelContext(context).withTarget(component).withMandatory(true)
                .withReflection(false).withConfigurer(component.getComponentPropertyConfigurer())
                .withProperty("serviceAccountKey", "file:my-key.json")
                .withProperty("encoding", "FLAC")
                .withProperty("languageCode", "fr-FR")
                .withProperty("sampleRateHertz", "16000")
                .bind();

        GoogleCloudSpeechToTextEndpoint endpoint = (GoogleCloudSpeechToTextEndpoint) component
                .createEndpoint("google-speech-to-text:recognize?languageCode=de-DE");
        assertEquals("file:my-key.json", endpoint.getConfiguration().getServiceAccountKey());
        assertEquals("FLAC", endpoint.getConfiguration().getEncoding());
        assertEquals(16000, endpoint.getConfiguration().getSampleRateHertz());
        // the endpoint option wins over the component option, without changing the component
        assertEquals("de-DE", endpoint.getConfiguration().getLanguageCode());
        assertEquals("fr-FR", component.getConfiguration().getLanguageCode());
    }

    @Test
    public void testUnknownOperationFailsAtStart() throws Exception {
        GoogleCloudSpeechToTextEndpoint endpoint = (GoogleCloudSpeechToTextEndpoint) context
                .getComponent("google-speech-to-text", GoogleCloudSpeechToTextComponent.class)
                .createEndpoint("google-speech-to-text:recognise");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::start);
        assertTrue(e.getMessage().contains("Unknown operation: recognise"), e.getMessage());
    }

    @Test
    public void testUnknownEncodingFailsAtStart() throws Exception {
        GoogleCloudSpeechToTextEndpoint endpoint = (GoogleCloudSpeechToTextEndpoint) context
                .getComponent("google-speech-to-text", GoogleCloudSpeechToTextComponent.class)
                .createEndpoint("google-speech-to-text:recognize?encoding=LINEAR");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::start);
        assertTrue(e.getMessage().contains("Unknown encoding: LINEAR"), e.getMessage());

        endpoint = (GoogleCloudSpeechToTextEndpoint) context
                .getComponent("google-speech-to-text", GoogleCloudSpeechToTextComponent.class)
                .createEndpoint("google-speech-to-text:recognize?encoding=UNRECOGNIZED");
        e = assertThrows(IllegalArgumentException.class, endpoint::start);
        assertTrue(e.getMessage().contains("Unknown encoding: UNRECOGNIZED"), e.getMessage());
    }

    @Test
    public void testPojoRequestIgnoresOperationAndEncoding() throws Exception {
        SpeechSettings settings = SpeechSettings.newBuilder().setCredentialsProvider(NoCredentialsProvider.create()).build();
        try (SpeechClient client = SpeechClient.create(settings)) {
            context.getRegistry().bind("myClient", client);
            GoogleCloudSpeechToTextEndpoint endpoint = (GoogleCloudSpeechToTextEndpoint) context
                    .getComponent("google-speech-to-text", GoogleCloudSpeechToTextComponent.class)
                    .createEndpoint("google-speech-to-text:recognise?encoding=LINEAR&pojoRequest=true&client=#myClient");

            endpoint.start();
            try {
                assertSame(client, endpoint.getClient());
            } finally {
                endpoint.stop();
            }
        }
    }
}
