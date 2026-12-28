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
package org.apache.camel.component.aws2.kms;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kms.model.CreateKeyResponse;
import software.amazon.awssdk.services.kms.model.DecryptResponse;
import software.amazon.awssdk.services.kms.model.DescribeKeyResponse;
import software.amazon.awssdk.services.kms.model.EncryptRequest;
import software.amazon.awssdk.services.kms.model.EncryptResponse;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyResponse;
import software.amazon.awssdk.services.kms.model.ListKeysRequest;
import software.amazon.awssdk.services.kms.model.ListKeysResponse;
import software.amazon.awssdk.services.kms.model.ScheduleKeyDeletionResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class KMSProducerTest extends CamelTestSupport {

    @BindToRegistry("amazonKmsClient")
    AmazonKMSClientMock clientMock = new AmazonKMSClientMock();

    @EndpointInject("mock:result")
    private MockEndpoint mock;

    @Test
    public void kmsListBrokersTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:listKeys", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.listKeys);
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        ListKeysResponse resultGet = (ListKeysResponse) exchange.getIn().getBody();
        assertEquals(1, resultGet.keys().size());
        assertEquals("keyId", resultGet.keys().get(0).keyId());
        assertEquals(false, exchange.getIn().getHeader(KMS2Constants.IS_TRUNCATED));
    }

    @Test
    public void kmsListKeysPojoTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:listKeysPojo", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.listKeys);
                exchange.getIn().setBody(ListKeysRequest.builder().limit(10).build());
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        ListKeysResponse resultGet = (ListKeysResponse) exchange.getIn().getBody();
        assertEquals(1, resultGet.keys().size());
        assertEquals("keyId", resultGet.keys().get(0).keyId());
    }

    @Test
    public void kmsCreateKeyTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:createKey", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.createKey);
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        CreateKeyResponse resultGet = (CreateKeyResponse) exchange.getIn().getBody();
        assertEquals("test", resultGet.keyMetadata().keyId());
        assertEquals(true, resultGet.keyMetadata().enabled());
    }

    @Test
    public void kmsDisableKeyTest() throws Exception {

        mock.expectedMessageCount(1);
        template.request("direct:disableKey", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.disableKey);
                exchange.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            }
        });

        MockEndpoint.assertIsSatisfied(context);

    }

    @Test
    public void kmsEnableKeyTest() throws Exception {

        mock.expectedMessageCount(1);
        template.request("direct:enableKey", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.enableKey);
                exchange.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            }
        });

        MockEndpoint.assertIsSatisfied(context);

    }

    @Test
    public void kmsScheduleKeyDeletionTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:scheduleDelete", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.scheduleKeyDeletion);
                exchange.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        ScheduleKeyDeletionResponse resultGet = (ScheduleKeyDeletionResponse) exchange.getIn().getBody();
        assertEquals("test", resultGet.keyId());
    }

    @Test
    public void kmsDescribeKeyTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:describeKey", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.describeKey);
                exchange.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        DescribeKeyResponse resultGet = exchange.getIn().getBody(DescribeKeyResponse.class);
        assertEquals("test", resultGet.keyMetadata().keyId());
        assertEquals("MyCamelKey", resultGet.keyMetadata().description());
        assertFalse(resultGet.keyMetadata().enabled());
    }

    @Test
    public void kmsPojoRequestEmptyBodyTest() {
        Exchange exchange = template.request("direct:listKeysPojo", e -> e.getIn().setBody(""));

        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        String msg = exchange.getException().getMessage();
        assertTrue(msg.contains("empty") && msg.contains(ListKeysRequest.class.getName()), msg);
    }

    @Test
    public void kmsEncryptHeaderOperationTest() throws Exception {
        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.encrypt);
            e.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            e.getIn().setHeader(KMS2Constants.ENCRYPTION_CONTEXT, Map.of("app", "camel"));
            e.getIn().setBody("secret".getBytes(StandardCharsets.UTF_8));
        });
        MockEndpoint.assertIsSatisfied(context);
        EncryptResponse result = exchange.getIn().getBody(EncryptResponse.class);
        assertEquals("cipher:secret", result.ciphertextBlob().asUtf8String());
        assertEquals("test", exchange.getIn().getHeader(KMS2Constants.KEY_ID));
        assertEquals(Map.of("app", "camel"), clientMock.lastEncryptRequest.encryptionContext());
    }

    @Test
    public void kmsDecryptTest() throws Exception {
        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.decrypt);
            e.getIn().setBody("cipher:secret".getBytes(StandardCharsets.UTF_8));
        });
        MockEndpoint.assertIsSatisfied(context);
        DecryptResponse result = exchange.getIn().getBody(DecryptResponse.class);
        assertEquals("secret", result.plaintext().asUtf8String());
        assertEquals("test", exchange.getIn().getHeader(KMS2Constants.KEY_ID));
    }

    @Test
    public void kmsGenerateDataKeyTest() throws Exception {
        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.generateDataKey);
            e.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            e.getIn().setHeader(KMS2Constants.DATA_KEY_SPEC, "AES_256");
        });
        MockEndpoint.assertIsSatisfied(context);
        GenerateDataKeyResponse result = exchange.getIn().getBody(GenerateDataKeyResponse.class);
        assertEquals("data-key", result.plaintext().asUtf8String());
        assertEquals("AES_256", clientMock.lastGenerateDataKeyRequest.keySpecAsString());
    }

    @Test
    public void kmsEncryptPojoTest() throws Exception {
        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:encryptPojo", e -> e.getIn().setBody(EncryptRequest.builder()
                .keyId("test").plaintext(SdkBytes.fromUtf8String("pojo")).build()));
        MockEndpoint.assertIsSatisfied(context);
        assertEquals("cipher:pojo", exchange.getIn().getBody(EncryptResponse.class).ciphertextBlob().asUtf8String());
    }

    @Test
    public void kmsEncryptMissingKeyIdTest() {
        Exchange exchange = template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.encrypt);
            e.getIn().setBody("secret".getBytes(StandardCharsets.UTF_8));
        });
        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertEquals(KMS2Producer.MISSING_KEY_ID, exchange.getException().getMessage());
    }

    @Test
    public void kmsNoOperationTest() {
        Exchange exchange = template.request("direct:headerOperation", e -> e.getIn().setBody("x"));
        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertEquals("Operation must be specified", exchange.getException().getMessage());
    }

    @Test
    public void kmsEncryptEmptyBodyTest() {
        Exchange exchange = template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.encrypt);
            e.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            e.getIn().setBody(new byte[0]);
        });
        assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().contains("plaintext"), exchange.getException().getMessage());
    }

    @Test
    public void kmsDecryptHeadersTest() throws Exception {
        mock.expectedMessageCount(1);
        template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.decrypt);
            e.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            e.getIn().setHeader(KMS2Constants.ENCRYPTION_CONTEXT, Map.of("app", "camel"));
            e.getIn().setHeader(KMS2Constants.ENCRYPTION_ALGORITHM, "SYMMETRIC_DEFAULT");
            e.getIn().setHeader(KMS2Constants.GRANT_TOKENS, List.of("token1"));
            e.getIn().setBody("cipher:secret".getBytes(StandardCharsets.UTF_8));
        });
        MockEndpoint.assertIsSatisfied(context);
        assertEquals(Map.of("app", "camel"), clientMock.lastDecryptRequest.encryptionContext());
        assertEquals("SYMMETRIC_DEFAULT", clientMock.lastDecryptRequest.encryptionAlgorithmAsString());
        assertEquals(List.of("token1"), clientMock.lastDecryptRequest.grantTokens());
    }

    @Test
    public void kmsGenerateDataKeyDefaultsAndHeadersTest() throws Exception {
        mock.expectedMessageCount(1);
        template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.generateDataKey);
            e.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            e.getIn().setHeader(KMS2Constants.GRANT_TOKENS, List.of("token1"));
        });
        MockEndpoint.assertIsSatisfied(context);
        assertEquals("AES_256", clientMock.lastGenerateDataKeyRequest.keySpecAsString());
        assertEquals(List.of("token1"), clientMock.lastGenerateDataKeyRequest.grantTokens());
    }

    @Test
    public void kmsGenerateDataKeyNumberOfBytesTest() throws Exception {
        mock.expectedMessageCount(1);
        template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.generateDataKey);
            e.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            e.getIn().setHeader(KMS2Constants.NUMBER_OF_BYTES, 32);
        });
        MockEndpoint.assertIsSatisfied(context);
        assertEquals(32, clientMock.lastGenerateDataKeyRequest.numberOfBytes());
    }

    @Test
    public void kmsEncryptThenDecryptWithSimpleCiphertextBlobTest() throws Exception {
        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:encryptThenDecrypt", e -> {
            e.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            e.getIn().setBody("secret".getBytes(StandardCharsets.UTF_8));
        });
        MockEndpoint.assertIsSatisfied(context);
        assertEquals("secret", exchange.getIn().getBody(DecryptResponse.class).plaintext().asUtf8String());
    }

    @Test
    public void kmsEncryptNonStringEncryptionContextTest() throws Exception {
        mock.expectedMessageCount(1);
        template.request("direct:headerOperation", e -> {
            e.getIn().setHeader(KMS2Constants.OPERATION, KMS2Operations.encrypt);
            e.getIn().setHeader(KMS2Constants.KEY_ID, "test");
            e.getIn().setHeader(KMS2Constants.ENCRYPTION_CONTEXT, Map.of("n", 1));
            e.getIn().setBody("secret".getBytes(StandardCharsets.UTF_8));
        });
        MockEndpoint.assertIsSatisfied(context);
        assertEquals(Map.of("n", "1"), clientMock.lastEncryptRequest.encryptionContext());
    }

    @Test
    public void truncatedHeaderNameTest() {
        assertEquals("CamelAwsKMSIsTruncated", KMS2Constants.IS_TRUNCATED);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:listKeys").to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=listKeys").to("mock:result");
                from("direct:listKeysPojo").to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=listKeys&pojoRequest=true")
                        .to("mock:result");
                from("direct:createKey").to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=createKey").to("mock:result");
                from("direct:disableKey").to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=disableKey")
                        .to("mock:result");
                from("direct:enableKey").to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=enableKey").to("mock:result");
                from("direct:scheduleDelete").to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=scheduleKeyDeletion")
                        .to("mock:result");
                from("direct:headerOperation").to("aws2-kms://test?kmsClient=#amazonKmsClient").to("mock:result");
                from("direct:encryptPojo").to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=encrypt&pojoRequest=true")
                        .to("mock:result");
                from("direct:encryptThenDecrypt")
                        .to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=encrypt")
                        .setBody(simple("${body.ciphertextBlob.asByteArray}"))
                        .to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=decrypt").to("mock:result");
                from("direct:describeKey").to("aws2-kms://test?kmsClient=#amazonKmsClient&operation=describeKey")
                        .to("mock:result");
            }
        };
    }
}
