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
package org.apache.camel.component.ibm.cos;

import com.ibm.cloud.objectstorage.services.s3.AmazonS3Client;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The checks and the client configuration when an endpoint or its consumer starts. No cosClient is bound in the
 * registry, so the endpoints create their own client.
 */
class IBMCOSEndpointStartTest extends CamelTestSupport {

    @Test
    void moveAfterReadWithoutDestinationBucketFailsToStart() {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // fileName: the endpoint does not check the bucket when it starts, so it makes no request
                from("ibm-cos://bkt?apiKey=xxx&endpointUrl=http://localhost:1&fileName=a.txt&moveAfterRead=true")
                        .to("mock:result");
            }
        }));

        Throwable cause = ObjectHelper.getException(IllegalArgumentException.class, e);
        assertInstanceOf(IllegalArgumentException.class, cause, "the route did not fail with an IllegalArgumentException");
        assertTrue(cause.getMessage().contains("destinationBucket"), "unexpected message: " + cause.getMessage());
    }

    @Test
    void apiKeyWithoutEndpointUrlFailsToStart() {
        // the context is started, so it starts the endpoint when it resolves it
        Exception e = assertThrows(Exception.class, () -> context.getEndpoint("ibm-cos://bkt?apiKey=xxx&fileName=a.txt"));

        Throwable cause = ObjectHelper.getException(IllegalArgumentException.class, e);
        assertInstanceOf(IllegalArgumentException.class, cause, "the endpoint did not fail with an IllegalArgumentException");
        assertTrue(cause.getMessage().contains("endpointUrl"), "unexpected message: " + cause.getMessage());
    }

    @Test
    void createdClientHasNoRequestTimeout() {
        // fileName: the endpoint does not check the bucket when it starts, so it makes no request
        IBMCOSEndpoint endpoint = context.getEndpoint(
                "ibm-cos://bkt?apiKey=xxx&endpointUrl=http://localhost:1&fileName=a.txt", IBMCOSEndpoint.class);
        endpoint.start();
        try {
            AmazonS3Client client = assertInstanceOf(AmazonS3Client.class, endpoint.getCosClient());
            assertEquals(0, client.getClientConfiguration().getRequestTimeout(),
                    "the client aborts the requests that take longer than the request timeout");
        } finally {
            endpoint.stop();
        }
    }
}
