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
package org.apache.camel.component.couchdb;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.ibm.cloud.cloudant.v1.model.ChangesResult;
import com.ibm.cloud.sdk.core.http.Response;
import com.ibm.cloud.sdk.core.util.GsonSingleton;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The consumer reads its start point when it starts, from the since option or the update_seq of the database, and sends
 * its style in the _changes request.
 */
public class CouchDbConsumerStartTest extends CamelTestSupport {

    private static final String UPDATE = "{\"seq\":\"%s\",\"id\":\"%s\",\"changes\":[{\"rev\":\"1-a\"}]}";

    private final CouchDbClientWrapper client = mock(CouchDbClientWrapper.class);
    private final List<Exchange> received = new CopyOnWriteArrayList<>();
    private final List<CouchDbConsumer> consumers = new CopyOnWriteArrayList<>();

    @AfterEach
    void stopConsumers() {
        consumers.forEach(CouchDbConsumer::stop);
    }

    @Test
    void testUpdateSeqIsReadWhenTheConsumerStarts() throws Exception {
        when(client.getLatestUpdateSequence()).thenReturn("5-x");
        Response<ChangesResult> page = changes();
        when(client.pollChanges(anyString(), anyString(), anyLong())).thenReturn(page);

        CouchDbConsumer consumer = createConsumer("updates=true");
        // not when it is created: the changes made before the start would be skipped
        verify(client, never()).getLatestUpdateSequence();
        assertNull(consumer.getSince());

        consumer.start();
        consumer.poll();

        verify(client, times(1)).getLatestUpdateSequence();
        verify(client).pollChanges(anyString(), eq("5-x"), anyLong());
    }

    @Test
    void testSinceZeroReadsFromTheBeginning() throws Exception {
        Response<ChangesResult> page = changes(UPDATE.formatted("1-x", "doc1"));
        when(client.pollChanges(anyString(), anyString(), anyLong())).thenReturn(page);

        CouchDbConsumer consumer = createConsumer("since=0");
        consumer.start();
        consumer.poll();

        verify(client, never()).getLatestUpdateSequence();
        verify(client).pollChanges(anyString(), eq("0"), anyLong());
        assertEquals(1, received.size());
    }

    @Test
    void testSinceNowReadsTheUpdateSeq() throws Exception {
        when(client.getLatestUpdateSequence()).thenReturn("7-x");
        Response<ChangesResult> page = changes();
        when(client.pollChanges(anyString(), anyString(), anyLong())).thenReturn(page);

        CouchDbConsumer consumer = createConsumer("since=now");
        consumer.start();
        consumer.poll();

        // since=now is never sent: it would be sent again by each poll that reads no change
        verify(client).pollChanges(anyString(), eq("7-x"), anyLong());
    }

    @Test
    void testRestartGoesOnAfterTheLastChangeRead() throws Exception {
        Response<ChangesResult> page = changes(UPDATE.formatted("3-x", "doc3"));
        when(client.pollChanges(anyString(), anyString(), anyLong())).thenReturn(page);

        CouchDbConsumer consumer = createConsumer("since=2-x");
        consumer.start();
        consumer.poll();
        consumer.stop();
        consumer.start();

        assertEquals("3-x", consumer.getSince());
        verify(client, never()).getLatestUpdateSequence();
    }

    @Test
    void testStyleIsSent() throws Exception {
        when(client.getLatestUpdateSequence()).thenReturn("0");
        Response<ChangesResult> page = changes();
        when(client.pollChanges(anyString(), anyString(), anyLong())).thenReturn(page);

        CouchDbConsumer consumer = createConsumer("style=all_docs");
        consumer.start();
        consumer.poll();

        verify(client).pollChanges(eq("all_docs"), eq("0"), anyLong());
    }

    @Test
    void testInvalidStyleFailsStart() {
        CouchDbConsumer consumer = createConsumer("style=gothic");

        Exception e = assertThrows(IllegalArgumentException.class, consumer::start);
        assertTrue(e.getMessage().contains("main_only or all_docs"), e.getMessage());
    }

    private CouchDbConsumer createConsumer(String options) {
        CouchDbEndpoint endpoint = context.getEndpoint("couchdb:http://localhost:5984/camel?" + options, CouchDbEndpoint.class);
        CouchDbConsumer consumer = new CouchDbConsumer(endpoint, client, received::add);
        consumer.setMaxMessagesPerPoll(endpoint.getMaxMessagesPerPoll());
        // started without its scheduler, so only the polls of the test run
        consumer.setStartScheduler(false);
        consumers.add(consumer);
        return consumer;
    }

    @SuppressWarnings("unchecked")
    private static Response<ChangesResult> changes(String... items) {
        String json = "{\"last_seq\":\"9-x\",\"pending\":0,\"results\":[" + String.join(",", items) + "]}";
        ChangesResult result = GsonSingleton.getGson().fromJson(json, ChangesResult.class);
        Response<ChangesResult> response = mock(Response.class);
        when(response.getResult()).thenReturn(result);
        return response;
    }
}
