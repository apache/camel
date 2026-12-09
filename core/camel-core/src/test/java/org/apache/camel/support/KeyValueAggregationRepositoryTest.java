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

import java.io.Serializable;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KeyValueAggregationRepositoryTest {

    private CamelContext camelContext;
    private MemoryKeyValueRepository kvRepository;
    private KeyValueAggregationRepository aggregationRepository;

    @BeforeEach
    void setUp() throws Exception {
        camelContext = new DefaultCamelContext();
        camelContext.start();

        kvRepository = new MemoryKeyValueRepository();
        kvRepository.start();

        aggregationRepository = new KeyValueAggregationRepository(kvRepository);
        aggregationRepository.setCamelContext(camelContext);
        aggregationRepository.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        aggregationRepository.stop();
        camelContext.stop();
    }

    @Test
    void testAddAndGet() {
        Exchange exchange = createExchange("Hello World");

        aggregationRepository.add(camelContext, "key1", exchange);

        Exchange retrieved = aggregationRepository.get(camelContext, "key1");
        assertThat(retrieved).isNotNull();
        assertThat(retrieved.getIn().getBody(String.class)).isEqualTo("Hello World");
    }

    @Test
    void testGetMissingKeyReturnsNull() {
        Exchange retrieved = aggregationRepository.get(camelContext, "nonexistent");
        assertThat(retrieved).isNull();
    }

    @Test
    void testAddReturnsOldExchange() {
        Exchange first = createExchange("First");
        Exchange second = createExchange("Second");

        Exchange oldFromFirst = aggregationRepository.add(camelContext, "key1", first);
        assertThat(oldFromFirst).isNull();

        Exchange oldFromSecond = aggregationRepository.add(camelContext, "key1", second);
        assertThat(oldFromSecond).isNotNull();
        assertThat(oldFromSecond.getIn().getBody(String.class)).isEqualTo("First");

        // Current value should be the second exchange
        Exchange current = aggregationRepository.get(camelContext, "key1");
        assertThat(current.getIn().getBody(String.class)).isEqualTo("Second");
    }

    @Test
    void testRemove() {
        Exchange exchange = createExchange("Hello");
        aggregationRepository.add(camelContext, "key1", exchange);

        aggregationRepository.remove(camelContext, "key1", exchange);

        assertThat(aggregationRepository.get(camelContext, "key1")).isNull();
    }

    @Test
    void testGetKeys() {
        aggregationRepository.add(camelContext, "key1", createExchange("One"));
        aggregationRepository.add(camelContext, "key2", createExchange("Two"));
        aggregationRepository.add(camelContext, "key3", createExchange("Three"));

        Set<String> keys = aggregationRepository.getKeys();

        assertThat(keys).containsExactlyInAnyOrder("key1", "key2", "key3");
    }

    @Test
    void testGetKeysExcludesCompletedEntries() {
        Exchange ex1 = createExchange("One");
        Exchange ex2 = createExchange("Two");

        aggregationRepository.add(camelContext, "key1", ex1);
        aggregationRepository.add(camelContext, "key2", ex2);

        // Remove key1 (moves to completed for recovery)
        aggregationRepository.remove(camelContext, "key1", ex1);

        Set<String> keys = aggregationRepository.getKeys();

        // Only active aggregates should be returned
        assertThat(keys).containsExactly("key2");
    }

    @Test
    void testConfirmRemovesCompletedEntry() {
        Exchange exchange = createExchange("Hello");
        String exchangeId = exchange.getExchangeId();

        aggregationRepository.add(camelContext, "key1", exchange);
        aggregationRepository.remove(camelContext, "key1", exchange);

        // The exchange should be recoverable before confirmation
        Exchange recovered = aggregationRepository.recover(camelContext, exchangeId);
        assertThat(recovered).isNotNull();

        // After confirmation, it should no longer be recoverable
        aggregationRepository.confirm(camelContext, exchangeId);
        assertThat(aggregationRepository.recover(camelContext, exchangeId)).isNull();
    }

    @Test
    void testRemoveStoresGivenExchangeForRecovery() {
        aggregationRepository.add(camelContext, "key1", createExchange("A"));

        // the group is completed by an exchange that is aggregated but not added to the repository
        Exchange aggregated = aggregationRepository.get(camelContext, "key1");
        aggregated.getIn().setBody("A+B");
        aggregated.setProperty(Exchange.AGGREGATED_CORRELATION_KEY, "key1");
        aggregationRepository.remove(camelContext, "key1", aggregated);

        Exchange recovered = aggregationRepository.recover(camelContext, aggregated.getExchangeId());
        assertThat(recovered).isNotNull();
        assertThat(recovered.getExchangeId()).isEqualTo(aggregated.getExchangeId());
        assertThat(recovered.getIn().getBody(String.class)).isEqualTo("A+B");
        assertThat(recovered.getProperty(Exchange.AGGREGATED_CORRELATION_KEY, String.class)).isEqualTo("key1");
    }

    @Test
    void testScanReturnsCompletedExchangeIds() {
        Exchange ex1 = createExchange("One");
        Exchange ex2 = createExchange("Two");

        aggregationRepository.add(camelContext, "key1", ex1);
        aggregationRepository.add(camelContext, "key2", ex2);

        // Remove both (move to completed)
        aggregationRepository.remove(camelContext, "key1", ex1);
        aggregationRepository.remove(camelContext, "key2", ex2);

        Set<String> scanned = aggregationRepository.scan(camelContext);

        assertThat(scanned).containsExactlyInAnyOrder(ex1.getExchangeId(), ex2.getExchangeId());
    }

    @Test
    void testRecoverWithRecoveryDisabled() {
        aggregationRepository.setUseRecovery(false);

        Exchange exchange = createExchange("Hello");
        aggregationRepository.add(camelContext, "key1", exchange);
        aggregationRepository.remove(camelContext, "key1", exchange);

        assertThat(aggregationRepository.recover(camelContext, exchange.getExchangeId())).isNull();
    }

    @Test
    void testRecoverySettings() {
        aggregationRepository.setRecoveryInterval(10000);
        assertThat(aggregationRepository.getRecoveryInterval()).isEqualTo(10000);

        aggregationRepository.setMaximumRedeliveries(5);
        assertThat(aggregationRepository.getMaximumRedeliveries()).isEqualTo(5);

        aggregationRepository.setDeadLetterUri("mock:dead");
        assertThat(aggregationRepository.getDeadLetterUri()).isEqualTo("mock:dead");

        aggregationRepository.setUseRecovery(false);
        assertThat(aggregationRepository.isUseRecovery()).isFalse();
    }

    @Test
    void testExchangeHeadersArePreserved() {
        Exchange exchange = createExchange("Body");
        exchange.getIn().setHeader("myHeader", "headerValue");
        exchange.getIn().setHeader("myNumber", 42);

        aggregationRepository.add(camelContext, "key1", exchange);

        Exchange retrieved = aggregationRepository.get(camelContext, "key1");
        assertThat(retrieved.getIn().getHeader("myHeader", String.class)).isEqualTo("headerValue");
        assertThat(retrieved.getIn().getHeader("myNumber", Integer.class)).isEqualTo(42);
    }

    @Test
    void testFactoryMethod() {
        KeyValueAggregationRepository created
                = KeyValueAggregationRepository.keyValueAggregationRepository(kvRepository);

        assertThat(created).isNotNull();
        assertThat(created.getRepository()).isSameAs(kvRepository);
    }

    @Test
    void testRecoveryNameKeepsCompletedExchangesApart() throws Exception {
        KeyValueAggregationRepository orders = new KeyValueAggregationRepository(kvRepository, "orders/aggregate1");
        KeyValueAggregationRepository invoices = new KeyValueAggregationRepository(kvRepository, "invoices/aggregate2");
        orders.setCamelContext(camelContext);
        invoices.setCamelContext(camelContext);
        orders.start();
        invoices.start();

        Exchange order = createExchange("order");
        orders.add(camelContext, "1", order);
        orders.remove(camelContext, "1", order);
        Exchange invoice = createExchange("invoice");
        invoices.add(camelContext, "2", invoice);
        invoices.remove(camelContext, "2", invoice);

        // each adapter only scans and recovers the exchanges it completed, and so does an adapter without a name
        assertThat(orders.scan(camelContext)).containsExactly(order.getExchangeId());
        assertThat(invoices.scan(camelContext)).containsExactly(invoice.getExchangeId());
        assertThat(aggregationRepository.scan(camelContext)).isEmpty();
        assertThat(orders.recover(camelContext, order.getExchangeId()).getIn().getBody(String.class)).isEqualTo("order");
        assertThat(orders.recover(camelContext, invoice.getExchangeId())).isNull();

        orders.confirm(camelContext, order.getExchangeId());
        assertThat(orders.scan(camelContext)).isEmpty();
        assertThat(invoices.scan(camelContext)).containsExactly(invoice.getExchangeId());
    }

    @Test
    void testExchangesAreStoredAsJsonInAStoreThatIsNotInMemory() throws Exception {
        // any store other than MemoryKeyValueRepository, which keeps only text and bytes
        KeyValueAggregationRepository adapter = newAdapter(new NamespacedKeyValueRepository(kvRepository, "persistent"));
        Exchange exchange = createExchange("Hello World");

        adapter.add(camelContext, "key1", exchange);
        adapter.remove(camelContext, "key1", exchange);

        // the exchange is JSON text that another application can read, not Java-serialized bytes
        Object stored = kvRepository.get("persistent:completed:" + exchange.getExchangeId());
        assertThat(stored).isInstanceOf(String.class);
        JsonObject json = (JsonObject) Jsoner.deserialize((String) stored);
        JsonObject body = json.getMap("body");
        assertThat(body).containsEntry("type", "string").containsEntry("value", "Hello World");
        assertThat(adapter.recover(camelContext, exchange.getExchangeId()).getIn().getBody(String.class))
                .isEqualTo("Hello World");
    }

    @Test
    void testBodyThatJsonCannotHoldFailsInAStoreThatIsNotInMemory() throws Exception {
        KeyValueAggregationRepository adapter = newAdapter(new NamespacedKeyValueRepository(kvRepository, "persistent"));
        Exchange exchange = createExchange(null);
        exchange.getIn().setBody(new Order("A-1"));

        // the aggregate would otherwise be lost, or need Java serialization to be kept
        assertThatThrownBy(() -> adapter.add(camelContext, "key1", exchange))
                .isInstanceOf(RuntimeExchangeException.class)
                .hasMessageContaining(Order.class.getCanonicalName());
        assertThat(kvRepository.keys()).isEmpty();
    }

    @Test
    void testCompletedExchangeThatCannotBeStoredKeepsTheAggregate() throws Exception {
        KeyValueAggregationRepository adapter = newAdapter(new NamespacedKeyValueRepository(kvRepository, "persistent"));
        Exchange exchange = createExchange("A");
        adapter.add(camelContext, "key1", exchange);
        // a strategy that changed the aggregate in place, so that it is not stored again before it completes
        exchange.getIn().setBody(new Order("A-1"));

        assertThatThrownBy(() -> adapter.remove(camelContext, "key1", exchange))
                .isInstanceOf(RuntimeExchangeException.class);
        // the group is not lost: it is still the aggregate in progress
        assertThat(adapter.get(camelContext, "key1").getIn().getBody(String.class)).isEqualTo("A");
        assertThat(adapter.scan(camelContext)).isEmpty();
    }

    @Test
    void testMalformedJsonEntryIsIgnored() throws Exception {
        KeyValueAggregationRepository adapter = newAdapter(new NamespacedKeyValueRepository(kvRepository, "persistent"));
        kvRepository.put("persistent:aggregate:key1", "{\"version\":1,\"headers\":{\"h\":\"not a value\"}}");

        assertThat(adapter.get(camelContext, "key1")).isNull();
    }

    @Test
    void testMemoryStoreKeepsExchangesWithoutSerialization() {
        Exchange exchange = new DefaultExchange(camelContext);
        // a class of the application, which JSON cannot hold
        exchange.getIn().setBody(new Order("A-1"));

        aggregationRepository.add(camelContext, "key1", exchange);

        // nothing leaves the JVM, so the exchange is kept as it was before Camel 4.25
        assertThat(kvRepository.get("aggregate:key1")).isInstanceOf(DefaultExchangeHolder.class);
        assertThat(aggregationRepository.get(camelContext, "key1").getIn().getBody()).isEqualTo(new Order("A-1"));
    }

    private KeyValueAggregationRepository newAdapter(KeyValueRepository repository) throws Exception {
        KeyValueAggregationRepository adapter = new KeyValueAggregationRepository(repository);
        adapter.setCamelContext(camelContext);
        adapter.start();
        return adapter;
    }

    record Order(String id) implements Serializable {
    }

    @Test
    void testUnexpectedPayloadHandledGracefully() {
        kvRepository.put("aggregate:corruptKey", "plainStringPayload");
        kvRepository.put("completed:corruptExchangeId", "plainStringPayload");

        Exchange retrieved = aggregationRepository.get(camelContext, "corruptKey");
        assertThat(retrieved).isNull();

        Exchange newEx = createExchange("recovered");
        Exchange oldEx = aggregationRepository.add(camelContext, "corruptKey", newEx);
        assertThat(oldEx).isNull();

        Exchange recovered = aggregationRepository.recover(camelContext, "corruptExchangeId");
        assertThat(recovered).isNull();

        // a value that is not JSON text, such as a byte[]
        kvRepository.put("aggregate:bytesKey", new byte[] { (byte) 0xAC, (byte) 0xED, 0, 5 });
        assertThat(aggregationRepository.get(camelContext, "bytesKey")).isNull();
    }

    private Exchange createExchange(String body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody(body);
        return exchange;
    }
}
