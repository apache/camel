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
package org.apache.camel.component.redis.integration;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.camel.Exchange;
import org.apache.camel.component.redis.RedisConstants;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.infra.redis.services.RedisService;
import org.apache.camel.test.infra.redis.services.RedisServiceFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The JSON commands with both Redis clients of Spring Data Redis, and with keys in Java serialized form and as text.
 */
@DisabledOnOs(architectures = { "s390x", "ppc64le" }, disabledReason = "The Redis image has no JSON commands there")
public class RedisProducerJsonIT extends CamelTestSupport {

    @RegisterExtension
    static RedisService service = RedisServiceFactory.createRedis8Service();

    static final Set<String> TEMPLATES = Set.of("jedis", "jedisString", "lettuce", "lettuceString");

    private static final String BODY = "Other body";
    // the order of the properties is not the one of a hash map, and the text has characters that JSON writers escape
    private static final String DOCUMENT
            = "{\"zip\":\"</a>\",\"name\":\"Zoë\",\"none\":null,\"address\":{\"street\":\"Main\",\"name\":\"home\",\"city\":\"Rome\"}}";

    private final String key = "user:" + UUID.randomUUID();

    private static JedisConnectionFactory jedis;
    private static LettuceConnectionFactory lettuce;

    @BeforeAll
    static void beforeAll() {
        // the JSON commands must need no JSON library
        assertFalse(ClassUtils.isPresent("com.fasterxml.jackson.databind.ObjectMapper", null));
        assertFalse(ClassUtils.isPresent("tools.jackson.databind.ObjectMapper", null));

        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(service.host(), service.port());
        jedis = new JedisConnectionFactory(configuration);
        jedis.afterPropertiesSet();
        jedis.start();
        lettuce = new LettuceConnectionFactory(configuration);
        lettuce.afterPropertiesSet();
        lettuce.start();
    }

    @AfterAll
    static void afterAll() {
        jedis.destroy();
        lettuce.destroy();
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("jedis", template(new RedisTemplate<>(), jedis));
        registry.bind("jedisString", template(new StringRedisTemplate(), jedis));
        registry.bind("lettuce", template(new RedisTemplate<>(), lettuce));
        registry.bind("lettuceString", template(new StringRedisTemplate(), lettuce));
    }

    @AfterEach
    void deleteKeys() {
        redis(connection -> connection.keyCommands().del(textKey(), serializedKey()));
    }

    @ParameterizedTest
    @FieldSource("TEMPLATES")
    void shouldSetGetMergeAndDeleteDocument(String name) {
        assertEquals(true, send(name, "JSON_SET", RedisConstants.VALUE, DOCUMENT));
        assertEquals(DOCUMENT, send(name, "JSON_GET"));

        assertEquals(true, send(name, "JSON_MERGE", RedisConstants.VALUE, "{\"zip\":null,\"none\":{\"a\":[1]}}"));
        assertEquals("[]", send(name, "JSON_GET", RedisConstants.PATH, "$.zip"));
        assertEquals("[{\"a\":[1]}]", send(name, "JSON_GET", RedisConstants.PATH, "$.none"));
        assertEquals("[\"Zoë\"]", send(name, "JSON_GET", RedisConstants.PATH, "$.name"));

        assertEquals(1L, send(name, "JSON_DEL"));
        assertNull(send(name, "JSON_GET"));
        assertEquals(0L, send(name, "JSON_DEL"));
    }

    @ParameterizedTest
    @FieldSource("TEMPLATES")
    void shouldUsePath(String name) {
        send(name, "JSON_SET", RedisConstants.VALUE, DOCUMENT);

        assertEquals("[\"Rome\"]", send(name, "JSON_GET", RedisConstants.PATH, "$.address.city"));
        assertEquals("[\"Zoë\",\"home\"]", send(name, "JSON_GET", RedisConstants.PATH, "$..name"));
        assertEquals("[null]", send(name, "JSON_GET", RedisConstants.PATH, "$.none"));
        assertEquals("[]", send(name, "JSON_GET", RedisConstants.PATH, "$.nope"));
        assertEquals("[" + DOCUMENT + "]", send(name, "JSON_GET", RedisConstants.PATH, "$"));

        assertEquals(true, send(name, "JSON_SET", RedisConstants.PATH, "$.address.city", RedisConstants.VALUE, "\"Oslo\""));
        assertEquals("[\"Oslo\"]", send(name, "JSON_GET", RedisConstants.PATH, "$.address.city"));
        assertEquals(true, send(name, "JSON_MERGE", RedisConstants.PATH, "$.address", RedisConstants.VALUE, "{\"no\":7}"));
        assertEquals("[7]", send(name, "JSON_GET", RedisConstants.PATH, "$.address.no"));

        // the parent of the path is missing
        assertEquals(false, send(name, "JSON_SET", RedisConstants.PATH, "$.nope.city", RedisConstants.VALUE, "1"));
        assertEquals(false, send(name, "JSON_MERGE", RedisConstants.PATH, "$.nope.a.city", RedisConstants.VALUE, "1"));

        assertEquals(2L, send(name, "JSON_DEL", RedisConstants.PATH, "$..name"));
        assertEquals(0L, send(name, "JSON_DEL", RedisConstants.PATH, "$..name"));
        assertEquals("[]", send(name, "JSON_GET", RedisConstants.PATH, "$..name"));
    }

    @ParameterizedTest
    @FieldSource("TEMPLATES")
    void shouldStoreJsonStringOnlyWithQuotes(String name) {
        assertEquals(true, send(name, "JSON_SET", RedisConstants.VALUE, "\"hello\""));
        assertEquals("\"hello\"", send(name, "JSON_GET"));

        Exchange exchange = request(name, "JSON_SET", RedisConstants.VALUE, "hello");
        assertNotNull(exchange.getException());
        assertEquals("\"hello\"", send(name, "JSON_GET"));

        // text that is JSON is stored as what it is in JSON
        assertEquals(true, send(name, "JSON_SET", RedisConstants.VALUE, "null"));
        assertEquals("null", send(name, "JSON_GET"));
    }

    @ParameterizedTest
    @FieldSource("TEMPLATES")
    void shouldUseTheKeysOfTheOtherCommands(String name) {
        send(name, "JSON_SET", RedisConstants.VALUE, DOCUMENT);

        assertEquals(true, send(name, "EXISTS"));
        assertEquals(true, send(name, "EXPIRE", RedisConstants.TIMEOUT, 100));
        assertTrue((Long) send(name, "TTL") > 0);
        send(name, "DEL", RedisConstants.KEYS, key);
        assertNull(send(name, "JSON_GET"));

        // a value of SET is found, and is not a JSON document
        send(name, "SET", RedisConstants.VALUE, "{}");
        Exchange exchange = request(name, "JSON_GET");
        assertNotNull(exchange.getException());
        assertEquals("{}", send(name, "GET"));
    }

    @ParameterizedTest
    @FieldSource("TEMPLATES")
    void shouldTakePartInTransaction(String name) {
        context.getRegistry().lookupByNameAndType(name, RedisTemplate.class).setEnableTransactionSupport(true);
        send(name, "JSON_SET", RedisConstants.VALUE, "{\"a\":1,\"b\":1}");

        new TransactionTemplate(new NoResourceTransactionManager()).executeWithoutResult(status -> {
            // the commands that write are sent on commit, so they have no result yet
            assertEquals(BODY, send(name, "JSON_SET", RedisConstants.PATH, "$.a", RedisConstants.VALUE, "2"));
            assertEquals(BODY, send(name, "JSON_MERGE", RedisConstants.VALUE, "{\"c\":3}"));
            assertEquals(BODY, send(name, "JSON_DEL", RedisConstants.PATH, "$.b"));
            // as for GET, the value is the one before the transaction
            assertEquals("{\"a\":1,\"b\":1}", send(name, "JSON_GET"));
        });

        assertEquals("[2,3]", send(name, "JSON_GET", RedisConstants.PATH, "$.*"));
    }

    @Test
    void shouldStoreKeyInJavaSerializedFormByDefault() {
        String uri = "spring-redis:" + service.host() + ":" + service.port();

        assertEquals(true, sendTo(uri + "?command=JSON_SET", RedisConstants.VALUE, DOCUMENT));

        assertFalse(exists(textKey()));
        assertTrue(exists(serializedKey()));
        assertEquals(DOCUMENT, sendTo(uri + "?command=json_get"));
    }

    @Test
    void shouldStoreKeyAsTextWithStringSerializer() {
        String uri = "spring-redis:" + service.host() + ":" + service.port()
                     + "?serializer=#class:org.springframework.data.redis.serializer.StringRedisSerializer";

        assertEquals(true, sendTo(uri + "&command=JSON_SET", RedisConstants.VALUE, DOCUMENT));

        assertTrue(exists(textKey()));
        assertFalse(exists(serializedKey()));
        assertEquals(DOCUMENT, sendTo(uri + "&command=JSON_GET"));
    }

    private Object send(String name, String command, Object... headers) {
        Exchange exchange = request(name, command, headers);
        assertNull(exchange.getException());
        return exchange.getMessage().getBody();
    }

    /**
     * Sends a command to an endpoint whose host does not exist, as the connection is the one of the template.
     */
    private Exchange request(String name, String command, Object... headers) {
        return exchangeTo("spring-redis:nohost:1?redisTemplate=#" + name + "&command=" + command, headers);
    }

    private Object sendTo(String uri, Object... headers) {
        Exchange exchange = exchangeTo(uri, headers);
        assertNull(exchange.getException());
        return exchange.getMessage().getBody();
    }

    private Exchange exchangeTo(String uri, Object... headers) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(RedisConstants.KEY, key);
        for (int i = 0; i < headers.length; i = i + 2) {
            map.put(headers[i].toString(), headers[i + 1]);
        }
        return template.send(uri, exchange -> {
            exchange.getIn().setBody(BODY);
            exchange.getIn().setHeaders(map);
        });
    }

    private byte[] textKey() {
        return key.getBytes(StandardCharsets.UTF_8);
    }

    private byte[] serializedKey() {
        return RedisSerializer.java().serialize(key);
    }

    private static boolean exists(byte[] key) {
        return redis(connection -> connection.keyCommands().exists(key));
    }

    private static <T> T redis(RedisCallback<T> callback) {
        return template(new RedisTemplate<>(), jedis).execute(callback);
    }

    private static <K, V> RedisTemplate<K, V> template(RedisTemplate<K, V> template, RedisConnectionFactory factory) {
        template.setConnectionFactory(factory);
        template.afterPropertiesSet();
        return template;
    }

    /**
     * Only starts and ends the transactions of Spring, which the templates take part in.
     */
    private static class NoResourceTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            // noop
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            // noop
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            // noop
        }
    }
}
