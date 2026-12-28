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
package org.apache.camel.component.redis;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import org.apache.camel.Exchange;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.connection.DefaultStringRedisConnection;
import org.springframework.data.redis.connection.RedisClusterConnection;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisJsonCommands;
import org.springframework.data.redis.connection.jedis.JedisConnection;
import org.springframework.data.redis.connection.json.JsonPath;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.serializer.RedisSerializer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@MockitoSettings(strictness = Strictness.LENIENT)
public class RedisJsonTest extends RedisTestSupport {

    private static final String OLD_BODY = "Other body";
    private static final String DOCUMENT = "{\"name\":\"Zoë\"}";

    @Mock
    private JedisConnection connection;
    @Mock
    private RedisJsonCommands jsonCommands;

    private RedisConnection usedConnection;

    @Override
    protected void bindToRegistry(Registry registry) throws Exception {
        registry.bind("redisTemplate", redisTemplate);
    }

    @BeforeEach
    public void setUpConnection() {
        useKeySerializer(RedisSerializer.string());
        usedConnection = connection;
        when(redisTemplate.execute(ArgumentMatchers.<RedisCallback<Object>> any()))
                .thenAnswer(i -> i.<RedisCallback<Object>> getArgument(0).doInRedis(usedConnection));
        when(redisTemplate.execute(ArgumentMatchers.<RedisCallback<Object>> any(), eq(true)))
                .thenAnswer(i -> i.<RedisCallback<Object>> getArgument(0).doInRedis(usedConnection));
    }

    @ParameterizedTest
    @CsvSource({ "JSON_SET,JSON.SET", "JSON_MERGE,JSON.MERGE" })
    public void shouldSendJsonAsItIs(String command, String redisCommand) {
        reply("OK");

        Exchange exchange = send(command, RedisConstants.KEY, "key", RedisConstants.VALUE, DOCUMENT);

        assertNull(exchange.getException());
        assertEquals(true, exchange.getMessage().getBody());
        assertEquals(List.of("key", "$", DOCUMENT), sent(redisCommand));
    }

    @ParameterizedTest
    @CsvSource({ "JSON_SET,JSON.SET", "JSON_MERGE,JSON.MERGE" })
    public void shouldSendJsonForPath(String command, String redisCommand) {
        reply("OK");

        Exchange exchange = send(command, RedisConstants.KEY, "key", RedisConstants.PATH, "$.name", RedisConstants.VALUE,
                new ByteArrayInputStream("\"Zoë\"".getBytes(StandardCharsets.UTF_8)));

        assertNull(exchange.getException());
        assertEquals(List.of("key", "$.name", "\"Zoë\""), sent(redisCommand));
    }

    @ParameterizedTest
    @ValueSource(strings = { "JSON_SET", "JSON_MERGE" })
    public void shouldReturnFalseWhenNothingIsStored(String command) {
        reply(null);

        Exchange exchange = send(command, RedisConstants.KEY, "key", RedisConstants.PATH, "$.a.b", RedisConstants.VALUE, "1");

        assertNull(exchange.getException());
        assertEquals(false, exchange.getMessage().getBody());
    }

    @ParameterizedTest
    @ValueSource(strings = { "JSON_SET", "JSON_MERGE", "JSON_DEL" })
    public void shouldKeepBodyInTransaction(String command) {
        reply(null);
        when(connection.isQueueing()).thenReturn(true);

        Exchange exchange = send(command, RedisConstants.KEY, "key", RedisConstants.VALUE, "1");

        assertNull(exchange.getException());
        assertEquals(OLD_BODY, exchange.getMessage().getBody());
    }

    @Test
    public void shouldGetDocumentWithoutPath() {
        reply(DOCUMENT);

        Exchange exchange = send("JSON_GET", RedisConstants.KEY, "key");

        assertNull(exchange.getException());
        assertEquals(DOCUMENT, exchange.getMessage().getBody());
        assertEquals(List.of("key"), sent("JSON.GET"));
    }

    @Test
    public void shouldGetMatchesOfPath() {
        reply("[\"Zoë\",null]");

        Exchange exchange = send("JSON_GET", RedisConstants.KEY, "key", RedisConstants.PATH, "$..name");

        assertNull(exchange.getException());
        assertEquals("[\"Zoë\",null]", exchange.getMessage().getBody());
        assertEquals(List.of("key", "$..name"), sent("JSON.GET"));
    }

    @Test
    public void shouldSetBodyToNullForMissingDocument() {
        reply(null);

        Exchange exchange = send("JSON_GET", RedisConstants.KEY, "nope");

        assertNull(exchange.getException());
        assertNull(exchange.getMessage().getBody());
    }

    @Test
    public void shouldGetWithAnotherConnectionInTransaction() {
        RedisConnection other = mock(RedisConnection.class);
        RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
        when(redisTemplate.getRequiredConnectionFactory()).thenReturn(factory);
        when(factory.getConnection()).thenReturn(other);
        when(connection.isQueueing()).thenReturn(true);
        doReturn(DOCUMENT.getBytes(StandardCharsets.UTF_8)).when(other).execute(anyString(), any(byte[][].class));

        Exchange exchange = send("JSON_GET", RedisConstants.KEY, "key");

        assertNull(exchange.getException());
        assertEquals(DOCUMENT, exchange.getMessage().getBody());
        verify(connection, never()).execute(anyString(), any(byte[][].class));
        verify(other).close();
    }

    @ParameterizedTest
    @CsvSource({ ",$", "$.name,$.name" })
    public void shouldDeleteWithJedis(String path, String sentPath) {
        doReturn(2L).when(connection).execute(anyString(), any(byte[][].class));

        Exchange exchange = send("JSON_DEL", RedisConstants.KEY, "key", RedisConstants.PATH, path);

        assertNull(exchange.getException());
        assertEquals(2L, exchange.getMessage().getBody());
        assertEquals(List.of("key", sentPath), sent("JSON.DEL"));
        // Jedis would turn the key into text
        verify(connection, never()).jsonCommands();
    }

    @Test
    public void shouldDeleteWithJedisBelowStringConnection() {
        // a template can decorate its connections
        usedConnection = new DefaultStringRedisConnection(connection);
        doReturn(2L).when(connection).execute(anyString(), any(byte[][].class));

        Exchange exchange = send("JSON_DEL", RedisConstants.KEY, "key");

        assertNull(exchange.getException());
        assertEquals(2L, exchange.getMessage().getBody());
        verify(connection, never()).jsonCommands();
    }

    @Test
    public void shouldSendToNodeOfKeyInCluster() {
        RedisClusterConnection cluster = mock(RedisClusterConnection.class);
        usedConnection = cluster;
        doReturn("OK".getBytes(StandardCharsets.UTF_8)).when(cluster).execute(anyString(), any(byte[].class), anyCollection());

        Exchange exchange = send("JSON_SET", RedisConstants.KEY, "key", RedisConstants.VALUE, DOCUMENT);

        assertNull(exchange.getException());
        assertEquals(true, exchange.getMessage().getBody());
        verify(cluster).execute(eq("JSON.SET"), eq("key".getBytes(StandardCharsets.UTF_8)), argThat(args -> args.size() == 2));
    }

    @ParameterizedTest
    @CsvSource({ ",$", "$.name,$.name" })
    public void shouldDeleteWithAnotherClient(String path, String sentPath) {
        RedisConnection other = mock(RedisConnection.class);
        usedConnection = other;
        when(other.jsonCommands()).thenReturn(jsonCommands);
        when(jsonCommands.jsonDel(any(), any())).thenReturn(2L);

        Exchange exchange = send("JSON_DEL", RedisConstants.KEY, "key", RedisConstants.PATH, path);

        assertNull(exchange.getException());
        assertEquals(2L, exchange.getMessage().getBody());
        verify(jsonCommands).jsonDel("key".getBytes(StandardCharsets.UTF_8), JsonPath.raw(sentPath));
        verify(other, never()).execute(anyString(), any(byte[][].class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "json_set", "json_get", "json_del", "json_merge" })
    public void shouldUseKeySerializerOfTemplate(String command) {
        useKeySerializer(RedisSerializer.java());
        reply(null);

        Exchange exchange = send(command, RedisConstants.KEY, "key", RedisConstants.VALUE, "1");

        assertNull(exchange.getException());
        ArgumentCaptor<byte[][]> args = ArgumentCaptor.forClass(byte[][].class);
        verify(connection).execute(eq(command.toUpperCase(Locale.ROOT).replace('_', '.')), args.capture());
        assertArrayEquals(RedisSerializer.java().serialize("key"), args.getValue()[0]);
    }

    @ParameterizedTest
    @ValueSource(strings = { "JSON_SET", "JSON_GET", "JSON_DEL", "JSON_MERGE" })
    public void shouldFailWithoutKey(String command) {
        Exchange exchange = send(command, RedisConstants.VALUE, "1");

        NoSuchHeaderException cause = assertInstanceOf(NoSuchHeaderException.class, exchange.getException());
        assertEquals(RedisConstants.KEY, cause.getHeaderName());
        verifyNoInteractions(connection);
    }

    @ParameterizedTest
    @ValueSource(strings = { "JSON_SET", "JSON_MERGE" })
    public void shouldFailWithoutValue(String command) {
        Exchange exchange = send(command, RedisConstants.KEY, "key");

        NoSuchHeaderException cause = assertInstanceOf(NoSuchHeaderException.class, exchange.getException());
        assertEquals(RedisConstants.VALUE, cause.getHeaderName());
        verifyNoInteractions(connection);
    }

    @ParameterizedTest
    @ValueSource(strings = { "JSON_SET", "JSON_GET", "JSON_DEL", "JSON_MERGE" })
    public void shouldFailForPathWithoutRoot(String command) {
        CompletableFuture<String> noText = new CompletableFuture<>();
        noText.cancel(true);
        for (Object path : List.of("name", ".name", "$name", "", noText)) {
            Exchange exchange = send(command, RedisConstants.KEY, "key", RedisConstants.PATH, path, RedisConstants.VALUE, "1");

            IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, exchange.getException());
            assertTrue(cause.getMessage().contains(RedisConstants.PATH), cause.getMessage());
        }
        verifyNoInteractions(connection);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private void useKeySerializer(RedisSerializer<?> serializer) {
        when(redisTemplate.getKeySerializer()).thenReturn((RedisSerializer) serializer);
    }

    private void reply(String text) {
        byte[] reply = text != null ? text.getBytes(StandardCharsets.UTF_8) : null;
        doReturn(reply).when(connection).execute(anyString(), any(byte[][].class));
    }

    private List<String> sent(String command) {
        ArgumentCaptor<byte[][]> args = ArgumentCaptor.forClass(byte[][].class);
        verify(connection).execute(eq(command), args.capture());
        return List.of(args.getValue()).stream().map(arg -> new String(arg, StandardCharsets.UTF_8)).toList();
    }

    private Exchange send(String command, Object... headers) {
        return template.send(exchange -> {
            exchange.getIn().setBody(OLD_BODY);
            exchange.getIn().setHeader(RedisConstants.COMMAND, command);
            for (int i = 0; i < headers.length; i = i + 2) {
                if (headers[i + 1] != null) {
                    exchange.getIn().setHeader(headers[i].toString(), headers[i + 1]);
                }
            }
        });
    }
}
