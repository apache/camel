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
package org.apache.camel.component.rss;

import org.apache.camel.component.atom.AtomEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class RssEndpointUriTest {

    @Test
    public void createdEndpointUriHasTheSchemeOfTheComponent() {
        RssEndpoint rss = new RssEndpoint();
        rss.setFeedUri("file:src/test/data/rss20.xml");
        assertEquals("rss:file:src/test/data/rss20.xml", rss.getEndpointUri());

        AtomEndpoint atom = new AtomEndpoint();
        atom.setFeedUri("file:src/test/data/feed.atom");
        assertEquals("atom:file:src/test/data/feed.atom", atom.getEndpointUri());
    }
}
