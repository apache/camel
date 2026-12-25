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
package org.apache.camel.component.aws.secretsmanager;

import java.util.Arrays;
import java.util.List;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.APIErrorType;
import software.amazon.awssdk.services.secretsmanager.model.BatchGetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.BatchGetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.CreateSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.CreateSecretResponse;
import software.amazon.awssdk.services.secretsmanager.model.DeleteSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.DeleteSecretResponse;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.ListSecretsRequest;
import software.amazon.awssdk.services.secretsmanager.model.ListSecretsResponse;
import software.amazon.awssdk.services.secretsmanager.model.PutSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.PutSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.ReplicaRegionType;
import software.amazon.awssdk.services.secretsmanager.model.ReplicateSecretToRegionsRequest;
import software.amazon.awssdk.services.secretsmanager.model.ReplicateSecretToRegionsResponse;
import software.amazon.awssdk.services.secretsmanager.model.SecretValueEntry;
import software.amazon.awssdk.services.secretsmanager.model.UpdateSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.UpdateSecretResponse;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SecretsManagerProducerTest extends CamelTestSupport {

    // bytes that are not valid UTF-8 text
    private static final byte[] BINARY = new byte[] { 0x00, (byte) 0xff, (byte) 0xfe, 0x41 };

    @BindToRegistry("smClient")
    private final SecretsManagerClient client = mock(SecretsManagerClient.class);

    @Test
    public void createSecretWithBinaryPayloadStoresTheBytesOfTheBody() {
        when(client.createSecret(any(CreateSecretRequest.class))).thenReturn(CreateSecretResponse.builder().build());

        template.send("direct:binary", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.createSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_NAME, "test");
            e.getIn().setBody(BINARY);
        });

        ArgumentCaptor<CreateSecretRequest> captor = ArgumentCaptor.forClass(CreateSecretRequest.class);
        verify(client).createSecret(captor.capture());
        assertArrayEquals(BINARY, captor.getValue().secretBinary().asByteArray());
        assertNull(captor.getValue().secretString());
    }

    @Test
    public void createSecretWithBinaryPayloadStoresTheBytesOfATextBody() {
        when(client.createSecret(any(CreateSecretRequest.class))).thenReturn(CreateSecretResponse.builder().build());

        template.send("direct:binary", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.createSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_NAME, "test");
            e.getIn().setBody("test-value-4");
        });

        ArgumentCaptor<CreateSecretRequest> captor = ArgumentCaptor.forClass(CreateSecretRequest.class);
        verify(client).createSecret(captor.capture());
        assertEquals("test-value-4", captor.getValue().secretBinary().asUtf8String());
    }

    @Test
    public void updateSecretWithBinaryPayloadStoresTheBytesOfTheBody() {
        when(client.updateSecret(any(UpdateSecretRequest.class))).thenReturn(UpdateSecretResponse.builder().build());

        template.send("direct:binary", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.updateSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            e.getIn().setBody(BINARY);
        });

        ArgumentCaptor<UpdateSecretRequest> captor = ArgumentCaptor.forClass(UpdateSecretRequest.class);
        verify(client).updateSecret(captor.capture());
        assertArrayEquals(BINARY, captor.getValue().secretBinary().asByteArray());
    }

    @Test
    public void putSecretValueWithBinaryPayloadStoresTheBytesOfTheBody() {
        when(client.putSecretValue(any(PutSecretValueRequest.class))).thenReturn(PutSecretValueResponse.builder().build());

        template.send("direct:binary", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.putSecretValue);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            e.getIn().setBody(BINARY);
        });

        ArgumentCaptor<PutSecretValueRequest> captor = ArgumentCaptor.forClass(PutSecretValueRequest.class);
        verify(client).putSecretValue(captor.capture());
        assertArrayEquals(BINARY, captor.getValue().secretBinary().asByteArray());
    }

    @Test
    public void getSecretOfABinarySecretGivesTheBytes() {
        when(client.getSecretValue(any(GetSecretValueRequest.class))).thenReturn(GetSecretValueResponse.builder()
                .secretBinary(SdkBytes.fromByteArray(BINARY)).versionId("v1").build());

        for (String uri : List.of("direct:text", "direct:binary")) {
            Exchange exchange = template.send(uri, e -> {
                e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.getSecret);
                e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            });

            assertNull(exchange.getException());
            assertArrayEquals(BINARY, exchange.getMessage().getBody(byte[].class));
            assertInstanceOf(byte[].class, exchange.getMessage().getBody());
            assertEquals("v1", exchange.getMessage().getHeader(SecretsManagerConstants.SECRET_VERSION_ID));
        }
    }

    @Test
    public void getSecretOfAStringSecretGivesTheString() {
        when(client.getSecretValue(any(GetSecretValueRequest.class))).thenReturn(GetSecretValueResponse.builder()
                .secretString("value").build());

        for (String uri : List.of("direct:text", "direct:binary")) {
            Exchange exchange = template.send(uri, e -> {
                e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.getSecret);
                e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            });

            assertNull(exchange.getException());
            assertEquals("value", exchange.getMessage().getBody());
        }
    }

    @Test
    public void batchGetSecretGivesWhatEachSecretHas() {
        when(client.batchGetSecretValue(any(BatchGetSecretValueRequest.class))).thenReturn(
                BatchGetSecretValueResponse.builder().secretValues(
                        SecretValueEntry.builder().name("a").secretString("value").build(),
                        SecretValueEntry.builder().name("b").secretBinary(SdkBytes.fromByteArray(BINARY)).versionId("v2")
                                .build())
                        .build());

        for (String uri : List.of("direct:text", "direct:binary")) {
            Exchange exchange = template.send(uri, e -> {
                e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
                e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, "a,b");
            });

            assertNull(exchange.getException());
            List<?> body = exchange.getMessage().getBody(List.class);
            assertEquals(2, body.size());
            assertEquals("value", body.get(0));
            assertArrayEquals(BINARY, (byte[]) body.get(1));
            List<?> versionIds = exchange.getMessage().getHeader(SecretsManagerConstants.SECRET_VERSION_IDS, List.class);
            assertEquals(Arrays.asList(null, "v2"), versionIds);
        }
    }

    @Test
    public void batchGetSecretFailsForTheErrorsOfTheResponse() {
        when(client.batchGetSecretValue(any(BatchGetSecretValueRequest.class))).thenReturn(
                BatchGetSecretValueResponse.builder()
                        .secretValues(SecretValueEntry.builder().name("a").secretString("value").build())
                        .errors(APIErrorType.builder().secretId("b").errorCode("ResourceNotFoundException")
                                .message("Secrets Manager can't find the specified secret.").build())
                        .build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, "a,b");
        });

        assertNotNull(exchange.getException());
        String msg = exchange.getException().getMessage();
        assertTrue(msg.contains("b"), msg);
        assertTrue(msg.contains("ResourceNotFoundException"), msg);
        assertTrue(msg.contains("Secrets Manager can't find the specified secret."), msg);
    }

    @Test
    public void updateSecretWithoutBodyUpdatesOnlyTheDescription() {
        when(client.updateSecret(any(UpdateSecretRequest.class))).thenReturn(UpdateSecretResponse.builder().build());

        for (String uri : List.of("direct:text", "direct:binary")) {
            Exchange exchange = template.send(uri, e -> {
                e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.updateSecret);
                e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
                e.getIn().setHeader(SecretsManagerConstants.SECRET_DESCRIPTION, "new description");
            });
            assertNull(exchange.getException());
        }

        ArgumentCaptor<UpdateSecretRequest> captor = ArgumentCaptor.forClass(UpdateSecretRequest.class);
        verify(client, times(2)).updateSecret(captor.capture());
        for (UpdateSecretRequest request : captor.getAllValues()) {
            assertEquals("new description", request.description());
            assertNull(request.secretString());
            assertNull(request.secretBinary());
        }
    }

    @Test
    public void updateSecretWithoutBodyAndDescriptionFails() {
        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.updateSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
        });

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains(SecretsManagerConstants.SECRET_DESCRIPTION),
                exchange.getException().getMessage());
        verify(client, never()).updateSecret(any(UpdateSecretRequest.class));
    }

    @Test
    public void deleteSecretWithForceDeletionTextTrueDeletesWithoutRecovery() {
        when(client.deleteSecret(any(DeleteSecretRequest.class))).thenReturn(DeleteSecretResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.deleteSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            e.getIn().setHeader(SecretsManagerConstants.SECRET_FORCE_DELETION, "true");
        });

        assertNull(exchange.getException());
        ArgumentCaptor<DeleteSecretRequest> captor = ArgumentCaptor.forClass(DeleteSecretRequest.class);
        verify(client).deleteSecret(captor.capture());
        assertEquals(Boolean.TRUE, captor.getValue().forceDeleteWithoutRecovery());
    }

    @Test
    public void deleteSecretWithANonBooleanForceDeletionHeaderFailsWithAClearMessage() {
        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.deleteSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            e.getIn().setHeader(SecretsManagerConstants.SECRET_FORCE_DELETION, "yes");
        });

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        String msg = exchange.getException().getMessage();
        assertTrue(msg.contains(SecretsManagerConstants.SECRET_FORCE_DELETION), msg);
        assertTrue(msg.contains("yes"), msg);
        verify(client, never()).deleteSecret(any(DeleteSecretRequest.class));
    }

    @Test
    public void batchGetSecretTrimsTheSecretIdsAndSkipsEmptyOnes() {
        when(client.batchGetSecretValue(any(BatchGetSecretValueRequest.class)))
                .thenReturn(BatchGetSecretValueResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, " a, b ,,");
        });

        assertNull(exchange.getException());
        ArgumentCaptor<BatchGetSecretValueRequest> captor = ArgumentCaptor.forClass(BatchGetSecretValueRequest.class);
        verify(client).batchGetSecretValue(captor.capture());
        assertEquals(List.of("a", "b"), captor.getValue().secretIdList());
    }

    @Test
    public void batchGetSecretWithOnlyCommasSaysTheSecretIdsAreMissing() {
        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, " , ");
        });

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertEquals("Secret Ids must be specified", exchange.getException().getMessage());
        verify(client, never()).batchGetSecretValue(any(BatchGetSecretValueRequest.class));
    }

    @Test
    public void batchGetSecretAcceptsAListOfSecretIds() {
        when(client.batchGetSecretValue(any(BatchGetSecretValueRequest.class)))
                .thenReturn(BatchGetSecretValueResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, List.of("a", "b"));
        });

        assertNull(exchange.getException());
        ArgumentCaptor<BatchGetSecretValueRequest> captor = ArgumentCaptor.forClass(BatchGetSecretValueRequest.class);
        verify(client).batchGetSecretValue(captor.capture());
        assertEquals(List.of("a", "b"), captor.getValue().secretIdList());
    }

    @Test
    public void batchGetSecretAcceptsAnArrayOfSecretIds() {
        when(client.batchGetSecretValue(any(BatchGetSecretValueRequest.class)))
                .thenReturn(BatchGetSecretValueResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, new String[] { "a", "b" });
        });

        assertNull(exchange.getException());
        ArgumentCaptor<BatchGetSecretValueRequest> captor = ArgumentCaptor.forClass(BatchGetSecretValueRequest.class);
        verify(client).batchGetSecretValue(captor.capture());
        assertEquals(List.of("a", "b"), captor.getValue().secretIdList());
    }

    @Test
    public void batchGetSecretTrimsListElementsAndSkipsNullAndBlankOnes() {
        when(client.batchGetSecretValue(any(BatchGetSecretValueRequest.class)))
                .thenReturn(BatchGetSecretValueResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, Arrays.asList(" a ", null, " "));
        });

        assertNull(exchange.getException());
        ArgumentCaptor<BatchGetSecretValueRequest> captor = ArgumentCaptor.forClass(BatchGetSecretValueRequest.class);
        verify(client).batchGetSecretValue(captor.capture());
        assertEquals(List.of("a"), captor.getValue().secretIdList());
    }

    @Test
    public void batchGetSecretKeepsDuplicateSecretIdsOfAList() {
        when(client.batchGetSecretValue(any(BatchGetSecretValueRequest.class)))
                .thenReturn(BatchGetSecretValueResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, List.of("a", "a"));
        });

        assertNull(exchange.getException());
        ArgumentCaptor<BatchGetSecretValueRequest> captor = ArgumentCaptor.forClass(BatchGetSecretValueRequest.class);
        verify(client).batchGetSecretValue(captor.capture());
        assertEquals(List.of("a", "a"), captor.getValue().secretIdList());
    }

    @Test
    public void batchGetSecretWithAnEmptyListSaysTheSecretIdsAreMissing() {
        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, List.of());
        });

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertEquals("Secret Ids must be specified", exchange.getException().getMessage());
        verify(client, never()).batchGetSecretValue(any(BatchGetSecretValueRequest.class));
    }

    @Test
    public void batchGetSecretWithOnlyNullAndBlankListElementsSaysTheSecretIdsAreMissing() {
        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, Arrays.asList(null, " "));
        });

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertEquals("Secret Ids must be specified", exchange.getException().getMessage());
        verify(client, never()).batchGetSecretValue(any(BatchGetSecretValueRequest.class));
    }

    @Test
    public void batchGetSecretAcceptsTheSecretIdsAsBytes() {
        when(client.batchGetSecretValue(any(BatchGetSecretValueRequest.class)))
                .thenReturn(BatchGetSecretValueResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, "a, b".getBytes());
        });

        assertNull(exchange.getException());
        ArgumentCaptor<BatchGetSecretValueRequest> captor = ArgumentCaptor.forClass(BatchGetSecretValueRequest.class);
        verify(client).batchGetSecretValue(captor.capture());
        assertEquals(List.of("a", "b"), captor.getValue().secretIdList());
    }

    @Test
    public void batchGetSecretWithANestedListOfSecretIdsFailsWithAClearMessage() {
        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.batchGetSecret);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_IDS, List.of(List.of("a")));
        });

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        String msg = exchange.getException().getMessage();
        assertTrue(msg.contains(SecretsManagerConstants.SECRET_IDS), msg);
        verify(client, never()).batchGetSecretValue(any(BatchGetSecretValueRequest.class));
    }

    @Test
    public void replicateSecretToRegionsTrimsTheRegionsAndSkipsEmptyOnes() {
        when(client.replicateSecretToRegions(any(ReplicateSecretToRegionsRequest.class)))
                .thenReturn(ReplicateSecretToRegionsResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.replicateSecretToRegions);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            e.getIn().setHeader(SecretsManagerConstants.SECRET_REPLICATION_REGIONS, "eu-west-1, us-east-1 ,");
        });

        assertNull(exchange.getException());
        ArgumentCaptor<ReplicateSecretToRegionsRequest> captor
                = ArgumentCaptor.forClass(ReplicateSecretToRegionsRequest.class);
        verify(client).replicateSecretToRegions(captor.capture());
        assertEquals(List.of("eu-west-1", "us-east-1"),
                captor.getValue().addReplicaRegions().stream().map(ReplicaRegionType::region).toList());
    }

    @Test
    public void replicateSecretToRegionsAcceptsAListOfRegions() {
        when(client.replicateSecretToRegions(any(ReplicateSecretToRegionsRequest.class)))
                .thenReturn(ReplicateSecretToRegionsResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.replicateSecretToRegions);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            e.getIn().setHeader(SecretsManagerConstants.SECRET_REPLICATION_REGIONS,
                    List.of("eu-west-1", "us-east-1"));
        });

        assertNull(exchange.getException());
        ArgumentCaptor<ReplicateSecretToRegionsRequest> captor
                = ArgumentCaptor.forClass(ReplicateSecretToRegionsRequest.class);
        verify(client).replicateSecretToRegions(captor.capture());
        assertEquals(List.of("eu-west-1", "us-east-1"),
                captor.getValue().addReplicaRegions().stream().map(ReplicaRegionType::region).toList());
    }

    @Test
    public void replicateSecretToRegionsAcceptsTheRegionsAsBytes() {
        when(client.replicateSecretToRegions(any(ReplicateSecretToRegionsRequest.class)))
                .thenReturn(ReplicateSecretToRegionsResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.replicateSecretToRegions);
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
            e.getIn().setHeader(SecretsManagerConstants.SECRET_REPLICATION_REGIONS,
                    "eu-west-1, us-east-1".getBytes());
        });

        assertNull(exchange.getException());
        ArgumentCaptor<ReplicateSecretToRegionsRequest> captor
                = ArgumentCaptor.forClass(ReplicateSecretToRegionsRequest.class);
        verify(client).replicateSecretToRegions(captor.capture());
        assertEquals(List.of("eu-west-1", "us-east-1"),
                captor.getValue().addReplicaRegions().stream().map(ReplicaRegionType::region).toList());
    }

    @Test
    public void listSecretsReadsAndSetsTheNextToken() {
        when(client.listSecrets(any(ListSecretsRequest.class)))
                .thenReturn(ListSecretsResponse.builder().nextToken("page-3").build())
                .thenReturn(ListSecretsResponse.builder().build());

        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.listSecrets);
            e.getIn().setHeader(SecretsManagerConstants.NEXT_TOKEN, "page-2");
        });
        assertNull(exchange.getException());
        assertEquals("page-3", exchange.getMessage().getHeader(SecretsManagerConstants.NEXT_TOKEN));
        assertEquals(Boolean.TRUE, exchange.getMessage().getHeader(SecretsManagerConstants.IS_TRUNCATED));

        // the last page has no next token
        exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.OPERATION, SecretsManagerOperations.listSecrets);
            e.getIn().setHeader(SecretsManagerConstants.NEXT_TOKEN, "page-3");
        });
        assertNull(exchange.getException());
        assertNull(exchange.getMessage().getHeader(SecretsManagerConstants.NEXT_TOKEN));
        assertFalse(exchange.getMessage().getHeader(SecretsManagerConstants.IS_TRUNCATED, Boolean.class));

        ArgumentCaptor<ListSecretsRequest> captor = ArgumentCaptor.forClass(ListSecretsRequest.class);
        verify(client, times(2)).listSecrets(captor.capture());
        assertEquals("page-2", captor.getAllValues().get(0).nextToken());
        assertEquals("page-3", captor.getAllValues().get(1).nextToken());
    }

    @Test
    public void noOperationSaysTheOperationIsMissing() {
        Exchange exchange = template.send("direct:text", e -> {
            e.getIn().setHeader(SecretsManagerConstants.SECRET_ID, "test");
        });

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().startsWith("Operation must be specified"),
                exchange.getException().getMessage());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:text").to("aws-secrets-manager://test?secretsManagerClient=#smClient");
                from("direct:binary").to("aws-secrets-manager://test?secretsManagerClient=#smClient&binaryPayload=true");
            }
        };
    }
}
