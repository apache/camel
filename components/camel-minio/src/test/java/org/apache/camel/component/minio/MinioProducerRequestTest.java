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
package org.apache.camel.component.minio;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import io.minio.GetPresignedObjectUrlArgs;
import io.minio.RemoveObjectsArgs;
import io.minio.messages.DeleteRequest;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the producer sends for an upload (the content headers are HTTP headers of the object, not user metadata), how it
 * reports the objects that deleteObjects could not delete, and the expiry of a presigned URL built from a builder in
 * the body. The real MinioClient runs against an in-process fake S3 server.
 */
class MinioProducerRequestTest extends CamelTestSupport {

    private FakeS3Server s3;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        s3 = new FakeS3Server("bkt");
        s3.start();
        return super.createCamelContext();
    }

    @AfterEach
    void stopServer() {
        if (s3 != null) {
            s3.stop();
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                String minio = "minio://bkt?accessKey=xxx&secretKey=yyy&region=us-east-1&endpoint=" + s3.endpoint();
                from("direct:put").to(minio);
                from("direct:deleteObjects").to(minio + "&operation=deleteObjects&pojoRequest=true");
                from("direct:downloadLink").to(minio + "&operation=createDownloadLink&pojoRequest=true");
            }
        };
    }

    @Test
    void contentHeadersAreHttpHeadersOfTheObject() {
        Exchange result = template.send("direct:put", exchange -> {
            exchange.getIn().setHeader(MinioConstants.OBJECT_NAME, "report.csv");
            exchange.getIn().setHeader(MinioConstants.CONTENT_TYPE, "text/csv");
            exchange.getIn().setHeader(MinioConstants.CACHE_CONTROL, "no-cache");
            exchange.getIn().setHeader(MinioConstants.CONTENT_DISPOSITION, "attachment; filename=report.csv");
            exchange.getIn().setHeader(MinioConstants.CONTENT_ENCODING, "identity");
            exchange.getIn().setBody("a,b");
        });

        assertNull(result.getException());
        Map<String, String> headers = s3.putHeaders("report.csv");
        assertEquals("text/csv", headers.get("content-type"));
        assertEquals("no-cache", headers.get("cache-control"));
        assertEquals("attachment; filename=report.csv", headers.get("content-disposition"));
        assertEquals("identity", headers.get("content-encoding"));
        assertEquals(Map.of(), s3.userMetadata("report.csv"), "the content headers are not stored as user metadata");
    }

    @Test
    void contentTypeDefaultsToOctetStream() {
        // control: without the header the client sends its default
        Exchange result = template.send("direct:put", exchange -> {
            exchange.getIn().setHeader(MinioConstants.OBJECT_NAME, "data.bin");
            exchange.getIn().setBody("data");
        });

        assertNull(result.getException());
        assertEquals("application/octet-stream", s3.putHeaders("data.bin").get("content-type"));
    }

    @Test
    void deleteObjectsReturnsTrueWhenAllObjectsAreDeleted() {
        s3.put("a.txt", "a");
        s3.put("b.txt", "b");

        Exchange result = template.send("direct:deleteObjects",
                exchange -> exchange.getIn().setBody(removeObjects("a.txt", "b.txt")));

        assertNull(result.getException());
        assertEquals(Boolean.TRUE, result.getMessage().getBody());
        assertEquals(List.of("a.txt", "b.txt"), s3.deletes());
    }

    @Test
    void deleteObjectsFailsWhenAnObjectIsNotDeleted() {
        s3.put("a.txt", "a");
        s3.put("locked.txt", "b");
        s3.refuseDeletes("locked.txt");

        Exchange result = template.send("direct:deleteObjects",
                exchange -> exchange.getIn().setBody(removeObjects("a.txt", "locked.txt")));

        CamelExchangeException e = assertInstanceOf(CamelExchangeException.class, result.getException());
        assertTrue(e.getMessage().contains("Failed to delete 1 object(s) from bucket bkt: locked.txt (AccessDenied"),
                e.getMessage());
        assertEquals(List.of("a.txt"), s3.deletes(), "the other objects are deleted");
        assertTrue(s3.contains("locked.txt"));
    }

    @Test
    void presignedUrlKeepsTheExpiryOfTheBuilder() {
        String url = downloadLink(GetPresignedObjectUrlArgs.builder().bucket("bkt").object("a.txt").expiry(120), null);

        assertTrue(url.contains("X-Amz-Expires=120"), url);
    }

    @Test
    void presignedUrlKeepsTheExpiryOfTheBuilderOverTheHeader() {
        String url = downloadLink(GetPresignedObjectUrlArgs.builder().bucket("bkt").object("a.txt").expiry(120), 600);

        assertTrue(url.contains("X-Amz-Expires=120"), url);
    }

    @Test
    void presignedUrlUsesTheHeaderWhenTheBuilderHasNoExpiry() {
        String url = downloadLink(GetPresignedObjectUrlArgs.builder().bucket("bkt").object("a.txt"), 600);

        assertTrue(url.contains("X-Amz-Expires=600"), url);
    }

    @Test
    void presignedUrlUsesOneHourWhenNeitherSetsTheExpiry() {
        String url = downloadLink(GetPresignedObjectUrlArgs.builder().bucket("bkt").object("a.txt"), null);

        assertTrue(url.contains("X-Amz-Expires=3600"), url);
        assertFalse(url.contains("X-Amz-Expires=604800"), url);
    }

    private String downloadLink(GetPresignedObjectUrlArgs.Builder builder, Integer expiryHeader) {
        Exchange result = template.send("direct:downloadLink", exchange -> {
            exchange.getIn().setBody(builder);
            if (expiryHeader != null) {
                exchange.getIn().setHeader(MinioConstants.PRESIGNED_URL_EXPIRATION_TIME, expiryHeader);
            }
        });
        assertNull(result.getException());
        return result.getMessage().getBody(String.class);
    }

    private static RemoveObjectsArgs.Builder removeObjects(String... keys) {
        List<DeleteRequest.Object> objects = Arrays.stream(keys).map(DeleteRequest.Object::new).toList();
        return RemoveObjectsArgs.builder().bucket("bkt").objects(objects);
    }
}
