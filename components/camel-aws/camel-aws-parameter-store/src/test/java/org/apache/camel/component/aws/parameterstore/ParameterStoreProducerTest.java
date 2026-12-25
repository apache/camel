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
package org.apache.camel.component.aws.parameterstore;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.DeleteParametersRequest;
import software.amazon.awssdk.services.ssm.model.DeleteParametersResponse;
import software.amazon.awssdk.services.ssm.model.GetParametersRequest;
import software.amazon.awssdk.services.ssm.model.GetParametersResponse;
import software.amazon.awssdk.services.ssm.model.ParameterTier;
import software.amazon.awssdk.services.ssm.model.ParameterType;
import software.amazon.awssdk.services.ssm.model.PutParameterRequest;
import software.amazon.awssdk.services.ssm.model.PutParameterResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ParameterStoreProducerTest {

    @Test
    void putParameterHonorsTheValueHeader() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SsmClient client = Mockito.mock(SsmClient.class);
            ArgumentCaptor<PutParameterRequest> captor = ArgumentCaptor.forClass(PutParameterRequest.class);
            when(client.putParameter(captor.capture())).thenReturn(PutParameterResponse.builder().build());

            ParameterStoreConfiguration configuration = new ParameterStoreConfiguration();
            configuration.setSsmClient(client);
            ParameterStoreEndpoint endpoint
                    = new ParameterStoreEndpoint("aws-parameter-store://test", null, configuration);
            endpoint.setCamelContext(context);
            endpoint.start();

            ParameterStoreProducer producer = new ParameterStoreProducer(endpoint);

            Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.OPERATION, ParameterStoreOperations.putParameter);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_NAME, "myParam");
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_VALUE, "valueFromHeader");
            exchange.getIn().setBody("valueFromBody");

            producer.process(exchange);

            // the CamelAwsParameterStoreValue header used to be ignored (the value always came from the body);
            // it must now be honored when present
            assertThat(captor.getValue().value()).isEqualTo("valueFromHeader");
        }
    }

    @Test
    void getParametersTrimsNamesAndDropsEmptyParts() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SsmClient client = Mockito.mock(SsmClient.class);
            ArgumentCaptor<GetParametersRequest> captor = ArgumentCaptor.forClass(GetParametersRequest.class);
            when(client.getParameters(captor.capture())).thenReturn(GetParametersResponse.builder().build());

            ParameterStoreProducer producer = createProducer(context, client);

            Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.OPERATION, ParameterStoreOperations.getParameters);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_NAMES, " /a , /b ,, /c , ");

            producer.process(exchange);

            assertThat(captor.getValue().names()).containsExactly("/a", "/b", "/c");
        }
    }
  
  @Test
   void putParameterIgnoresTheCaseOfTypeAndTier() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SsmClient client = Mockito.mock(SsmClient.class);
            ArgumentCaptor<PutParameterRequest> captor = ArgumentCaptor.forClass(PutParameterRequest.class);
            when(client.putParameter(captor.capture())).thenReturn(PutParameterResponse.builder().build());
            ParameterStoreProducer producer = createProducer(context, client);

            Exchange exchange = putParameterExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_TYPE, "securestring");
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_TIER, "intelligent-tiering");

            producer.process(exchange);

            // ParameterType.fromValue is case-sensitive: "securestring" used to be sent as "null"
            assertThat(captor.getValue().type()).isEqualTo(ParameterType.SECURE_STRING);
            assertThat(captor.getValue().typeAsString()).isEqualTo("SecureString");
            assertThat(captor.getValue().tier()).isEqualTo(ParameterTier.INTELLIGENT_TIERING);
            assertThat(captor.getValue().tierAsString()).isEqualTo("Intelligent-Tiering");
        }
    }

    @Test
    void deleteParametersTrimsNamesAndDropsEmptyParts() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SsmClient client = Mockito.mock(SsmClient.class);
            ArgumentCaptor<DeleteParametersRequest> captor = ArgumentCaptor.forClass(DeleteParametersRequest.class);
            when(client.deleteParameters(captor.capture())).thenReturn(DeleteParametersResponse.builder().build());

            ParameterStoreProducer producer = createProducer(context, client);

            Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.OPERATION, ParameterStoreOperations.deleteParameters);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_NAMES, "/a, /b,");

            producer.process(exchange);

            assertThat(captor.getValue().names()).containsExactly("/a", "/b");
        }
       }
          
       @Test
    void putParameterAcceptsTheSdkEnumsAsTypeAndTier() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SsmClient client = Mockito.mock(SsmClient.class);
            ArgumentCaptor<PutParameterRequest> captor = ArgumentCaptor.forClass(PutParameterRequest.class);
            when(client.putParameter(captor.capture())).thenReturn(PutParameterResponse.builder().build());
            ParameterStoreProducer producer = createProducer(context, client);

            Exchange exchange = putParameterExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_TYPE, ParameterType.STRING_LIST);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_TIER, ParameterTier.ADVANCED);

            producer.process(exchange);

            assertThat(captor.getValue().type()).isEqualTo(ParameterType.STRING_LIST);
            assertThat(captor.getValue().tier()).isEqualTo(ParameterTier.ADVANCED);
        }
    }

    @Test
    void putParameterFailsOnUnknownType() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SsmClient client = Mockito.mock(SsmClient.class);
            ParameterStoreProducer producer = createProducer(context, client);

            Exchange exchange = putParameterExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_TYPE, "Text");

            assertThatThrownBy(() -> producer.process(exchange))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Unknown parameter type Text")
                    .hasMessageContaining(ParameterStoreConstants.PARAMETER_TYPE)
                    .hasMessageContaining("SecureString, String, StringList");
            verify(client, never()).putParameter(any(PutParameterRequest.class));
        }
    }

    @Test
    void putParameterFailsOnUnknownTier() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SsmClient client = Mockito.mock(SsmClient.class);
            ParameterStoreProducer producer = createProducer(context, client);

            Exchange exchange = putParameterExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_TIER, "Premium");

            assertThatThrownBy(() -> producer.process(exchange))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Unknown parameter tier Premium")
                    .hasMessageContaining(ParameterStoreConstants.PARAMETER_TIER)
                    .hasMessageContaining("Advanced, Intelligent-Tiering, Standard");
            verify(client, never()).putParameter(any(PutParameterRequest.class));
        }
    }

    @Test
    void parameterNamesWithOnlyEmptyPartsFails() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SsmClient client = Mockito.mock(SsmClient.class);
            ParameterStoreProducer producer = createProducer(context, client);

            Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.OPERATION, ParameterStoreOperations.getParameters);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_NAMES, " , ,");

            assertThatThrownBy(() -> producer.process(exchange))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Parameter Names must be specified");
            Mockito.verifyNoInteractions(client);
        }
        }
         
        @Test
          void missingOperationFailsWithClearMessage() throws Exception {
            try (DefaultCamelContext context = new DefaultCamelContext()) {
              SsmClient client = Mockito.mock(SsmClient.class);
              ParameterStoreProducer producer = createProducer(context, client);
              
              Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_NAME, "myParam");

            // used to be a NullPointerException from the switch on a null operation
            assertThatThrownBy(() -> producer.process(exchange))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Operation must be specified")
                    .hasMessageContaining(ParameterStoreConstants.OPERATION);
        }
    }

    private static ParameterStoreProducer createProducer(DefaultCamelContext context, SsmClient client) {
        ParameterStoreConfiguration configuration = new ParameterStoreConfiguration();
        configuration.setSsmClient(client);
        ParameterStoreEndpoint endpoint = new ParameterStoreEndpoint("aws-parameter-store://test", null, configuration);
        endpoint.setCamelContext(context);
        endpoint.start();
        return new ParameterStoreProducer(endpoint);
    }

    private static Exchange putParameterExchange(DefaultCamelContext context) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(ParameterStoreConstants.OPERATION, ParameterStoreOperations.putParameter);
        exchange.getIn().setHeader(ParameterStoreConstants.PARAMETER_NAME, "myParam");
        exchange.getIn().setBody("myValue");
        return exchange;
    }
}
