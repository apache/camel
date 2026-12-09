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
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.dropbox.util.DropboxConstants;
import org.apache.camel.component.dropbox.util.DropboxHelper;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit5.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DropboxPutLocalPathHeaderTest extends CamelTestSupport {

    private static final String PUT = "dropbox://put?accessToken=accessToken&expireIn=1000&refreshToken=refreshToken"
                                      + "&apiKey=apiKey&apiSecret=apiSecret&uploadMode=add&remotePath=/upload";

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put").to(PUT);
            }
        };
    }

    @Test
    public void putFailsWhenTheLocalPathHeaderIsNotAllowed() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:put", "hello", DropboxConstants.HEADER_LOCAL_PATH, "/tmp/file.txt"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("allowLocalPathFromHeader"), cause.getMessage());
    }

    @Test
    public void localPathHeaderIsUsedWhenAllowed() {
        DropboxEndpoint endpoint = context.getEndpoint(PUT + "&localPath=/data/option.txt&allowLocalPathFromHeader=true",
                DropboxEndpoint.class);
        assertTrue(endpoint.getConfiguration().isAllowLocalPathFromHeader());

        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DropboxConstants.HEADER_LOCAL_PATH, "/data/header.txt");

        assertEquals("/data/header.txt", DropboxHelper.getLocalPath(endpoint.getConfiguration(), exchange));
    }

    @Test
    public void localPathOptionIsUsedWithoutHeader() {
        DropboxEndpoint endpoint = context.getEndpoint(PUT + "&localPath=/data/option.txt", DropboxEndpoint.class);

        Exchange exchange = new DefaultExchange(context);

        assertEquals("/data/option.txt", DropboxHelper.getLocalPath(endpoint.getConfiguration(), exchange));
    }

    @Test
    public void localPathOptionIsNotReplacedByANotAllowedHeader() {
        DropboxEndpoint endpoint = context.getEndpoint(PUT + "&localPath=/data/option.txt", DropboxEndpoint.class);

        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DropboxConstants.HEADER_LOCAL_PATH, "/data/header.txt");

        assertThrows(IllegalArgumentException.class, () -> DropboxHelper.getLocalPath(endpoint.getConfiguration(), exchange));
    }
}
