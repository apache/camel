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
package org.apache.camel.component.aws2.s3;

import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.SdkHttpResponse;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CopyObjectResponse;
import software.amazon.awssdk.services.s3.model.MetadataDirective;
import software.amazon.awssdk.services.s3.model.ObjectCannedACL;
import software.amazon.awssdk.services.s3.model.PutObjectAclRequest;
import software.amazon.awssdk.services.s3.model.PutObjectAclResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.StorageClass;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that copyObject applies CannedAcl, Metadata (with MetadataDirective.REPLACE when non-empty), StorageClass
 * and the storageClass endpoint option, and that CamelAwsS3CannedAcl accepts S3 wire values and enum names
 * (CAMEL-28667).
 */
class AWS2S3ProducerCopyObjectHeadersTest {

    @Mock
    private AWS2S3Endpoint endpoint;
    @Mock
    private AWS2S3Configuration configuration;
    @Mock
    private S3Client s3Client;

    private AutoCloseable mocks;
    private DefaultCamelContext camelContext;
    private AWS2S3Producer producer;

    @BeforeEach
    void setUp() {
        mocks = MockitoAnnotations.openMocks(this);
        camelContext = new DefaultCamelContext();
        when(endpoint.getConfiguration()).thenReturn(configuration);
        when(endpoint.getCamelContext()).thenReturn(camelContext);
        when(endpoint.getS3Client()).thenReturn(s3Client);
        when(configuration.getBucketName()).thenReturn("source-bucket");
        when(s3Client.copyObject(any(CopyObjectRequest.class)))
                .thenReturn((CopyObjectResponse) CopyObjectResponse.builder()
                        .sdkHttpResponse(SdkHttpResponse.builder().statusCode(200).build())
                        .build());
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn((PutObjectResponse) PutObjectResponse.builder()
                        .sdkHttpResponse(SdkHttpResponse.builder().statusCode(200).build())
                        .build());
        when(s3Client.putObjectAcl(any(PutObjectAclRequest.class)))
                .thenReturn((PutObjectAclResponse) PutObjectAclResponse.builder()
                        .sdkHttpResponse(SdkHttpResponse.builder().statusCode(200).build())
                        .build());
        producer = new AWS2S3Producer(endpoint);
    }

    @AfterEach
    void tearDown() throws Exception {
        camelContext.stop();
        mocks.close();
    }

    @Test
    void copyObjectAppliesCannedAclMetadataAndStorageClassHeader() throws Exception {
        when(configuration.getOperation()).thenReturn(AWS2S3Operations.copyObject);
        when(configuration.getStorageClass()).thenReturn("GLACIER");

        Exchange exchange = copyExchange();
        exchange.getIn().setHeader(AWS2S3Constants.CANNED_ACL, "public-read");
        exchange.getIn().setHeader(AWS2S3Constants.METADATA, Map.of("k1", "v1"));
        exchange.getIn().setHeader(AWS2S3Constants.STORAGE_CLASS, "STANDARD_IA");

        producer.process(exchange);

        ArgumentCaptor<CopyObjectRequest> captor = ArgumentCaptor.forClass(CopyObjectRequest.class);
        verify(s3Client).copyObject(captor.capture());
        CopyObjectRequest request = captor.getValue();
        assertEquals(ObjectCannedACL.PUBLIC_READ, request.acl());
        assertEquals(Map.of("k1", "v1"), request.metadata());
        assertEquals(MetadataDirective.REPLACE, request.metadataDirective());
        assertEquals("STANDARD_IA", request.storageClassAsString());
    }

    @Test
    void copyObjectAppliesEnumNameCannedAclAndEndpointStorageClass() throws Exception {
        when(configuration.getOperation()).thenReturn(AWS2S3Operations.copyObject);
        when(configuration.getStorageClass()).thenReturn("GLACIER");

        Exchange exchange = copyExchange();
        exchange.getIn().setHeader(AWS2S3Constants.CANNED_ACL, "BUCKET_OWNER_FULL_CONTROL");

        producer.process(exchange);

        ArgumentCaptor<CopyObjectRequest> captor = ArgumentCaptor.forClass(CopyObjectRequest.class);
        verify(s3Client).copyObject(captor.capture());
        CopyObjectRequest request = captor.getValue();
        assertEquals(ObjectCannedACL.BUCKET_OWNER_FULL_CONTROL, request.acl());
        assertEquals("GLACIER", request.storageClassAsString());
        assertNull(request.metadataDirective());
        assertTrue(request.metadata().isEmpty());
    }

    @Test
    void copyObjectLeavesMetadataDirectiveUnsetWhenMetadataHeaderIsEmpty() throws Exception {
        when(configuration.getOperation()).thenReturn(AWS2S3Operations.copyObject);

        Exchange exchange = copyExchange();
        exchange.getIn().setHeader(AWS2S3Constants.METADATA, Map.of());
        exchange.getIn().setHeader(AWS2S3Constants.STORAGE_CLASS, StorageClass.INTELLIGENT_TIERING);

        producer.process(exchange);

        ArgumentCaptor<CopyObjectRequest> captor = ArgumentCaptor.forClass(CopyObjectRequest.class);
        verify(s3Client).copyObject(captor.capture());
        CopyObjectRequest request = captor.getValue();
        assertNull(request.metadataDirective());
        assertTrue(request.metadata().isEmpty());
        assertEquals("INTELLIGENT_TIERING", request.storageClassAsString());
    }

    @Test
    void copyObjectForwardsSystemMetadataHeadersWhenReplacingMetadata() throws Exception {
        when(configuration.getOperation()).thenReturn(AWS2S3Operations.copyObject);

        Exchange exchange = copyExchange();
        exchange.getIn().setHeader(AWS2S3Constants.METADATA, Map.of("k1", "v1"));
        exchange.getIn().setHeader(AWS2S3Constants.CONTENT_TYPE, "application/json");
        exchange.getIn().setHeader(AWS2S3Constants.CACHE_CONTROL, "max-age=3600");
        exchange.getIn().setHeader(AWS2S3Constants.CONTENT_DISPOSITION, "attachment; filename=\"a.json\"");
        exchange.getIn().setHeader(AWS2S3Constants.CONTENT_ENCODING, "gzip");

        producer.process(exchange);

        ArgumentCaptor<CopyObjectRequest> captor = ArgumentCaptor.forClass(CopyObjectRequest.class);
        verify(s3Client).copyObject(captor.capture());
        CopyObjectRequest request = captor.getValue();
        assertEquals(Map.of("k1", "v1"), request.metadata());
        assertEquals(MetadataDirective.REPLACE, request.metadataDirective());
        assertEquals("application/json", request.contentType());
        assertEquals("max-age=3600", request.cacheControl());
        assertEquals("attachment; filename=\"a.json\"", request.contentDisposition());
        assertEquals("gzip", request.contentEncoding());
    }

    @Test
    void copyObjectDoesNotSetSystemMetadataHeadersWhenMetadataIsAbsent() throws Exception {
        when(configuration.getOperation()).thenReturn(AWS2S3Operations.copyObject);

        Exchange exchange = copyExchange();
        exchange.getIn().setHeader(AWS2S3Constants.CONTENT_TYPE, "application/json");
        exchange.getIn().setHeader(AWS2S3Constants.CACHE_CONTROL, "no-cache");

        producer.process(exchange);

        ArgumentCaptor<CopyObjectRequest> captor = ArgumentCaptor.forClass(CopyObjectRequest.class);
        verify(s3Client).copyObject(captor.capture());
        CopyObjectRequest request = captor.getValue();
        assertNull(request.metadataDirective());
        assertNull(request.contentType());
        assertNull(request.cacheControl());
    }

    @Test
    void putObjectAndPutObjectAclAcceptWireCannedAclValue() throws Exception {
        Exchange putWire = new DefaultExchange(camelContext);
        putWire.getIn().setHeader(AWS2S3Constants.KEY, "file.txt");
        putWire.getIn().setHeader(AWS2S3Constants.CANNED_ACL, "public-read");
        putWire.getIn().setBody("hello");

        producer.process(putWire);

        ArgumentCaptor<PutObjectRequest> putCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(putCaptor.capture(), any(RequestBody.class));
        assertEquals(ObjectCannedACL.PUBLIC_READ, putCaptor.getValue().acl());

        reset(s3Client);
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn((PutObjectResponse) PutObjectResponse.builder()
                        .sdkHttpResponse(SdkHttpResponse.builder().statusCode(200).build())
                        .build());
        when(s3Client.putObjectAcl(any(PutObjectAclRequest.class)))
                .thenReturn((PutObjectAclResponse) PutObjectAclResponse.builder()
                        .sdkHttpResponse(SdkHttpResponse.builder().statusCode(200).build())
                        .build());

        Exchange putEnum = new DefaultExchange(camelContext);
        putEnum.getIn().setHeader(AWS2S3Constants.KEY, "file.txt");
        putEnum.getIn().setHeader(AWS2S3Constants.CANNED_ACL, "PUBLIC_READ");
        putEnum.getIn().setBody("hello");

        producer.process(putEnum);

        ArgumentCaptor<PutObjectRequest> putEnumCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(putEnumCaptor.capture(), any(RequestBody.class));
        assertEquals(ObjectCannedACL.PUBLIC_READ, putEnumCaptor.getValue().acl());

        when(configuration.getOperation()).thenReturn(AWS2S3Operations.putObjectAcl);
        Exchange aclWire = new DefaultExchange(camelContext);
        aclWire.getIn().setHeader(AWS2S3Constants.KEY, "file.txt");
        aclWire.getIn().setHeader(AWS2S3Constants.CANNED_ACL, "public-read");

        producer.process(aclWire);

        ArgumentCaptor<PutObjectAclRequest> aclCaptor = ArgumentCaptor.forClass(PutObjectAclRequest.class);
        verify(s3Client).putObjectAcl(aclCaptor.capture());
        assertEquals(ObjectCannedACL.PUBLIC_READ, aclCaptor.getValue().acl());

        reset(s3Client);
        when(s3Client.putObjectAcl(any(PutObjectAclRequest.class)))
                .thenReturn((PutObjectAclResponse) PutObjectAclResponse.builder()
                        .sdkHttpResponse(SdkHttpResponse.builder().statusCode(200).build())
                        .build());

        Exchange aclEnum = new DefaultExchange(camelContext);
        aclEnum.getIn().setHeader(AWS2S3Constants.KEY, "file.txt");
        aclEnum.getIn().setHeader(AWS2S3Constants.CANNED_ACL, "PUBLIC_READ");

        producer.process(aclEnum);

        ArgumentCaptor<PutObjectAclRequest> aclEnumCaptor = ArgumentCaptor.forClass(PutObjectAclRequest.class);
        verify(s3Client).putObjectAcl(aclEnumCaptor.capture());
        assertEquals(ObjectCannedACL.PUBLIC_READ, aclEnumCaptor.getValue().acl());
    }

    @Test
    void invalidCannedAclFailsWithAllowedValues() {
        for (AWS2S3Operations operation : new AWS2S3Operations[] { AWS2S3Operations.copyObject, null }) {
            when(configuration.getOperation()).thenReturn(operation);
            for (String invalid : new String[] { "PublicRead", "UNKNOWN_TO_SDK_VERSION" }) {
                Exchange exchange
                        = operation == AWS2S3Operations.copyObject ? copyExchange() : new DefaultExchange(camelContext);
                if (operation == null) {
                    exchange.getIn().setHeader(AWS2S3Constants.KEY, "a.txt");
                    exchange.getIn().setBody("hello");
                }
                exchange.getIn().setHeader(AWS2S3Constants.CANNED_ACL, invalid);

                IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> producer.process(exchange));
                assertTrue(ex.getMessage().contains("public-read"), () -> "Missing 'public-read' in: " + ex.getMessage());
                assertTrue(ex.getMessage().contains("bucket-owner-full-control"),
                        () -> "Missing 'bucket-owner-full-control' in: " + ex.getMessage());
            }
        }
    }

    private Exchange copyExchange() {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setHeader(AWS2S3Constants.KEY, "a.txt");
        exchange.getIn().setHeader(AWS2S3Constants.BUCKET_DESTINATION_NAME, "dest-bucket");
        exchange.getIn().setHeader(AWS2S3Constants.DESTINATION_KEY, "b.txt");
        return exchange;
    }
}
