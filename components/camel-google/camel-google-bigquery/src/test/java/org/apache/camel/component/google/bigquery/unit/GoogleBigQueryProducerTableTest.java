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
package org.apache.camel.component.google.bigquery.unit;

import java.util.List;
import java.util.Map;

import com.google.cloud.bigquery.InsertAllRequest;
import com.google.cloud.bigquery.TableId;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.component.google.bigquery.GoogleBigQueryConstants;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Verifies the project, dataset and table that the rows are inserted into.
 */
class GoogleBigQueryProducerTableTest extends BaseBigQueryTest {

    @Test
    void theRowsGoToTheProjectOfTheEndpoint() throws Exception {
        producer.process(createExchangeWithBody(Map.of("id", 1)));

        ArgumentCaptor<InsertAllRequest> request = ArgumentCaptor.forClass(InsertAllRequest.class);
        verify(bigquery).insertAll(request.capture());
        // not the default project of the client, which may come from a connectionFactory of another project
        assertThat(request.getValue().getTable()).isEqualTo(TableId.of(projectId, datasetId, tableId));
    }

    @Test
    void thePartitionDecoratorIsAppendedToTheTableOfTheProject() throws Exception {
        Exchange exchange = createExchangeWithBody(Map.of("id", 1));
        exchange.getIn().setHeader(GoogleBigQueryConstants.PARTITION_DECORATOR, "20260131");
        producer.process(exchange);

        ArgumentCaptor<InsertAllRequest> request = ArgumentCaptor.forClass(InsertAllRequest.class);
        verify(bigquery).insertAll(request.capture());
        assertThat(request.getValue().getTable()).isEqualTo(TableId.of(projectId, datasetId, tableId + "$20260131"));
    }

    @Test
    void anExchangeWithoutTheTableHeaderGoesToTheTableOfTheEndpoint() throws Exception {
        Exchange first = createExchangeWithBody(Map.of("id", 1));
        first.getIn().setHeader(GoogleBigQueryConstants.TABLE_ID, "otherTableId");
        Exchange second = createExchangeWithBody(Map.of("id", 2));
        Exchange grouped = grouped(first, second);
        producer.process(grouped);

        assertThat(grouped.getException()).isNull();
        ArgumentCaptor<InsertAllRequest> request = ArgumentCaptor.forClass(InsertAllRequest.class);
        verify(bigquery, times(2)).insertAll(request.capture());
        List<InsertAllRequest> requests = request.getAllValues();
        assertThat(requests.get(0).getTable()).isEqualTo(TableId.of(projectId, datasetId, "otherTableId"));
        assertThat(requests.get(0).getRows()).hasSize(1);
        // not the table of the exchange before it
        assertThat(requests.get(1).getTable()).isEqualTo(TableId.of(projectId, datasetId, tableId));
        assertThat(requests.get(1).getRows()).hasSize(1);
    }

    @Test
    void anExchangeWithoutTheTableHeaderFailsTheGroupWhenTheEndpointHasNoTable() throws Exception {
        configuration.setTableId(null);
        Exchange first = createExchangeWithBody(Map.of("id", 1));
        first.getIn().setHeader(GoogleBigQueryConstants.TABLE_ID, "otherTableId");
        Exchange second = createExchangeWithBody(Map.of("id", 2));
        Exchange grouped = grouped(first, second);

        assertThatThrownBy(() -> producer.process(grouped))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("tableId need to be specified")
                .hasMessageContaining("exchange 2 of 2 of the grouped exchange");
        verify(bigquery, never()).insertAll(any());
    }

    private Exchange grouped(Exchange... exchanges) {
        Exchange grouped = createExchangeWithBody(null);
        grouped.setProperty(ExchangePropertyKey.GROUPED_EXCHANGE, List.of(exchanges));
        return grouped;
    }
}
