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
package org.apache.camel.support;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Message;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link KeyValueRepositoryHelper#toStorableBody(Message)}: a stream body is read once into a value that every exchange
 * of the key can use.
 */
class KeyValueRepositoryHelperStorableBodyTest {

    private final CamelContext context = new DefaultCamelContext();

    @AfterEach
    void stopContext() {
        context.stop();
    }

    @Test
    void testStreamCacheBodyBecomesBytesFromItsStart() throws Exception {
        Message message = newMessage();
        InputStreamCache cache = new InputStreamCache("hello".getBytes(StandardCharsets.UTF_8));
        cache.read(); // an earlier step read part of it
        message.setBody(cache);

        Object value = KeyValueRepositoryHelper.toStorableBody(message);

        assertThat(value).isInstanceOf(byte[].class).isEqualTo("hello".getBytes(StandardCharsets.UTF_8));
        // the body is the value as well, not the stream that is now read
        assertThat(message.getBody()).isSameAs(value);
    }

    @Test
    void testInputStreamBodyBecomesBytes() throws Exception {
        Message message = newMessage();
        message.setBody(new ByteArrayInputStream(new byte[] { 1, 2, 3 }));

        assertThat(KeyValueRepositoryHelper.toStorableBody(message)).isEqualTo(new byte[] { 1, 2, 3 });
    }

    @Test
    void testReaderBodyBecomesText() throws Exception {
        Message message = newMessage();
        message.setBody(new StringReader("{\"id\":1}"));

        Object value = KeyValueRepositoryHelper.toStorableBody(message);

        assertThat(value).isEqualTo("{\"id\":1}");
        assertThat(message.getBody()).isSameAs(value);
    }

    @Test
    void testOtherBodiesAreReturnedAsTheyAre() throws Exception {
        Message message = newMessage();
        Map<String, Object> map = Map.of("id", 1);
        message.setBody(map);

        assertThat(KeyValueRepositoryHelper.toStorableBody(message)).isSameAs(map);
        assertThat(message.getBody()).isSameAs(map);
    }

    private Message newMessage() {
        return new DefaultExchange(context).getMessage();
    }
}
