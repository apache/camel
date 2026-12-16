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
package org.apache.camel.utils.cassandra;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ttl is applied to the insert with and without ifNotExists, as the aggregation repository uses it without
 * ifNotExists (CAMEL-28001).
 */
class CassandraUtilsTest {

    private static final String[] COLUMNS = { "NAME", "KEY", "EXCHANGE" };

    @Test
    void ttlWithoutIfNotExists() {
        String cql = CassandraUtils.generateInsert("CAMEL_AGGREGATION", COLUMNS, false, 3600).asCql();

        assertTrue(cql.contains("USING TTL 3600"), cql);
        assertFalse(cql.contains("IF NOT EXISTS"), cql);
    }

    @Test
    void ttlWithIfNotExists() {
        String cql = CassandraUtils.generateInsert("CAMEL_AGGREGATION", COLUMNS, true, 3600).asCql();

        assertTrue(cql.contains("USING TTL 3600"), cql);
        assertTrue(cql.contains("IF NOT EXISTS"), cql);
    }

    @Test
    void noTtl() {
        String cql = CassandraUtils.generateInsert("CAMEL_AGGREGATION", COLUMNS, false, null).asCql();

        assertFalse(cql.contains("USING TTL"), cql);
    }
}
