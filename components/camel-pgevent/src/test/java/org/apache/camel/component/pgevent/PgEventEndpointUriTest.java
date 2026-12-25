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
package org.apache.camel.component.pgevent;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The host, port, database and channel come from the path of the URI only, and the channel is the whole last segment.
 */
class PgEventEndpointUriTest extends CamelTestSupport {

    private PgEventEndpoint endpoint(String uri) {
        return context.getEndpoint(uri, PgEventEndpoint.class);
    }

    @Test
    void hostPortDatabaseChannel() {
        PgEventEndpoint endpoint = endpoint("pgevent://myhost:6543/mydb/mychannel");
        assertThat(endpoint.getHost()).isEqualTo("myhost");
        assertThat(endpoint.getPort()).isEqualTo(6543);
        assertThat(endpoint.getDatabase()).isEqualTo("mydb");
        assertThat(endpoint.getChannel()).isEqualTo("mychannel");
    }

    @Test
    void hostDatabaseChannel() {
        PgEventEndpoint endpoint = endpoint("pgevent://myhost/mydb/mychannel");
        assertThat(endpoint.getHost()).isEqualTo("myhost");
        assertThat(endpoint.getPort()).isEqualTo(5432);
        assertThat(endpoint.getDatabase()).isEqualTo("mydb");
        assertThat(endpoint.getChannel()).isEqualTo("mychannel");
    }

    @Test
    void noHost() {
        PgEventEndpoint endpoint = endpoint("pgevent:///mydb/mychannel");
        assertThat(endpoint.getHost()).isEqualTo("localhost");
        assertThat(endpoint.getPort()).isEqualTo(5432);
        assertThat(endpoint.getDatabase()).isEqualTo("mydb");
        assertThat(endpoint.getChannel()).isEqualTo("mychannel");
    }

    @Test
    void slashAndColonInAQueryValue() {
        PgEventEndpoint endpoint = endpoint("pgevent://myhost:6543/mydb/mychannel?user=u&pass=a/b:c");
        assertThat(endpoint.getHost()).isEqualTo("myhost");
        assertThat(endpoint.getPort()).isEqualTo(6543);
        assertThat(endpoint.getDatabase()).isEqualTo("mydb");
        assertThat(endpoint.getChannel()).isEqualTo("mychannel");
        assertThat(endpoint.getPass()).isEqualTo("a/b:c");

        endpoint = endpoint("pgevent://myhost/mydb/otherchannel?pass=x/y");
        assertThat(endpoint.getHost()).isEqualTo("myhost");
        assertThat(endpoint.getDatabase()).isEqualTo("mydb");
        assertThat(endpoint.getChannel()).isEqualTo("otherchannel");
    }

    @Test
    void shortFormDatabaseChannel() {
        PgEventEndpoint endpoint = endpoint("pgevent:mydb/mychannel");
        assertThat(endpoint.getHost()).isEqualTo("localhost");
        assertThat(endpoint.getPort()).isEqualTo(5432);
        assertThat(endpoint.getDatabase()).isEqualTo("mydb");
        assertThat(endpoint.getChannel()).isEqualTo("mychannel");
    }

    @Test
    void channelIsTheWholeLastSegment() {
        PgEventEndpoint endpoint = endpoint("pgevent://myhost/mydb/my-channel");
        assertThat(endpoint.getDatabase()).isEqualTo("mydb");
        assertThat(endpoint.getChannel()).isEqualTo("my-channel");
    }
}
