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

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.S3Object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * listObjects reads the continuation token and the maximum number of keys from the headers, and sets the token of the
 * next page back on the out message, so that a route can walk a bucket with more objects than one answer carries.
 */
class AWS2S3ProducerListObjectsPagingTest extends CamelTestSupport {

    private FakeS3Server s3;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        s3 = new FakeS3Server("bkt");
        s3.start();
        for (int i = 0; i < 5; i++) {
            s3.put("object" + i + ".txt", "content" + i);
        }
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
                from("direct:list").to("aws2-s3://bkt?accessKey=xxx&secretKey=yyy&region=us-east-1&overrideEndpoint=true"
                                       + "&forcePathStyle=true&uriEndpointOverride=" + s3.endpoint()
                                       + "&operation=listObjects");
            }
        };
    }

    @Test
    void aPageIsCappedByTheMaxKeysHeaderAndCarriesTheNextToken() {
        Exchange exchange = template.request("direct:list", e -> e.getIn().setHeader(AWS2S3Constants.MAX_KEYS, 2));

        Message message = exchange.getMessage();
        @SuppressWarnings("unchecked")
        List<S3Object> page = message.getBody(List.class);
        assertEquals(2, page.size());
        assertEquals("object0.txt", page.get(0).key());
        assertEquals("object1.txt", page.get(1).key());
        assertEquals(Boolean.TRUE, message.getHeader(AWS2S3Constants.IS_TRUNCATED));
        assertTrue(message.getHeader(AWS2S3Constants.CONTINUATION_TOKEN, String.class) != null,
                "a truncated answer carries the token of the next page");
    }

    @Test
    void theWholeBucketIsReadByFollowingTheContinuationToken() {
        List<String> keys = new ArrayList<>();
        String token = null;

        do {
            final String continuationToken = token;
            Exchange exchange = template.request("direct:list", e -> {
                e.getIn().setHeader(AWS2S3Constants.MAX_KEYS, 2);
                if (continuationToken != null) {
                    e.getIn().setHeader(AWS2S3Constants.CONTINUATION_TOKEN, continuationToken);
                }
            });
            Message message = exchange.getMessage();
            message.getBody(List.class).forEach(o -> keys.add(((S3Object) o).key()));
            token = message.getHeader(AWS2S3Constants.CONTINUATION_TOKEN, String.class);
        } while (token != null);

        assertEquals(List.of("object0.txt", "object1.txt", "object2.txt", "object3.txt", "object4.txt"), keys);
    }

    @Test
    void theLastPageDropsTheTokenAndIsNotTruncated() {
        Exchange exchange = template.request("direct:list", e -> e.getIn().setHeader(AWS2S3Constants.MAX_KEYS, 10));

        Message message = exchange.getMessage();
        assertEquals(5, message.getBody(List.class).size());
        assertEquals(Boolean.FALSE, message.getHeader(AWS2S3Constants.IS_TRUNCATED));
        assertNull(message.getHeader(AWS2S3Constants.CONTINUATION_TOKEN),
                "the header is removed on the last page, so a route that loops on it stops");
    }

    @Test
    void withoutTheHeadersTheWholeBucketIsListedInOneAnswer() {
        Exchange exchange = template.request("direct:list", e -> {
        });

        Message message = exchange.getMessage();
        assertEquals(5, message.getBody(List.class).size());
        assertFalse(message.getHeader(AWS2S3Constants.IS_TRUNCATED, Boolean.class));
    }
}
