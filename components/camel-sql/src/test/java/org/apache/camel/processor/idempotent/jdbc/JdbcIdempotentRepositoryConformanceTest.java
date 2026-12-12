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
package org.apache.camel.processor.idempotent.jdbc;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.service.ServiceSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the JDBC idempotent repository model of {@code camel verify} (design/verify.adoc, CAMEL-28215),
 * one of the SQL and JDBC repositories of phase 2. Each test pins one step of the model on the real repositories of
 * camel-sql, on an H2 database of its own, so that a change of a repository that breaks one of them names the part of
 * the model to update: "crash" (what a new instance finds on the same database), "nodes" (two instances that share the
 * table), "ack" (what add, remove and confirm do to the row) or "orphan lock" (when
 * {@link JdbcOrphanLockAwareIdempotentRepository} takes a key over). A crash runs no stop, so a test that stands for a
 * crash leaves the first instance as it is and starts a new one, with a new {@link CamelContext} where the repository
 * needs one. The orphan lock tests move the createdAt of a row back in place of waiting: the keep-alive interval is
 * long, so no keep-alive runs while a test does unless the test calls it.
 */
class JdbcIdempotentRepositoryConformanceTest {

    private static final String PROCESSOR_NAME = "APP_1";
    private static final long LOCK_MAX_AGE_MILLIS = 120_000L;
    // no scheduled keep-alive runs while a test does
    private static final long LOCK_KEEP_ALIVE_INTERVAL_MILLIS = 60_000L;
    private static final long ONE_MINUTE = 60_000L;

    private EmbeddedDatabase database;
    private JdbcTemplate jdbcTemplate;
    private final List<ServiceSupport> repositories = new ArrayList<>();
    private final List<CamelContext> contexts = new ArrayList<>();

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true)
                .build();
        jdbcTemplate = new JdbcTemplate(database);
    }

    @AfterEach
    void tearDown() {
        repositories.forEach(ServiceSupport::shutdown);
        contexts.forEach(CamelContext::stop);
        database.shutdown();
    }

    /**
     * Model: JDBC idempotent repository, crash. Step: a key that {@link JdbcMessageIdRepository} added is in the table
     * once add returns, so a new instance on the same database, started while the first was not stopped, has it: the
     * start keeps the table that is there. The key has no age either: a row written a day ago is still a duplicate.
     */
    @Test
    void keyAddedBeforeACrashIsADuplicateForANewInstance() {
        JdbcMessageIdRepository first = newRepository(PROCESSOR_NAME);
        assertTrue(first.add("ORDER_1"));

        JdbcMessageIdRepository restarted = newRepository(PROCESSOR_NAME);
        assertTrue(restarted.contains("ORDER_1"));
        assertFalse(restarted.add("ORDER_1"));

        moveCreatedAtBack("ORDER_1", 24 * 60 * ONE_MINUTE);
        assertTrue(restarted.contains("ORDER_1"), "A key of JdbcMessageIdRepository must not expire");
        assertFalse(restarted.add("ORDER_1"));
        assertEquals(1, rows(PROCESSOR_NAME, "ORDER_1"));
    }

    /**
     * Model: JDBC idempotent repository, nodes. Step: two instances with the same processorName share the keys of the
     * table: the add of a key that the other node stored returns false, so the message is a duplicate on that node, and
     * the table has one row.
     */
    @Test
    void keyAddedOnOneNodeIsADuplicateOnTheOther() {
        JdbcMessageIdRepository nodeA = newRepository(PROCESSOR_NAME);
        JdbcMessageIdRepository nodeB = newRepository(PROCESSOR_NAME);

        assertTrue(nodeA.add("ORDER_1"));
        assertTrue(nodeB.contains("ORDER_1"));
        assertFalse(nodeB.add("ORDER_1"));
        assertFalse(nodeA.add("ORDER_1"));
        assertEquals(1, rows(PROCESSOR_NAME, "ORDER_1"));
    }

    /**
     * Model: JDBC idempotent repository, ack. Step: remove (the idempotent consumer calls it when the exchange fails,
     * with removeOnFailure=true) deletes the row, so the message is processed again on any node that gets it. A remove
     * of a key that is not stored returns false.
     */
    @Test
    void removeDeletesTheRowForEveryNode() {
        JdbcMessageIdRepository nodeA = newRepository(PROCESSOR_NAME);
        JdbcMessageIdRepository nodeB = newRepository(PROCESSOR_NAME);
        assertTrue(nodeA.add("ORDER_1"));

        assertTrue(nodeA.remove("ORDER_1"));
        assertEquals(0, rows(PROCESSOR_NAME, "ORDER_1"));
        assertFalse(nodeB.contains("ORDER_1"));
        assertTrue(nodeB.add("ORDER_1"));
        assertFalse(nodeA.remove("ORDER_2"));
    }

    /**
     * Model: JDBC idempotent repository, ack. Step: {@link JdbcMessageIdRepository} stores the key when it is added;
     * confirm (the idempotent consumer calls it when the exchange completes) returns true and changes nothing: the row
     * and its createdAt stay as they are, and a confirm of a key that was not added stores nothing.
     */
    @Test
    void confirmChangesNothing() {
        JdbcMessageIdRepository repository = newRepository(PROCESSOR_NAME);
        assertTrue(repository.add("ORDER_1"));
        Timestamp added = createdAt("ORDER_1");

        assertTrue(repository.confirm("ORDER_1"));
        assertEquals(added, createdAt("ORDER_1"));
        assertTrue(repository.confirm("ORDER_2"));
        assertEquals(0, rows(PROCESSOR_NAME, "ORDER_2"));
    }

    /**
     * Model: JDBC idempotent repository, nodes. Step: the processorName scopes the keys: two repositories with
     * different names on one table do not see each other's keys, and the remove and clear of one leave the keys of the
     * other.
     */
    @Test
    void processorNamesDoNotShareKeys() {
        JdbcMessageIdRepository orders = newRepository("ORDERS");
        JdbcMessageIdRepository invoices = newRepository("INVOICES");

        assertTrue(orders.add("ID_1"));
        assertFalse(invoices.contains("ID_1"));
        assertTrue(invoices.add("ID_1"));
        assertTrue(invoices.add("ID_2"));

        assertTrue(orders.remove("ID_1"));
        assertFalse(orders.contains("ID_1"));
        assertTrue(invoices.contains("ID_1"));

        assertTrue(orders.add("ID_2"));
        orders.clear();
        assertEquals(0, rows("ORDERS", "ID_2"));
        assertTrue(invoices.contains("ID_1"));
        assertTrue(invoices.contains("ID_2"));
    }

    /**
     * Model: JDBC idempotent repository, nodes. Step: {@link JdbcCachedMessageIdRepository} checks its cache first, and
     * the database when the key is not cached, so a key that another node added after this one started is a duplicate
     * here too. A new instance loads the keys of the table into its cache when it starts.
     */
    @Test
    void cachedRepositoryFindsAKeyAddedByAnotherNode() {
        JdbcCachedMessageIdRepository nodeA = track(new JdbcCachedMessageIdRepository(database, PROCESSOR_NAME));
        nodeA.start();
        JdbcMessageIdRepository nodeB = newRepository(PROCESSOR_NAME);

        assertTrue(nodeB.add("ORDER_1"));
        assertFalse(nodeA.add("ORDER_1"));
        assertEquals(1, rows(PROCESSOR_NAME, "ORDER_1"));

        JdbcCachedMessageIdRepository restarted = track(new JdbcCachedMessageIdRepository(database, PROCESSOR_NAME));
        restarted.start();
        int hits = restarted.getHitCount();
        assertFalse(restarted.add("ORDER_1"));
        assertEquals(hits + 1, restarted.getHitCount(), "The key must come from the cache loaded at start");
    }

    /**
     * Model: JDBC idempotent repository, orphan lock. Step: the lock of an instance that crashed (it added the key and
     * never confirmed nor removed it, so no keep-alive refreshes it) is taken over by a new instance once its createdAt
     * is older than lockMaxAge: contains is false and add returns true, and the add writes a createdAt of its own,
     * which protects the key from a third instance.
     */
    @Test
    void lockOlderThanLockMaxAgeIsTakenOver() {
        JdbcOrphanLockAwareIdempotentRepository crashed = newOrphanLockAwareRepository();
        assertTrue(crashed.add("FILE_1"));
        moveCreatedAtBack("FILE_1", LOCK_MAX_AGE_MILLIS + ONE_MINUTE);
        Timestamp old = createdAt("FILE_1");

        JdbcOrphanLockAwareIdempotentRepository restarted = newOrphanLockAwareRepository();
        assertFalse(restarted.contains("FILE_1"));
        assertTrue(restarted.add("FILE_1"));
        assertEquals(1, rows(PROCESSOR_NAME, "FILE_1"));
        assertTrue(createdAt("FILE_1").after(old), "The takeover must write a createdAt of its own");

        JdbcOrphanLockAwareIdempotentRepository third = newOrphanLockAwareRepository();
        assertFalse(third.add("FILE_1"));
    }

    /**
     * Model: JDBC idempotent repository, orphan lock. Step: a lock whose createdAt is younger than lockMaxAge is not
     * taken over, even when it was written some time ago: for another instance the key is a duplicate, and its add
     * leaves the createdAt alone.
     */
    @Test
    void lockYoungerThanLockMaxAgeIsNotTakenOver() {
        JdbcOrphanLockAwareIdempotentRepository holder = newOrphanLockAwareRepository();
        assertTrue(holder.add("FILE_1"));
        moveCreatedAtBack("FILE_1", LOCK_MAX_AGE_MILLIS - ONE_MINUTE);
        Timestamp written = createdAt("FILE_1");

        JdbcOrphanLockAwareIdempotentRepository other = newOrphanLockAwareRepository();
        assertTrue(other.contains("FILE_1"));
        assertFalse(other.add("FILE_1"));
        assertEquals(written, createdAt("FILE_1"));
    }

    /**
     * Model: JDBC idempotent repository, orphan lock. Step: the keep-alive of the instance that holds a key writes the
     * current time to its createdAt, so the lock of an instance that runs is not taken over: here the lock is older
     * than lockMaxAge, as after a while without a keep-alive, and one keep-alive makes it a lock again.
     */
    @Test
    void keepAliveRefreshesTheLockOfTheHolder() {
        JdbcOrphanLockAwareIdempotentRepository holder = newOrphanLockAwareRepository();
        assertTrue(holder.add("FILE_1"));
        moveCreatedAtBack("FILE_1", LOCK_MAX_AGE_MILLIS + ONE_MINUTE);
        Timestamp old = createdAt("FILE_1");

        holder.keepAlive();
        assertTrue(createdAt("FILE_1").after(old), "The keep-alive must refresh the createdAt");

        JdbcOrphanLockAwareIdempotentRepository other = newOrphanLockAwareRepository();
        assertTrue(other.contains("FILE_1"));
        assertFalse(other.add("FILE_1"));
    }

    /**
     * Model: JDBC idempotent repository, orphan lock. Step: the instance that holds a key (it added it and did not
     * confirm nor remove it) treats it as a duplicate whatever the age of its createdAt, so it does not process the
     * message twice when its keep-alive could not reach the database for longer than lockMaxAge. Another instance does
     * take the key over then, which is the documented limit of this repository.
     */
    @Test
    void holderTreatsItsKeyAsADuplicateWhateverItsAge() {
        JdbcOrphanLockAwareIdempotentRepository holder = newOrphanLockAwareRepository();
        assertTrue(holder.add("FILE_1"));
        moveCreatedAtBack("FILE_1", LOCK_MAX_AGE_MILLIS + ONE_MINUTE);

        assertTrue(holder.contains("FILE_1"));
        assertFalse(holder.add("FILE_1"));

        JdbcOrphanLockAwareIdempotentRepository other = newOrphanLockAwareRepository();
        assertTrue(other.add("FILE_1"));
    }

    /**
     * Model: JDBC idempotent repository, orphan lock and ack. Step: the remove of the instance that holds the key (the
     * exchange failed) deletes its row, so another instance can add the key right away, without waiting for lockMaxAge.
     */
    @Test
    void removeOfTheHolderDeletesTheLock() {
        JdbcOrphanLockAwareIdempotentRepository holder = newOrphanLockAwareRepository();
        JdbcOrphanLockAwareIdempotentRepository other = newOrphanLockAwareRepository();
        assertTrue(holder.add("FILE_1"));

        assertTrue(holder.remove("FILE_1"));
        assertEquals(0, rows(PROCESSOR_NAME, "FILE_1"));
        assertTrue(other.add("FILE_1"));
    }

    /**
     * Model: JDBC idempotent repository, orphan lock and ack. Step: confirm (the exchange completed) sets the createdAt
     * of the key to null, so it is no longer a lock but a duplicate for good: after the instance stops, a new instance
     * neither takes it over nor adds it again, as the orphan check never treats null as old.
     */
    @Test
    void confirmedKeyIsNeverTakenOver() {
        JdbcOrphanLockAwareIdempotentRepository holder = newOrphanLockAwareRepository();
        assertTrue(holder.add("FILE_1"));

        assertTrue(holder.confirm("FILE_1"));
        assertNull(createdAt("FILE_1"));
        holder.stop();

        JdbcOrphanLockAwareIdempotentRepository restarted = newOrphanLockAwareRepository();
        assertTrue(restarted.contains("FILE_1"));
        assertFalse(restarted.add("FILE_1"));
        assertEquals(1, rows(PROCESSOR_NAME, "FILE_1"));
        assertNull(createdAt("FILE_1"));
    }

    private JdbcMessageIdRepository newRepository(String processorName) {
        JdbcMessageIdRepository repository = track(new JdbcMessageIdRepository(database, processorName));
        repository.start();
        return repository;
    }

    // a new instance with a CamelContext of its own, as after a restart or on another node
    private JdbcOrphanLockAwareIdempotentRepository newOrphanLockAwareRepository() {
        CamelContext context = new DefaultCamelContext();
        contexts.add(context);
        JdbcOrphanLockAwareIdempotentRepository repository
                = track(new JdbcOrphanLockAwareIdempotentRepository(database, PROCESSOR_NAME, context));
        repository.setLockMaxAgeMillis(LOCK_MAX_AGE_MILLIS);
        repository.setLockKeepAliveIntervalMillis(LOCK_KEEP_ALIVE_INTERVAL_MILLIS);
        repository.start();
        return repository;
    }

    private <T extends ServiceSupport> T track(T repository) {
        repositories.add(repository);
        return repository;
    }

    // the row looks as if it was written that long ago
    private void moveCreatedAtBack(String key, long millis) {
        Timestamp writtenAt = new Timestamp(System.currentTimeMillis() - millis);
        assertEquals(1, jdbcTemplate.update(
                "UPDATE CAMEL_MESSAGEPROCESSED SET createdAt = ? WHERE processorName = ? AND messageId = ?", writtenAt,
                PROCESSOR_NAME, key));
    }

    private Timestamp createdAt(String key) {
        List<Timestamp> createdAt = jdbcTemplate.queryForList(
                "SELECT createdAt FROM CAMEL_MESSAGEPROCESSED WHERE processorName = ? AND messageId = ?", Timestamp.class,
                PROCESSOR_NAME, key);
        assertEquals(1, createdAt.size(), () -> "No row for the key " + key);
        return createdAt.get(0);
    }

    private int rows(String processorName, String key) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM CAMEL_MESSAGEPROCESSED WHERE processorName = ? AND messageId = ?", Integer.class,
                processorName, key);
    }
}
