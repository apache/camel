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
package org.apache.camel.component.redis.processor.idempotent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisServerCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@MockitoSettings(strictness = Strictness.LENIENT)
public class SpringRedisIdempotentRepositoryTest {

    private static final String REPOSITORY = "testRepository";
    private static final String KEY = "KEY";

    @Mock
    private RedisTemplate<String, String> redisTemplate;
    @Mock
    private RedisConnectionFactory redisConnectionFactory;
    @Mock
    private RedisConnection redisConnection;
    @Mock
    private SetOperations<String, String> setOperations;
    @Mock
    private RedisServerCommands redisServerCommands;

    private SpringRedisIdempotentRepository idempotentRepository;

    @BeforeEach
    public void setUp() throws Exception {
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(redisTemplate.getConnectionFactory()).thenReturn(redisConnectionFactory);
        when(redisTemplate.getConnectionFactory().getConnection()).thenReturn(redisConnection);
        when(redisConnection.serverCommands()).thenReturn(redisServerCommands);
        idempotentRepository = SpringRedisIdempotentRepository.redisIdempotentRepository(redisTemplate, REPOSITORY);
    }

    @Test
    public void shouldAddKey() {
        idempotentRepository.add(KEY);
        verify(setOperations).add(REPOSITORY, KEY);
    }

    @Test
    public void shouldReturnTrueWhenKeyIsAdded() {
        when(setOperations.add(REPOSITORY, KEY)).thenReturn(1L);

        assertTrue(idempotentRepository.add(KEY));
    }

    @Test
    public void shouldReturnFalseWhenKeyIsAlreadyInTheSet() {
        // another consumer added the key already: SADD adds nothing
        when(setOperations.add(REPOSITORY, KEY)).thenReturn(0L);

        assertFalse(idempotentRepository.add(KEY));
    }

    @Test
    public void shoulCheckForMembers() {
        idempotentRepository.contains(KEY);
        verify(setOperations).isMember(REPOSITORY, KEY);
    }

    @Test
    public void shouldRemoveKey() {
        idempotentRepository.remove(KEY);
        verify(setOperations).remove(REPOSITORY, KEY);
    }

    @Test
    public void shouldReturnTrueWhenKeyIsRemoved() {
        when(setOperations.remove(REPOSITORY, KEY)).thenReturn(1L);

        assertTrue(idempotentRepository.remove(KEY));
    }

    @Test
    public void shouldReturnFalseWhenKeyIsNotInTheSet() {
        // SREM removes nothing
        when(setOperations.remove(REPOSITORY, KEY)).thenReturn(0L);

        assertFalse(idempotentRepository.remove(KEY));
    }

    @Test
    public void shouldReturnFalseWhenRemoveHasNoResult() {
        // Spring Data Redis returns null inside a pipeline or a transaction
        when(setOperations.remove(REPOSITORY, KEY)).thenReturn(null);

        assertFalse(idempotentRepository.remove(KEY));
    }

    @Test
    public void shouldClearOnlyTheSetOfTheRepository() {
        idempotentRepository.clear();

        // only the set that holds the keys of this repository is deleted, other data of the database is kept
        verify(redisTemplate).delete(REPOSITORY);
        verify(redisServerCommands, never()).flushDb();
    }

    @Test
    public void shouldFlushOnStartupThroughTheTemplate() {
        // RedisTemplate.execute runs the callback and gives the connection back to the pool afterwards
        when(redisTemplate.execute(any(RedisCallback.class)))
                .thenAnswer(invocation -> invocation.<RedisCallback<?>> getArgument(0).doInRedis(redisConnection));
        idempotentRepository.setFlushOnStartup(true);

        idempotentRepository.start();

        verify(redisServerCommands).flushDb();
        // a connection taken from the factory directly is never released, so it must not be used
        verify(redisConnectionFactory, never()).getConnection();
    }

    @Test
    public void shouldReturnProcessorName() {
        String processorName = idempotentRepository.getRepositoryName();
        assertEquals(REPOSITORY, processorName);
    }
}
