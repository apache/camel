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
package org.apache.camel.component.azure.storage.blob;

import java.util.HashMap;
import java.util.Map;

import com.azure.core.http.HttpHeaders;
import com.azure.core.http.rest.ResponseBase;
import com.azure.storage.blob.BlobServiceClient;
import com.azure.storage.blob.models.BlockBlobItem;
import org.apache.camel.Exchange;
import org.apache.camel.component.azure.storage.blob.client.BlobClientWrapper;
import org.apache.camel.component.azure.storage.blob.operations.BlobOperationResponse;
import org.apache.camel.component.azure.storage.blob.operations.BlobOperations;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The MD5 hash of a blob that was read is not sent as the hash of the content to upload (CAMEL-29137).
 */
class BlobContentMd5Test extends CamelTestSupport {

    private static final byte[] BLOB_MD5 = { 1, 2, 3 };
    private static final byte[] USER_MD5 = { 4, 5, 6 };

    @Test
    void theHashOfABlobThatWasReadIsNotSent() throws Exception {
        assertNull(uploadAfterRead(null));
    }

    @Test
    void theHashOfTheUserIsSent() throws Exception {
        assertArrayEquals(USER_MD5, uploadAfterRead(USER_MD5));
    }

    private byte[] uploadAfterRead(byte[] userMd5) throws Exception {
        context.getRegistry().bind("client", mock(BlobServiceClient.class));
        BlobEndpoint endpoint = context.getEndpoint(
                "azure-storage-blob:account/in?serviceClient=#client", BlobEndpoint.class);
        Exchange exchange = new DefaultExchange(context);
        Map<String, Object> headers = new HashMap<>();
        headers.put(BlobConstants.CONTENT_MD5, BLOB_MD5);
        endpoint.setResponseOnExchange(BlobOperationResponse.create("content", headers), exchange);

        exchange.getIn().setBody("changed");
        if (userMd5 != null) {
            exchange.getIn().setHeader(BlobConstants.CONTENT_MD5, userMd5);
        }
        BlobClientWrapper client = mock(BlobClientWrapper.class);
        when(client.uploadBlockBlob(any(), anyLong(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), mock(BlockBlobItem.class), null));
        new BlobOperations(endpoint.getConfiguration(), client).uploadBlockBlob(exchange);

        ArgumentCaptor<byte[]> md5 = ArgumentCaptor.forClass(byte[].class);
        verify(client).uploadBlockBlob(any(), anyLong(), any(), any(), any(), md5.capture(), any(), any());
        return md5.getValue();
    }
}
