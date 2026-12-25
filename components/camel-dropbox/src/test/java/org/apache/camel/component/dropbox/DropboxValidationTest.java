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
package org.apache.camel.component.dropbox;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.dropbox.util.DropboxConstants;
import org.apache.camel.component.dropbox.util.DropboxException;
import org.apache.camel.component.dropbox.util.DropboxHelper;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DropboxValidationTest extends CamelTestSupport {

    private static final String AUTH = "accessToken=accessToken&expireIn=1000&refreshToken=refreshToken"
                                       + "&apiKey=apiKey&apiSecret=apiSecret";

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:search").to("dropbox://search?" + AUTH + "&remotePath=/docs");
            }
        };
    }

    @Test
    public void searchConsumerWithoutQueryFailsToStart() {
        Endpoint endpoint = context.getEndpoint("dropbox://search?" + AUTH + "&remotePath=/docs");

        DropboxException e = assertThrows(DropboxException.class, () -> endpoint.createConsumer(exchange -> {
        }));
        assertTrue(e.getMessage().contains("<query>"), e.getMessage());
    }

    @Test
    public void getConsumerWithoutRemotePathFailsToStart() {
        Endpoint endpoint = context.getEndpoint("dropbox://get?" + AUTH);

        DropboxException e = assertThrows(DropboxException.class, () -> endpoint.createConsumer(exchange -> {
        }));
        assertTrue(e.getMessage().contains("<remotePath>"), e.getMessage());
    }

    @Test
    public void searchProducerWithoutQueryFailsWithClearMessage() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:search", "hello"));

        DropboxException cause = assertInstanceOf(DropboxException.class, e.getCause());
        assertTrue(cause.getMessage().contains(DropboxConstants.HEADER_QUERY), cause.getMessage());
    }

    @Test
    public void remotePathHeaderKeepsItsSpaces() {
        DropboxEndpoint endpoint = context.getEndpoint("dropbox://get?" + AUTH + "&remotePath=/docs", DropboxEndpoint.class);
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DropboxConstants.HEADER_REMOTE_PATH, "/my docs/a b.txt");

        assertEquals("/my docs/a b.txt", DropboxHelper.getRemotePath(endpoint.getConfiguration(), exchange));
    }
}
