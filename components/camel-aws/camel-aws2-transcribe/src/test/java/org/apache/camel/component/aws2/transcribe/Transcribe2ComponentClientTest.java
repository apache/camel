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

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.transcribe.TranscribeClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class Transcribe2ComponentClientTest {

    @Test
    public void stopDoesNotCloseTheClientOfTheComponentConfiguration() throws Exception {
        TranscribeClient client = mock(TranscribeClient.class);
        try (CamelContext context = new DefaultCamelContext()) {
            Transcribe2Component component = context.getComponent("aws2-transcribe", Transcribe2Component.class);
            component.getConfiguration().setTranscribeClient(client);
            Transcribe2Endpoint endpoint = context.getEndpoint("aws2-transcribe://label?operation=listVocabularies",
                    Transcribe2Endpoint.class);
            context.start();
            assertThat(endpoint.getTranscribeClient()).isSameAs(client);

            context.stop();
        }

        verify(client, never()).close();
    }
}
