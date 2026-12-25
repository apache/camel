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
package org.apache.camel.component.couchbase;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import com.couchbase.client.java.Bucket;
import com.couchbase.client.java.Cluster;
import com.couchbase.client.java.ClusterOptions;
import com.couchbase.client.java.Collection;
import com.couchbase.client.java.Scope;
import com.couchbase.client.java.json.JsonObject;
import com.couchbase.client.java.kv.GetOptions;
import com.couchbase.client.java.kv.GetResult;
import com.couchbase.client.java.query.QueryOptions;
import com.couchbase.client.java.query.QueryResult;
import com.couchbase.client.java.view.ViewOptions;
import com.couchbase.client.java.view.ViewResult;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The options that are checked when the route starts (consumerProcessedStrategy, scope without collection), and the
 * timeouts that queryTimeout sets on the consumer: the view query and the read of a document. The scheduler of the
 * consumer is not started; the tests call {@code poll()} themselves against a mocked cluster.
 */
class CouchbaseStartupChecksTest {

    private static final String URI = "couchbase:http://localhost:8091?bucket=bucket&username=user&password=secret"
                                      + "&startScheduler=false";
    private static final String VIEW = "&useView=true&designDocumentName=dd&viewName=view";

    private DefaultCamelContext context;
    private MockedStatic<Cluster> clusters;
    private Bucket bucket;
    private Scope scope;
    private Collection collection;

    @BeforeEach
    void setUp() {
        bucket = mock(Bucket.class);
        scope = mock(Scope.class);
        collection = mock(Collection.class);
        when(bucket.defaultScope()).thenReturn(scope);
        when(bucket.scope(anyString())).thenReturn(scope);
        when(bucket.defaultCollection()).thenReturn(collection);
        when(scope.collection(anyString())).thenReturn(collection);
        Cluster cluster = mock(Cluster.class);
        when(cluster.bucket(anyString())).thenReturn(bucket);
        clusters = mockStatic(Cluster.class);
        clusters.when(() -> Cluster.connect(anyString(), any(ClusterOptions.class))).thenReturn(cluster);
        context = new DefaultCamelContext();
    }

    @AfterEach
    void tearDown() {
        context.stop();
        clusters.close();
    }

    private CouchbaseConsumer startConsumer(String uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).routeId("couchbase").to("mock:result");
            }
        });
        context.start();
        return (CouchbaseConsumer) context.getRoute("couchbase").getConsumer();
    }

    private void startProducer(String uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to(uri);
            }
        });
        context.start();
    }

    /** The message of the IllegalArgumentException in the cause chain of the startup failure. */
    private static String startupFailure(Exception e) {
        Throwable t = e;
        while (t != null && !(t instanceof IllegalArgumentException)) {
            t = t.getCause();
        }
        assertNotNull(t, "the startup must fail with an IllegalArgumentException, not with " + e);
        return t.getMessage();
    }

    private void queryReturnsOneRow() {
        QueryResult result = mock(QueryResult.class);
        when(result.rowsAsObject())
                .thenReturn(List.of(JsonObject.create().put(CouchbaseConsumer.SQL_DOCUMENT_ID_ALIAS, "doc-1")));
        when(scope.query(anyString(), any(QueryOptions.class))).thenReturn(result);
        when(collection.get(eq("doc-1"), any(GetOptions.class))).thenReturn(mock(GetResult.class));
    }

    @SuppressWarnings("deprecation")
    private ViewOptions pollViewOptions(String uri) throws Exception {
        ViewResult result = mock(ViewResult.class);
        when(result.rows()).thenReturn(List.of());
        when(bucket.viewQuery(anyString(), anyString(), any(ViewOptions.class))).thenReturn(result);
        CouchbaseConsumer consumer = startConsumer(uri);
        consumer.poll();
        ArgumentCaptor<ViewOptions> options = ArgumentCaptor.forClass(ViewOptions.class);
        verify(bucket).viewQuery(eq("dd"), eq("view"), options.capture());
        return options.getValue();
    }

    private Optional<Duration> pollReadTimeout(String uri) throws Exception {
        queryReturnsOneRow();
        CouchbaseConsumer consumer = startConsumer(uri);
        assertEquals(1, consumer.poll());
        ArgumentCaptor<GetOptions> options = ArgumentCaptor.forClass(GetOptions.class);
        verify(collection).get(eq("doc-1"), options.capture());
        return options.getValue().build().timeout();
    }

    /** An unknown value used to behave as none without a word. */
    @Test
    void anUnknownConsumerProcessedStrategyFailsAtStartup() {
        Exception e = assertThrows(Exception.class, () -> startConsumer(URI + "&consumerProcessedStrategy=remove"));
        assertEquals("Unknown consumerProcessedStrategy remove: use one of none, delete, filter", startupFailure(e));
    }

    @Test
    void theKnownConsumerProcessedStrategiesStartInAnyCase() throws Exception {
        queryReturnsOneRow();
        CouchbaseConsumer consumer = startConsumer(URI + "&consumerProcessedStrategy=FILTER");
        assertEquals(1, consumer.poll());
    }

    /** The producer used to put, get and remove the documents in the default collection of the bucket. */
    @Test
    void aProducerWithScopeAndNoCollectionFailsAtStartup() {
        Exception e = assertThrows(Exception.class, () -> startProducer(URI + "&scope=myScope"));
        assertTrue(startupFailure(e).startsWith("collection must be set when scope is set (scope=myScope)"),
                startupFailure(e));
    }

    @Test
    void aProducerWithScopeAndCollectionStarts() throws Exception {
        startProducer(URI + "&scope=myScope&collection=myCollection");
        verify(scope, atLeastOnce()).collection("myCollection");
    }

    /** The consumer used to read the documents by id from the default collection of the bucket. */
    @Test
    void aConsumerThatReadsDocumentsWithScopeAndNoCollectionFailsAtStartup() {
        Exception e = assertThrows(Exception.class, () -> startConsumer(URI + "&scope=myScope"));
        assertTrue(startupFailure(e).startsWith("collection must be set when scope is set (scope=myScope)"),
                startupFailure(e));
    }

    @Test
    void aConsumerThatRemovesDocumentsWithScopeAndNoCollectionFailsAtStartup() {
        Exception e = assertThrows(Exception.class,
                () -> startConsumer(URI + "&scope=myScope&fullDocument=false&consumerProcessedStrategy=delete"));
        assertTrue(startupFailure(e).startsWith("collection must be set when scope is set (scope=myScope)"),
                startupFailure(e));
    }

    /** A consumer that neither reads nor removes documents only runs its query on the scope: no collection needed. */
    @Test
    void aConsumerThatOnlyQueriesTheScopeStartsWithoutCollection() throws Exception {
        queryReturnsOneRow();
        CouchbaseConsumer consumer = startConsumer(
                URI + "&scope=myScope&fullDocument=false&statement=SELECT META().id AS __id FROM orders");
        assertEquals(1, consumer.poll());
        verify(bucket).scope("myScope");
    }

    /** View queries used to always take the SDK default timeout. */
    @Test
    void theViewQueryTakesQueryTimeoutWhenSet() throws Exception {
        assertEquals(Optional.of(Duration.ofMillis(9000)),
                pollViewOptions(URI + VIEW + "&queryTimeout=9000").build().timeout());
    }

    @Test
    void theViewQueryTakesTheSdkDefaultWhenQueryTimeoutIsNotSet() throws Exception {
        assertEquals(Optional.empty(), pollViewOptions(URI + VIEW).build().timeout());
    }

    @Test
    void theViewQueryTakesTheSdkDefaultWhenQueryTimeoutIs0() throws Exception {
        assertEquals(Optional.empty(), pollViewOptions(URI + VIEW + "&queryTimeout=0").build().timeout());
    }

    /** 2500 used to mean "not set", so an explicit 2500 was not applied. */
    @Test
    void theViewQueryTakesAnExplicitQueryTimeoutOf2500() throws Exception {
        assertEquals(Optional.of(Duration.ofMillis(2500)),
                pollViewOptions(URI + VIEW + "&queryTimeout=2500").build().timeout());
    }

    @Test
    void aNegativeQueryTimeoutFailsAtStartupOfTheConsumer() {
        Exception e = assertThrows(Exception.class, () -> startConsumer(URI + "&queryTimeout=-1"));
        assertEquals("queryTimeout must not be negative (queryTimeout=-1): use 0 for the SDK default", startupFailure(e));
    }

    @Test
    void aNegativeQueryTimeoutFailsAtStartupOfTheProducer() {
        Exception e = assertThrows(Exception.class, () -> startProducer(URI + "&queryTimeout=-1"));
        assertEquals("queryTimeout must not be negative (queryTimeout=-1): use 0 for the SDK default", startupFailure(e));
    }

    @Test
    void theReadOfADocumentTakes2500MillisWhenQueryTimeoutIsNotSet() throws Exception {
        assertEquals(Optional.of(Duration.ofMillis(2500)), pollReadTimeout(URI));
    }

    @Test
    void theReadOfADocumentTakesQueryTimeoutWhenSet() throws Exception {
        assertEquals(Optional.of(Duration.ofMillis(7000)), pollReadTimeout(URI + "&queryTimeout=7s"));
    }
}
