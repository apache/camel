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
package org.apache.camel.component.pgevent;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.impossibl.postgres.api.jdbc.PGConnection;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Producer;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The consumer listens to the channel with the name as it is given, as the producer sends to it: PostgreSQL folds an
 * unquoted name in LISTEN to lower case, and the driver matches the channel filter case-sensitive.
 */
class PgEventChannelNameTest extends CamelTestSupport {

    @BindToRegistry("pgDataSource")
    private final DataSource dataSource = mock(DataSource.class);

    private final PGConnection connection = mock(PGConnection.class);

    @Test
    void consumerListensToTheChannelWithItsCase() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenAnswer(invocation -> mock(PreparedStatement.class));

        PgEventEndpoint endpoint = context.getEndpoint("pgevent:///testdb/MyChannel?datasource=#pgDataSource",
                PgEventEndpoint.class);
        PgEventConsumer consumer = (PgEventConsumer) endpoint.createConsumer(exchange -> {
        });
        consumer.start();
        try {
            verify(connection).prepareStatement("LISTEN \"MyChannel\"");
            ArgumentCaptor<String> filter = ArgumentCaptor.forClass(String.class);
            verify(connection).addNotificationListener(eq("MyChannel"), filter.capture(),
                    eq(consumer.getPgEventListener()));
            // the driver reports the channel with the case that pg_notify of the producer used
            assertThat(Pattern.compile(filter.getValue()).matcher("MyChannel").matches()).isTrue();
            assertThat(Pattern.compile(filter.getValue()).matcher("mychannel").matches()).isFalse();
        } finally {
            consumer.stop();
        }
        verify(connection, atLeastOnce()).removeNotificationListener("MyChannel");
        verify(connection).prepareStatement("UNLISTEN \"MyChannel\"");
    }

    @Test
    void consumerRejectsAnInvalidChannelName() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);

        PgEventEndpoint endpoint = context.getEndpoint("pgevent:///testdb/my-channel?datasource=#pgDataSource",
                PgEventEndpoint.class);
        PgEventConsumer consumer = (PgEventConsumer) endpoint.createConsumer(exchange -> {
        });
        try {
            assertThatThrownBy(consumer::start).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Invalid channel name: my-channel");
            verify(connection, never()).prepareStatement(anyString());
        } finally {
            consumer.stop();
        }
    }

    @Test
    void producerSendsToTheChannelAsItIsGiven() throws Exception {
        CallableStatement statement = mock(CallableStatement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareCall(anyString())).thenReturn(statement);

        PgEventEndpoint endpoint = context.getEndpoint("pgevent:///testdb/MyChannel?datasource=#pgDataSource",
                PgEventEndpoint.class);
        Producer producer = endpoint.createProducer();
        producer.start();
        try {
            producer.process(endpoint.createExchange());
            verify(connection).prepareCall("{call pg_notify(?, ?)}");
            verify(statement).setString(1, "MyChannel");
            verify(statement).execute();
            verify(connection, never()).prepareStatement(any());
        } finally {
            producer.stop();
        }
    }
}
