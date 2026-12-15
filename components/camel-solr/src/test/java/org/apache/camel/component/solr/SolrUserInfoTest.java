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
package org.apache.camel.component.solr;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.impl.HttpJdkSolrClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The user info of the endpoint URI sets the username and the password options. The user name ends at the first colon,
 * so a password can contain a colon. An empty password is not set, so a password set on the component still applies.
 */
class SolrUserInfoTest {

    @Test
    void passwordWithColonInUserInfo() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SolrEndpoint endpoint = context.getEndpoint("solr://admin:pa:ss@localhost:8983", SolrEndpoint.class);
            assertEquals("admin", endpoint.getConfiguration().getUsername());
            assertEquals("pa:ss", endpoint.getConfiguration().getPassword());
            try (SolrClient client = endpoint.createSolrClient()) {
                assertInstanceOf(HttpJdkSolrClient.class, client);
            }
        }
    }

    @Test
    void percentEncodedColonInPassword() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SolrEndpoint endpoint = context.getEndpoint("solr://admin:pa%3Ass@localhost:8983", SolrEndpoint.class);
            assertEquals("admin", endpoint.getConfiguration().getUsername());
            assertEquals("pa:ss", endpoint.getConfiguration().getPassword());
        }
    }

    @Test
    void passwordEndingWithColon() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SolrEndpoint endpoint = context.getEndpoint("solr://admin:secret:@localhost:8983", SolrEndpoint.class);
            assertEquals("admin", endpoint.getConfiguration().getUsername());
            assertEquals("secret:", endpoint.getConfiguration().getPassword());
        }
    }

    @Test
    void emptyPasswordInUserInfo() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SolrEndpoint endpoint = context.getEndpoint("solr://admin:@localhost:8983", SolrEndpoint.class);
            assertEquals("admin", endpoint.getConfiguration().getUsername());
            assertNull(endpoint.getConfiguration().getPassword());
        }
    }

    @Test
    void emptyPasswordInUserInfoKeepsComponentPassword() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getComponent("solr", SolrComponent.class).setPassword("secret");
            SolrEndpoint endpoint = context.getEndpoint("solr://admin:@localhost:8983", SolrEndpoint.class);
            assertEquals("admin", endpoint.getConfiguration().getUsername());
            assertEquals("secret", endpoint.getConfiguration().getPassword());
        }
    }

    @Test
    void passwordWithoutColonInUserInfo() throws Exception {
        // control: passes with and without the fix
        try (CamelContext context = new DefaultCamelContext()) {
            SolrEndpoint endpoint = context.getEndpoint("solr://admin:secret@localhost:8983", SolrEndpoint.class);
            assertEquals("admin", endpoint.getConfiguration().getUsername());
            assertEquals("secret", endpoint.getConfiguration().getPassword());
        }
    }
}
