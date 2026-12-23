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
package org.apache.camel.component.dns;

import java.net.InetAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.xbill.DNS.ARecord;
import org.xbill.DNS.DClass;
import org.xbill.DNS.EDNSOption;
import org.xbill.DNS.Flags;
import org.xbill.DNS.Lookup;
import org.xbill.DNS.MXRecord;
import org.xbill.DNS.Message;
import org.xbill.DNS.Name;
import org.xbill.DNS.Record;
import org.xbill.DNS.Resolver;
import org.xbill.DNS.Section;
import org.xbill.DNS.TSIG;
import org.xbill.DNS.TextParseException;
import org.xbill.DNS.Type;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the lookup producer with a fake resolver, so no DNS server is queried.
 */
public class DnsLookupProducerTest {

    private static final String NAME = "camel.example.";

    private CamelContext context;
    private FakeResolver resolver;
    private DnsLookupProducer producer;

    @BeforeEach
    public void setUp() {
        context = new DefaultCamelContext();
        context.start();
        resolver = new FakeResolver();
        producer = new DnsLookupProducer(context.getEndpoint("dns:lookup")) {
            @Override
            Lookup createLookup(String dnsName, int dnsType, int dnsClass) throws TextParseException {
                Lookup lookup = super.createLookup(dnsName, dnsType, dnsClass);
                lookup.setResolver(resolver);
                // a cache of its own, so no answer is shared with other tests through the default cache
                lookup.setCache(null);
                return lookup;
            }
        };
    }

    @AfterEach
    public void tearDown() {
        context.stop();
    }

    @Test
    public void classWithoutTypeQueriesTheARecordOfThatClass() throws Exception {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DnsConstants.DNS_NAME, NAME);
        exchange.getIn().setHeader(DnsConstants.DNS_CLASS, "CH");

        producer.process(exchange);

        assertEquals(List.of(Type.A), resolver.types);
        assertEquals(List.of(DClass.CH), resolver.classes);
        Record[] answers = exchange.getIn().getBody(Record[].class);
        assertEquals(1, answers.length);
        assertEquals(Type.A, answers[0].getType());
        assertEquals(DClass.CH, answers[0].getDClass());
    }

    @Test
    public void typeAndClassDefaultToAAndIn() throws Exception {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DnsConstants.DNS_NAME, NAME);

        producer.process(exchange);

        assertEquals(List.of(Type.A), resolver.types);
        assertEquals(List.of(DClass.IN), resolver.classes);
    }

    @Test
    public void typeWithoutClassQueriesInClass() throws Exception {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DnsConstants.DNS_NAME, NAME);
        exchange.getIn().setHeader(DnsConstants.DNS_TYPE, "MX");

        producer.process(exchange);

        assertEquals(List.of(Type.MX), resolver.types);
        assertEquals(List.of(DClass.IN), resolver.classes);
        Record[] answers = exchange.getIn().getBody(Record[].class);
        assertEquals(Type.MX, answers[0].getType());
    }

    /**
     * Answers every query with one record of the asked type and class, and records the questions.
     */
    private static final class FakeResolver implements Resolver {

        private final List<Integer> types = new ArrayList<>();
        private final List<Integer> classes = new ArrayList<>();

        @Override
        public CompletionStage<Message> sendAsync(Message query, Executor executor) {
            return CompletableFuture.completedFuture(answer(query));
        }

        @Override
        public Message send(Message query) {
            return answer(query);
        }

        private Message answer(Message query) {
            Record question = query.getQuestion();
            types.add(question.getType());
            classes.add(question.getDClass());
            Message response = new Message(query.getHeader().getID());
            response.getHeader().setFlag(Flags.QR);
            response.addRecord(question, Section.QUESTION);
            response.addRecord(record(question.getName(), question.getType(), question.getDClass()), Section.ANSWER);
            return response;
        }

        private static Record record(Name name, int type, int dclass) {
            try {
                if (type == Type.MX) {
                    return new MXRecord(name, dclass, 60, 10, Name.fromString("mail.camel.example."));
                }
                return new ARecord(name, dclass, 60, InetAddress.getByAddress(new byte[] { 10, 0, 0, 1 }));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void setPort(int port) {
        }

        @Override
        public void setTCP(boolean flag) {
        }

        @Override
        public void setIgnoreTruncation(boolean flag) {
        }

        @Override
        public void setEDNS(int version, int payloadSize, int flags, List<EDNSOption> options) {
        }

        @Override
        public void setTSIGKey(TSIG key) {
        }

        @Override
        public void setTimeout(Duration timeout) {
        }
    }
}
