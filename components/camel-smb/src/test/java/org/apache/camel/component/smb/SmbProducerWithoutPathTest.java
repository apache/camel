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

import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.FileUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An smb endpoint without a path starts in the root directory of the share, so its producer writes a file name that
 * starts with / or \ from there. Only the name of the file to write is computed, no connection is made.
 */
class SmbProducerWithoutPathTest extends CamelTestSupport {

    private static final String NO_PATH = "smb:localhost/share";

    private String createFileName(String name) throws Exception {
        SmbEndpoint endpoint = context.getEndpoint(NO_PATH, SmbEndpoint.class);
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(Exchange.FILE_NAME, name);
        return endpoint.createProducer().createFileName(exchange);
    }

    @Test
    void endpointHasNoPath() {
        SmbEndpoint endpoint = context.getEndpoint(NO_PATH, SmbEndpoint.class);

        assertEquals("", endpoint.getConfiguration().getDirectory());
        assertTrue(endpoint.isJailStartingDirectory());
    }

    @Test
    void nameStartingWithSeparatorIsWrittenFromRootOfShare() throws Exception {
        assertEquals(FileUtil.normalizePath("/reports/out.txt"), createFileName("/reports/out.txt"));
        assertEquals(FileUtil.normalizePath("\\reports\\out.txt"), createFileName("\\reports\\out.txt"));
        assertEquals(FileUtil.normalizePath("reports/out.txt"), createFileName("reports/out.txt"));
    }

    @Test
    void nameAboveRootOfShareIsRefused() {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> createFileName("../out.txt"));
        assertTrue(e.getMessage().contains("as the filename is jailed to the starting directory"), e.getMessage());
    }
}
