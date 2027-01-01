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
package org.apache.camel.component.smb;

import java.io.InputStream;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The download stream is closed when the message that completes the file does not have the header with the stream.
 */
class SmbPollEnrichReleaseRetrievedFileIT extends SmbServerTestSupport {

    private final AtomicReference<InputStream> stream = new AtomicReference<>();

    private String getSmbUrl() {
        return String.format("smb:%s/%s/pollenrichstream?username=%s&password=%s&streamDownload=true",
                service.address(), service.shareName(), service.userName(), service.password());
    }

    @Test
    void streamIsClosedWhenTheOriginalIsReturned() throws Exception {
        template.sendBodyAndHeader(getSmbUrl(), "World", Exchange.FILE_NAME, "world.txt");

        Exchange out = template.request("direct:start", e -> e.getIn().setBody("Order"));

        assertNull(out.getException());
        assertEquals("Order", out.getMessage().getBody(String.class));
        assertNotNull(stream.get());
        // nothing has read the stream, so it only has no content when it is closed
        assertEquals(-1, stream.get().read(), "The download stream should be closed");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").pollEnrich(getSmbUrl(), 20000, (oldExchange, newExchange) -> {
                    stream.set(newExchange.getIn().getHeader(SmbConstants.SMB_FILE_INPUT_STREAM, InputStream.class));
                    return oldExchange;
                });
            }
        };
    }
}
