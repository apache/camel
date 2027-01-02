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
package org.apache.camel.component.azure.storage.datalake;

import java.util.HashMap;
import java.util.Map;

import com.azure.core.http.HttpHeaders;
import com.azure.core.http.rest.ResponseBase;
import com.azure.storage.file.datalake.DataLakeServiceClient;
import com.azure.storage.file.datalake.options.DataLakeFileAppendOptions;
import org.apache.camel.Exchange;
import org.apache.camel.component.azure.storage.datalake.client.DataLakeFileClientWrapper;
import org.apache.camel.component.azure.storage.datalake.operations.DataLakeFileOperations;
import org.apache.camel.component.azure.storage.datalake.operations.DataLakeOperationResponse;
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
 * The MD5 hash of a file that was read is not sent as the hash of the content to append (CAMEL-29137).
 */
class DataLakeContentMd5Test extends CamelTestSupport {

    private static final byte[] FILE_MD5 = { 1, 2, 3 };
    private static final byte[] USER_MD5 = { 4, 5, 6 };

    @Test
    void theHashOfAFileThatWasReadIsNotSent() throws Exception {
        assertNull(appendAfterRead(null));
    }

    @Test
    void theHashOfTheUserIsSent() throws Exception {
        assertArrayEquals(USER_MD5, appendAfterRead(USER_MD5));
    }

    private byte[] appendAfterRead(byte[] userMd5) throws Exception {
        context.getRegistry().bind("client", mock(DataLakeServiceClient.class));
        DataLakeEndpoint endpoint = context.getEndpoint(
                "azure-storage-datalake:account/fs?serviceClient=#client", DataLakeEndpoint.class);
        Exchange exchange = new DefaultExchange(context);
        Map<String, Object> headers = new HashMap<>();
        headers.put(DataLakeConstants.CONTENT_MD5, FILE_MD5);
        endpoint.setResponseOnExchange(new DataLakeOperationResponse("content", headers), exchange);

        exchange.getIn().setBody("changed");
        if (userMd5 != null) {
            exchange.getIn().setHeader(DataLakeConstants.CONTENT_MD5, userMd5);
        }
        DataLakeFileClientWrapper client = mock(DataLakeFileClientWrapper.class);
        when(client.appendWithResponse(any(), anyLong(), anyLong(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 202, new HttpHeaders(), null, null));
        new DataLakeFileOperations(endpoint.getConfiguration(), client).appendToFile(exchange);

        ArgumentCaptor<DataLakeFileAppendOptions> options = ArgumentCaptor.forClass(DataLakeFileAppendOptions.class);
        verify(client).appendWithResponse(any(), anyLong(), anyLong(), any(), options.capture());
        return options.getValue().getContentMd5();
    }
}
