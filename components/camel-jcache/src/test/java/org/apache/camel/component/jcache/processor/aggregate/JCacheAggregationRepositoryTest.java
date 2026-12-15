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
package org.apache.camel.component.jcache.processor.aggregate;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.OptimisticLockingAggregationRepository.OptimisticLockingException;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class JCacheAggregationRepositoryTest extends JCacheAggregationRepositoryTestSupport {

    @Test
    public void nonOptimisticRepoFailsOnOptimisticAdd() throws Exception {
        JCacheAggregationRepository repo = createRepository(false);
        repo.start();

        try {
            final CamelContext context = context();
            Exchange oldOne = new DefaultExchange(context);
            Exchange newOne = new DefaultExchange(context);
            assertThrows(UnsupportedOperationException.class,
                    () -> repo.add(context, "myKey", oldOne, newOne));
        } finally {
            repo.stop();
        }
    }

    @Test
    public void optimisticRepoFailsForNonOptimisticAdd() throws Exception {
        JCacheAggregationRepository repo = createRepository(true);
        repo.start();

        try {
            final CamelContext context = context();
            Exchange ex = new DefaultExchange(context);
            assertThrows(UnsupportedOperationException.class,
                    () -> repo.add(context, "myKey", ex));
        } finally {
            repo.stop();
        }
    }

    @Test
    public void checkOptimisticAddOfNewExchange() throws Exception {
        JCacheAggregationRepository repoOne = createRepository(true);
        JCacheAggregationRepository repoTwo = createRepository(true);

        repoOne.start();
        repoTwo.start();

        try {
            final String testBody = "This is an optimistic test body. Sincerely yours, Captain Obvious.";
            final String key = "optimisticKey";
            Exchange newEx = createExchangeWithBody(testBody);
            Exchange oldEx = repoOne.add(context(), key, null, newEx);

            assertNull(oldEx, "Old exchange should be null.");

            final String theNewestBody = "This is the newest test body.";
            Exchange theNewestEx = createExchangeWithBody(theNewestBody);

            oldEx = repoTwo.add(context(), key, newEx, theNewestEx);
            assertEquals(newEx.getIn().getBody(), oldEx.getIn().getBody());
        } finally {
            repoOne.stop();
            repoTwo.stop();
        }
    }

    @Test
    public void checkOptimisticAddOfNewExchangeKeepsGroupCreatedByAnotherNode() throws Exception {
        JCacheAggregationRepository repoOne = createRepository(true);
        JCacheAggregationRepository repoTwo = createRepository(true);

        repoOne.start();
        repoTwo.start();

        try {
            final String key = "concurrentKey";
            final String firstBody = "The group created first, by node one.";
            Exchange firstEx = createExchangeWithBody(firstBody);
            assertNull(repoOne.add(context(), key, null, firstEx), "No group should exist before node one adds it.");

            // node two also believes the group does not exist yet: it must fail, and must not replace the group of
            // node one, or the exchange of node one is lost when node two retries
            Exchange secondEx = createExchangeWithBody("The group created concurrently, by node two.");
            assertThrows(OptimisticLockingException.class,
                    () -> repoTwo.add(context(), key, null, secondEx));

            assertEquals(firstBody, repoOne.get(context(), key).getIn().getBody());

            // the retry of node two reads the group again and aggregates on top of the group of node one
            Exchange group = repoTwo.get(context(), key);
            final String aggregatedBody = "The group of node one, with the exchange of node two aggregated.";
            Exchange previous = repoTwo.add(context(), key, group, createExchangeWithBody(aggregatedBody));
            assertEquals(firstBody, previous.getIn().getBody());
            assertEquals(aggregatedBody, repoOne.get(context(), key).getIn().getBody());
        } finally {
            repoOne.stop();
            repoTwo.stop();
        }
    }

    @Test
    public void checkThreadSafeAddOfNewExchange() throws Exception {
        JCacheAggregationRepository repoOne = createRepository(false);
        JCacheAggregationRepository repoTwo = createRepository(false);

        repoOne.start();
        repoTwo.start();

        try {
            final String testBody = "This is a thread-safe test body. Sincerely yours, Captain Obvious.";
            final String key = "threadSafeKey";
            Exchange newEx = createExchangeWithBody(testBody);
            Exchange oldEx = repoOne.add(context(), key, newEx);

            assertNull(oldEx, "Old exchange should be null.");

            final String theNewestBody = "This is the newest test body.";
            Exchange theNewestEx = createExchangeWithBody(theNewestBody);

            oldEx = repoTwo.add(context(), key, theNewestEx);
            assertEquals(newEx.getIn().getBody(), oldEx.getIn().getBody());
        } finally {
            repoOne.stop();
            repoTwo.stop();
        }
    }

    @Test
    public void checkOptimisticGet() throws Exception {
        JCacheAggregationRepository repoOne = createRepository(true);
        JCacheAggregationRepository repoTwo = createRepository(true);

        repoOne.start();
        repoTwo.start();

        try {
            final String testBody = "This is an optimistic test body. Sincerely yours, Captain Obvious.";
            final String key = "optimisticKey";

            Exchange ex = createExchangeWithBody(testBody);
            repoOne.add(context(), key, null, ex);

            Exchange gotEx = repoTwo.get(context(), key);
            assertEquals(gotEx.getIn().getBody(), ex.getIn().getBody(), "ex and gotEx should be equal");
        } finally {
            repoOne.stop();
            repoTwo.stop();
        }
    }

    @Test
    public void checkThreadSafeGet() throws Exception {
        JCacheAggregationRepository repoOne = createRepository(false);
        JCacheAggregationRepository repoTwo = createRepository(false);

        repoOne.start();
        repoTwo.start();

        try {
            final String testBody = "This is a thread-safe test body. Sincerely yours, Captain Obvious.";
            final String key = "threadSafeKey";

            Exchange ex = createExchangeWithBody(testBody);
            repoOne.add(context(), key, ex);

            Exchange gotEx = repoTwo.get(context(), key);
            assertEquals(gotEx.getIn().getBody(), ex.getIn().getBody(), "ex and gotEx should be equal");
        } finally {
            repoOne.stop();
            repoTwo.stop();
        }
    }
}
